package edu.cinema.order.service;

import com.fasterxml.jackson.core.type.TypeReference;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.cinema.order.config.AppProperties;
import edu.cinema.order.port.OrderEventPublisher;
import edu.cinema.order.repo.OutboxRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Map;

/**
 * outbox 发布器（P4-03，口径按 8.2：订单与 outbox_event 同一 MySQL 事务提交，
 * “事务提交后”指本发布器异步发送的时点）。
 *
 * <p>扫描 PENDING 事件 → 发布（publisher confirm 确认）→ 标记 SENT；
 * 发布失败保留 PENDING 下次扫描重试，不丢弃事件；
 * nack/超时属于结果未知，重试本身按 eventId 幂等（P4-04）。</p>
 */
@Service
public class OutboxRelay {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelay.class);

    private final OutboxRepository outbox;
    private final OrderEventPublisher publisher;
    private final ObjectMapper mapper;
    private final AppProperties props;

    public OutboxRelay(OutboxRepository outbox, OrderEventPublisher publisher,
                       ObjectMapper mapper, AppProperties props) {
        this.outbox = outbox;
        this.publisher = publisher;
        this.mapper = mapper;
        this.props = props;
    }

    @Scheduled(fixedDelayString = "${cinema.order.outbox-poll-interval:PT0.5S}")
    public void relayPending() {
        List<OutboxRepository.OutboxRow> pending = outbox.fetchPending(props.getOutboxBatchSize());
        if (pending.isEmpty()) {
            return;
        }
        for (OutboxRepository.OutboxRow row : pending) {
            try {
                Map<String, Object> payload = mapper.readValue(row.payloadJson(),
                        new TypeReference<Map<String, Object>>() {
                        });
                String traceId = payload.get("traceId") == null ? null : String.valueOf(payload.get("traceId"));
                OrderEventPublisher.OrderEvent event = new OrderEventPublisher.OrderEvent(
                        row.eventId(), row.eventType(), row.aggregateId(),
                        row.createdAt().toInstant(java.time.ZoneOffset.ofHours(8)), payload, traceId);
                if (publisher.publish(event)) {
                    outbox.markSent(row.eventId());
                    log.info("outbox sent eventId={} eventType={} aggregateId={}",
                            row.eventId(), row.eventType(), row.aggregateId());
                } else {
                    log.warn("outbox publish unconfirmed eventId={} eventType={} (will retry)",
                            row.eventId(), row.eventType());
                }
            } catch (Exception e) {
                log.warn("outbox relay error eventId={} err={} (will retry)",
                        row.eventId(), e.getMessage());
            }
        }
    }
}
