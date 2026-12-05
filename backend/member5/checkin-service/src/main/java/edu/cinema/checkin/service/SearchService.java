package edu.cinema.checkin.service;

import edu.cinema.checkin.dto.SearchQuery;
import edu.cinema.checkin.dto.SearchResponse;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.HttpEntity;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;
import org.springframework.http.MediaType;
import org.springframework.stereotype.Service;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestTemplate;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 历史订单/检票记录检索。直接调用 ES REST API，避免引入额外客户端版本绑定。
 * 重要：ES 是最终一致性索引，只用于检索；检票资格始终回 MySQL 主库判断。
 */
@Service
public class SearchService {

    private static final Logger log = LoggerFactory.getLogger(SearchService.class);

    private final RestTemplate rest;
    private final ObjectMapper mapper;
    private final String baseUrl;
    private final String checkinIndex;
    private final String orderIndex;

    public SearchService(RestTemplateBuilder builder,
                         ObjectMapper mapper,
                         @Value("${cinema.es.base-url:http://localhost:9200}") String baseUrl,
                         @Value("${cinema.es.checkin-index:cinema-checkin-v1}") String checkinIndex,
                         @Value("${cinema.es.order-index:cinema-order-v1}") String orderIndex) {
        this.rest = builder.build();
        this.mapper = mapper;
        this.baseUrl = stripSlash(baseUrl);
        this.checkinIndex = checkinIndex;
        this.orderIndex = orderIndex;
    }

    public SearchResponse search(SearchQuery query) {
        Map<String, Object> bool = new LinkedHashMap<>();
        List<Map<String, Object>> must = new ArrayList<>();
        List<Map<String, Object>> filter = new ArrayList<>();

        if (query.keyword() != null && !query.keyword().isBlank()) {
            Map<String, Object> multiMatch = new LinkedHashMap<>();
            multiMatch.put("query", query.keyword().trim());
            multiMatch.put("fields", List.of("ticketCode^3", "orderNo^3", "seatLabel",
                    "operatorName", "movieTitle", "cinemaName"));
            must.add(Map.of("multi_match", multiMatch));
        }
        if (query.showtimeId() != null) {
            filter.add(Map.of("term", Map.of("showtimeId", query.showtimeId())));
        }
        if (query.checkedIn() != null) {
            filter.add(Map.of("term", Map.of("checkedIn", query.checkedIn())));
        }
        bool.put("must", must);
        bool.put("filter", filter);

        Map<String, Object> body = new LinkedHashMap<>();
        body.put("query", Map.of("bool", bool));
        body.put("from", query.safeFrom());
        body.put("size", query.safeSize());
        // 两个索引字段不完全一致：用 unmapped_type 避免 order 索引缺少 checkedAt 时排序失败
        body.put("sort", List.of(Map.of("checkedAt",
                Map.of("order", "desc", "unmapped_type", "date"))));

        String json = write(body);
        String url = baseUrl + "/" + checkinIndex + "," + orderIndex + "/_search";
        JsonNode root;
        try {
            root = rest.exchange(url, HttpMethod.POST, jsonEntity(json), JsonNode.class).getBody();
        } catch (RestClientException e) {
            // ES 只是最终一致性检索索引，不参与检票资格判断。ES 不可用时优雅降级为空结果，
            // 并通过 indexMayLag=true 告知调用方数据可能滞后，避免检索故障影响主业务。
            log.warn("search.es_unavailable url={} reason={}", url, e.getClass().getSimpleName());
            return new SearchResponse(0, List.of(), 0, true);
        }

        if (root == null) {
            return new SearchResponse(0, List.of(), 0, true);
        }
        long took = root.path("took").asLong(0);
        JsonNode totalNode = root.path("hits").path("total");
        long total = totalNode.isObject() ? totalNode.path("value").asLong(0) : totalNode.asLong(0);

        List<Map<String, Object>> hits = new ArrayList<>();
        for (JsonNode hit : root.path("hits").path("hits")) {
            JsonNode source = hit.path("_source");
            if (!source.isMissingNode()) {
                hits.add(mapper.convertValue(source, Map.class));
            }
        }
        return new SearchResponse(total, hits, took, true);
    }

    public void indexCheckin(String id, String sourceJson) {
        index(checkinIndex, id, sourceJson);
    }

    public void indexOrder(String id, String sourceJson) {
        try {
            JsonNode doc=mapper.readTree(sourceJson);int rank=doc.path("stateVersion").asInt();
            if(rank<1 || rank>3) { index(orderIndex,id,sourceJson);return; }
            // Compare the business state inside one atomic update. Engine _version is not a business version:
            // old v1 documents may already have a large engine version after repeated deliveries.
            String script="def current = ctx._source.stateVersion; "
                +"if (current == null) { def s = ctx._source.status; current = s == 'REFUNDED' ? 3 : "
                +"(s == 'PAID' || s == 'CANCELLED' || ctx._source.containsKey('ticketCode') || ctx._source.containsKey('reason') ? 2 : 1); } "
                +"if (params.doc.stateVersion >= current) { ctx._source = params.doc; } else { ctx.op = 'none'; }";
            var body=Map.of("scripted_upsert",true,"script",Map.of("lang","painless","source",script,"params",Map.of("doc",doc)),"upsert",Map.of());
            rest.exchange(baseUrl+"/"+orderIndex+"/_update/"+id+"?retry_on_conflict=3",HttpMethod.POST,jsonEntity(write(body)),String.class);
        } catch(com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalArgumentException("Invalid order index payload",e); }
        catch(RestClientException e) { throw new IllegalStateException("Order search update failed",e); }
    }

    private void index(String index, String id, String sourceJson) {
        String url = baseUrl + "/" + index + "/_doc/" + id;
        try {
            rest.exchange(url, HttpMethod.PUT, jsonEntity(sourceJson), String.class);
        } catch (RestClientException e) {
            log.warn("index.es_unavailable reason={}", e.getClass().getSimpleName());
            throw new IllegalStateException("Search index write failed", e);
        }
    }

    private HttpEntity<String> jsonEntity(String json) {
        HttpHeaders headers = new HttpHeaders();
        headers.setContentType(MediaType.APPLICATION_JSON);
        return new HttpEntity<>(json, headers);
    }

    private String write(Object value) {
        try {
            return mapper.writeValueAsString(value);
        } catch (Exception e) {
            throw new IllegalStateException("构造 ES 请求失败", e);
        }
    }

    private static String stripSlash(String url) {
        return url.endsWith("/") ? url.substring(0, url.length() - 1) : url;
    }
}
