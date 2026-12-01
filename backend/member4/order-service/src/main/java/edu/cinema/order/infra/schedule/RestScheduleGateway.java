package edu.cinema.order.infra.schedule;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.cinema.order.config.InternalTokenProperties;
import edu.cinema.order.port.ScheduleGateway;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.web.client.RestClientCustomizer;
import org.springframework.core.ParameterizedTypeReference;
import org.springframework.http.MediaType;
import org.springframework.web.client.RestClient;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * 真实排期网关：调用成员3内部接口
 * {@code GET /internal/showtimes/{id}}、{@code GET /internal/halls/{id}/seats}，
 * 携带 {@code SCHEDULE_ORDER_BEARER_TOKEN}。middleware profile 使用。
 */
public class RestScheduleGateway implements ScheduleGateway {

    private static final Logger log = LoggerFactory.getLogger(RestScheduleGateway.class);

    private final RestClient rest;
    private final ObjectMapper mapper;
    private final InternalTokenProperties tokens;

    public RestScheduleGateway(RestClient.Builder builder, ObjectMapper mapper,
                               InternalTokenProperties tokens, String baseUrl) {
        var clientBuilder = builder.baseUrl(baseUrl)
                .defaultHeader("X-Trace-Id", java.util.UUID.randomUUID().toString().substring(0, 8));
        // token 非空才携带内部身份头：排期侧无 token 配置且开发模式时无头即 ISOLATED_DEMO
        if (tokens.getScheduleOrderBearerToken() != null && !tokens.getScheduleOrderBearerToken().isBlank()) {
            clientBuilder.defaultHeader("Authorization", "Bearer " + tokens.getScheduleOrderBearerToken());
        }
        this.rest = clientBuilder.build();
        this.mapper = mapper;
        this.tokens = tokens;
    }

    @Override
    public ShowtimeSnapshot getShowtime(long showtimeId) {
        JsonNode node;
        try {
            node = rest.get()
                    .uri("/internal/showtimes/{id}", showtimeId)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(JsonNode.class);
        } catch (org.springframework.web.client.HttpClientErrorException.NotFound e) {
            // 排期侧 404 映射为订单侧 404 业务错误（下游 404 保留 404，成员3契约）
            throw edu.cinema.order.web.BizException.notFound(
                    "SHOWTIME_NOT_FOUND", "showtime not found: " + showtimeId);
        }
        if (node == null) {
            throw new IllegalStateException("schedule returned empty body for showtime " + showtimeId);
        }
        log.info("schedule_fetch showtimeId={} saleStatus={} version={}",
                showtimeId, node.path("saleStatus").asText(), node.path("version").asInt());
        return new ShowtimeSnapshot(
                node.path("id").asLong(),
                node.path("movieId").asLong(),
                node.path("cinemaId").asLong(),
                node.path("hallId").asLong(),
                LocalDateTime.parse(node.path("startTime").asText()),
                LocalDateTime.parse(node.path("endTime").asText()),
                new BigDecimal(node.path("price").asText()),
                node.path("status").asText(),
                node.path("saleStatus").asText(),
                node.path("version").asInt(),
                node.path("initializedVersion").asInt(),
                LocalDateTime.parse(node.path("saleCutoff").asText()));
    }

    @Override
    public List<PhysicalSeat> getHallSeats(long hallId) {
        List<Map<String, Object>> seats;
        try {
            seats = rest.get()
                    .uri("/internal/halls/{id}/seats", hallId)
                    .accept(MediaType.APPLICATION_JSON)
                    .retrieve()
                    .body(new ParameterizedTypeReference<List<Map<String, Object>>>() {
                    });
        } catch (org.springframework.web.client.HttpClientErrorException.NotFound e) {
            throw new IllegalArgumentException("hall not found: " + hallId);
        }
        if (seats == null) {
            throw new IllegalStateException("schedule returned empty body for hall " + hallId);
        }
        return seats.stream()
                .map(s -> new PhysicalSeat(
                        ((Number) s.get("seatId")).longValue(),
                        String.valueOf(s.getOrDefault("seatCode", s.getOrDefault("seatNo", ""))),
                        ((Number) s.get("row")).intValue(),
                        ((Number) s.get("number")).intValue()))
                .toList();
    }
}
