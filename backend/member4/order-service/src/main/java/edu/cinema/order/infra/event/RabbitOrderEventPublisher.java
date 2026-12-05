package edu.cinema.order.infra.event;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.cinema.order.port.OrderEventPublisher;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import org.springframework.amqp.rabbit.core.RabbitTemplate;

import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * RabbitMQ 事件发布器（P4-04）：
 * - 消息持久化（deliveryMode=2）、JSON/UTF-8；
 * - 开启 publisher confirm，确认成功才返回 true；
 * - nack/超时视为结果未知返回 false，outbox 保留 PENDING 下次重试，
 *   不盲目回滚业务、不盲目释放 Redis 锁；
 * - 消息头携带 traceId（P4-09）。
 */
public class RabbitOrderEventPublisher implements OrderEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(RabbitOrderEventPublisher.class);

    public static final String EXCHANGE = "cinema.topic";

    /** publisher confirm 等待上限（秒）；超时按“结果未知”处理。 */
    private static final long CONFIRM_TIMEOUT_SECONDS = 10;

    private final RabbitTemplate rabbit;
    private final ObjectMapper mapper;

    public RabbitOrderEventPublisher(RabbitTemplate rabbit, ObjectMapper mapper) {
        this.rabbit = rabbit;
        this.mapper = mapper;
    }

    @Override
    public boolean publish(OrderEvent event) {
        try {
            Map<String, Object> envelope = new LinkedHashMap<>();
            envelope.put("eventId", event.eventId());
            envelope.put("eventType", event.eventType());
            envelope.put("aggregateId", event.aggregateId());
            envelope.put("occurredAt", event.occurredAt().toString());
            envelope.put("payload", event.payload());
            String body = mapper.writeValueAsString(envelope);

            CorrelationData correlation = new CorrelationData(event.eventId());
            String traceId = event.traceId() != null ? event.traceId() : MDC.get("traceId");
            String routingKey = routingKey(event.eventType());
            MessageProperties props = properties(event, traceId);

            // publisher confirm：发送后等待确认；超时/异常视为结果未知（返回 false 保留 PENDING）
            rabbit.convertAndSend(EXCHANGE, routingKey, body,
                    message -> {
                        message.getMessageProperties().setContentType(props.getContentType());
                        message.getMessageProperties().setContentEncoding(props.getContentEncoding());
                        message.getMessageProperties().setDeliveryMode(props.getDeliveryMode());
                        message.getMessageProperties().setMessageId(props.getMessageId());
                        message.getMessageProperties().setHeader("eventType", event.eventType());
                        if (traceId != null) {
                            message.getMessageProperties().setHeader("traceId", traceId);
                        }
                        return message;
                    },
                    correlation);
            CorrelationData.Confirm confirm =
                    correlation.getFuture().get(CONFIRM_TIMEOUT_SECONDS, java.util.concurrent.TimeUnit.SECONDS);
            boolean acked = confirm != null && confirm.isAck();
            if (acked) {
                log.info("mq_publish ok eventType={} aggregateId={} routingKey={}",
                        event.eventType(), event.aggregateId(), routingKey);
                return true;
            }
            log.warn("mq_publish unconfirmed eventType={} aggregateId={} routingKey={} reason={}",
                    event.eventType(), event.aggregateId(), routingKey,
                    confirm == null ? "confirm-timeout" : "nack-" + confirm.getReason());
            return false;
        } catch (Exception e) {
            log.warn("mq_publish error eventType={} aggregateId={} err={}",
                    event.eventType(), event.aggregateId(), e.getMessage());
            return false;
        }
    }

    private MessageProperties properties(OrderEvent event, String traceId) {
        MessageProperties props = new MessageProperties();
        props.setContentType("application/json");
        props.setContentEncoding(StandardCharsets.UTF_8.name());
        props.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        props.setMessageId(event.eventId());
        props.setHeader("eventType", event.eventType());
        if (traceId != null) {
            props.setHeader("traceId", traceId);
        }
        return props;
    }

    /** 路由键约定（与成员5对齐，order.# 绑定到 cinema.search.index）。 */
    public static String routingKey(String eventType) {
        return switch (eventType) {
            case "OrderCreated" -> "order.created";
            case "OrderPaid" -> "order.paid";
            case "OrderRefunded" -> "order.refunded";
            case "OrderCancelled" -> "order.cancelled";
            case "OrderTimeoutCheck" -> "order.timeout.check";
            case "TicketCheckedIn", "TICKET_CHECKED_IN" -> "ticket.checked_in";
            default -> "order." + eventType.toLowerCase();
        };
    }
}
