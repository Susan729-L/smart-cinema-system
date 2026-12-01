package edu.cinema.order.port;

import java.time.Instant;
import java.util.Map;

/**
 * 订单事件发布端口（P4，与成员5统一 outbox 发布器衔接）。
 *
 * <p>业务事务只写 outbox_event；后台发布器扫描 PENDING 事件调用本端口发布。
 * RabbitMQ 实现开启 publisher confirm：nack/超时视为结果未知，重试前按
 * eventId 幂等，不盲目回滚业务。</p>
 */
public interface OrderEventPublisher {

    /** 标准消息信封（设计方案 7.2）。 */
    record OrderEvent(
            String eventId,
            String eventType,
            String aggregateId,
            Instant occurredAt,
            Map<String, Object> payload,
            String traceId) {

        public static OrderEvent of(String eventId, String eventType, String aggregateId,
                                    Map<String, Object> payload) {
            return new OrderEvent(eventId, eventType, aggregateId, Instant.now(), payload, null);
        }
    }

    /**
     * 发布一条事件。返回 true 表示确认发布成功；false 表示未确认
     * （连接异常/confirm 超时/nack），调用方保留事件待下次重试。
     */
    boolean publish(OrderEvent event);
}
