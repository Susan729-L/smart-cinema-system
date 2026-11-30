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
        try {
            String body = new String(message.getBody(), StandardCharsets.UTF_8);
            JsonNode root = mapper.readTree(body);
            String eventType = root.path("eventType").asText("");
            JsonNode payload = root.path("payload");
            if (payload.isMissingNode() || eventType.isEmpty()) {
                log.warn("search.index.skip invalid event body={}", body);
                return;
            }

            if ("TICKET_CHECKED_IN".equals(eventType)) {
                String ticketId = payload.path("ticketId").asText();
                searchService.indexCheckin("ticket-" + ticketId, payload.toString());
            } else if (eventType.startsWith("ORDER_")) {
                String orderId = firstNonBlank(payload.path("orderId").asText(),
                        root.path("aggregateId").asText());
                searchService.indexOrder("order-" + orderId, payload.toString());
            } else {
                log.debug("search.index.skip eventType={}", eventType);
            }
        } catch (Exception e) {
            // 抛异常触发 RabbitMQ 重试/进入死信队列，避免索引静默丢失
            throw new IllegalStateException("处理搜索索引事件失败", e);
        }
    }

    private static String firstNonBlank(String a, String b) {
        return a != null && !a.isBlank() ? a : b;
    }
}
