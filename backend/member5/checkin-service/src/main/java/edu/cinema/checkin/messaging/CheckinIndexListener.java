package edu.cinema.checkin.messaging;

import edu.cinema.checkin.service.SearchService;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.stereotype.Component;

import java.nio.charset.StandardCharsets;
import java.util.Map;
import java.util.Set;
import org.slf4j.MDC;

/**
 * 消费 RabbitMQ 中的订单/检票事件，异步建立 ES 索引。
 * 幂等策略：以业务主键作为 ES 文档 _id 重复 PUT（upsert），重复消息不会生成重复文档。
 * 事件格式由成员4的 outbox publisher 统一投递：{eventId, eventType, aggregateId, payload}。
 */
@Component
public class CheckinIndexListener {

    private static final Logger log = LoggerFactory.getLogger(CheckinIndexListener.class);

    private final SearchService searchService;
    private final ObjectMapper mapper;

    public CheckinIndexListener(SearchService searchService, ObjectMapper mapper) {
        this.searchService = searchService;
        this.mapper = mapper;
    }

    @RabbitListener(queues = "${cinema.mq.search-queue:cinema.search.index}")
    public void consume(Message message) {
        Map<String,String> previous = MDC.getCopyOfContextMap();
        try {
            String body = new String(message.getBody(), StandardCharsets.UTF_8);
            JsonNode root = mapper.readTree(body);
            String eventType = root.path("eventType").asText("");
            JsonNode payload = root.path("payload");
            if (payload.isMissingNode() || eventType.isEmpty()) {
                throw new IllegalArgumentException("Invalid event envelope");
            }

            if (eventType.equals("OrderTimeoutCheck") || eventType.equals("ORDER_TIMEOUT_CHECK")) return;
            Object header = message.getMessageProperties().getHeaders().get("traceId");
            String trace = header == null ? payload.path("traceId").asText("") : header.toString();
            if (trace.matches("[A-Za-z0-9_-]{1,64}")) MDC.put("traceId", trace);
            String orderNo = payload.path("orderNo").asText("");
            if (orderNo.matches("[A-Za-z0-9_-]{1,128}")) MDC.put("orderId", orderNo);
            if ("TICKET_CHECKED_IN".equals(eventType) || "TicketCheckedIn".equals(eventType)) {
                String ticketId = payload.path("ticketId").asText();
                if (ticketId.isBlank()) throw new IllegalArgumentException("Missing ticketId");
                searchService.indexCheckin("ticket-" + ticketId, payload.toString());
            } else if (Set.of("OrderCreated", "OrderPaid", "OrderCancelled", "ORDER_CREATED", "ORDER_PAID", "ORDER_CANCELLED", "OrderRefunded", "ORDER_REFUNDED").contains(eventType)) {
                String orderId = firstNonBlank(orderNo, firstNonBlank(payload.path("orderId").asText(),
                        root.path("aggregateId").asText()));
                if (orderId.isBlank()) throw new IllegalArgumentException("Missing order business key");
                String state=eventType.toUpperCase().contains("REFUND")?"REFUNDED":eventType.toUpperCase().contains("PAID")?"PAID":eventType.toUpperCase().contains("CANCEL")?"CANCELLED":"PENDING";
                var indexed=payload.deepCopy();
                if (!(indexed instanceof com.fasterxml.jackson.databind.node.ObjectNode object)) throw new IllegalArgumentException("Order payload must be an object");
                object.put("status",state);object.put("stateVersion",state.equals("REFUNDED")?3:state.equals("PENDING")?1:2);
                searchService.indexOrder("order-" + orderId, object.toString());
            } else {
                log.debug("search.index.skip eventType={}", eventType);
            }
        } catch (Exception e) {
            // 抛异常触发 RabbitMQ 重试/进入死信队列，避免索引静默丢失
            throw new IllegalStateException("Search indexing event failed", e);
        } finally {
            MDC.clear();
            if (previous != null) MDC.setContextMap(previous);
        }
    }

    private static String firstNonBlank(String a, String b) {
        return a != null && !a.isBlank() ? a : b;
    }
}
