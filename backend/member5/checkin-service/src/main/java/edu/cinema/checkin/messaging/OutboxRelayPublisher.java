package edu.cinema.checkin.messaging;

import edu.cinema.checkin.model.OutboxEvent;
import edu.cinema.checkin.repository.OutboxEventRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.util.Map;
import org.springframework.amqp.rabbit.connection.CorrelationData;
import java.util.concurrent.TimeUnit;

/**
 * 兜底 outbox 发布器：默认关闭。
 * 若成员4已有统一 outbox publisher，请保持 cinema.checkin.outbox-relay.enabled=false，
 * 由统一发布器读取同一张 outbox_event 表；本类只是让成员5模块可独立演示。
 */
@Component
@ConditionalOnProperty(name = "cinema.checkin.outbox-relay.enabled", havingValue = "true")
public class OutboxRelayPublisher {

    private static final Logger log = LoggerFactory.getLogger(OutboxRelayPublisher.class);

    private final OutboxEventRepository repository;
    private final RabbitTemplate rabbit;
    private final String exchange;
    private final ObjectMapper mapper;

    public OutboxRelayPublisher(OutboxEventRepository repository,
                                RabbitTemplate rabbit,
                                @Value("${cinema.mq.exchange:cinema.topic}") String exchange, ObjectMapper mapper) {
        this.repository = repository;
        this.rabbit = rabbit;
        this.exchange = exchange;
        this.mapper = mapper;
    }

    @Scheduled(fixedDelayString = "${cinema.checkin.outbox-relay.delay-ms:2000}")
    @Transactional
    public void publishPending() {
        List<OutboxEvent> events = repository.findByStatusOrderByCreatedAtAsc("PENDING");
        for (OutboxEvent event : events) {
            // Relay only this service's own event; unified order publisher owns order events.
            if (!"TICKET_CHECKED_IN".equals(event.eventType)) continue;
            try {
            String body = mapper.writeValueAsString(Map.of("eventId",event.eventId,"eventType",event.eventType,
                    "aggregateId",event.aggregateId,"payload",mapper.readTree(event.payload)));
            CorrelationData confirmation = new CorrelationData(event.eventId);
            rabbit.setMandatory(true);
            rabbit.convertAndSend(exchange, routingKey(event.eventType), body, message -> {
                message.getMessageProperties().setMessageId(event.eventId);
                message.getMessageProperties().setContentType("application/json");
                message.getMessageProperties().setDeliveryMode(org.springframework.amqp.core.MessageDeliveryMode.PERSISTENT);
                return message;
            }, confirmation);
            var confirm = confirmation.getFuture().get(5,TimeUnit.SECONDS);
            if (!confirm.isAck() || confirmation.getReturned() != null)
                throw new IllegalStateException("Event publish not confirmed or unroutable");
            event.status = "SENT";
            event.sentAt = LocalDateTime.now();
            log.info("outbox.published eventId={} type={}", event.eventId, event.eventType);
            } catch (Exception failure) {
                // Leave original row PENDING. A later scan may safely publish the same business id again.
                log.warn("outbox.pending eventId={} reason={}",event.eventId,failure.getClass().getSimpleName());
                if (failure instanceof InterruptedException) { Thread.currentThread().interrupt();return; }
            }
        }
    }

    private static String routingKey(String eventType) {
        if ("TICKET_CHECKED_IN".equals(eventType)) {
            return "ticket.checked_in";
        }
        return "order." + eventType.toLowerCase().replace("order_", "").replace('_', '.');
    }
}
