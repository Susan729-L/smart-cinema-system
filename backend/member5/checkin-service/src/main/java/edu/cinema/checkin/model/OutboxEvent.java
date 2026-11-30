package edu.cinema.checkin.model;

import jakarta.persistence.Column;
import jakarta.persistence.Entity;
import jakarta.persistence.Id;
import jakarta.persistence.Table;

import java.time.LocalDateTime;

/** 事务发件箱：核销成功事件与业务更新在同一事务内落库。 */
@Entity
@Table(name = "outbox_event")
public class OutboxEvent {

    @Id
    @Column(name = "event_id", length = 64)
    public String eventId;

    @Column(name = "aggregate_id", nullable = false, length = 64)
    public String aggregateId;

    @Column(name = "event_type", nullable = false, length = 64)
    public String eventType;

    @Column(name = "payload", nullable = false, columnDefinition = "json")
    public String payload;

    @Column(name = "status", nullable = false, length = 16)
    public String status = "PENDING";

    @Column(name = "created_at", nullable = false)
    public LocalDateTime createdAt = LocalDateTime.now();

    @Column(name = "sent_at")
    public LocalDateTime sentAt;

    public OutboxEvent() {
    }

    public OutboxEvent(String eventId, String aggregateId, String eventType, String payload) {
        this.eventId = eventId;
        this.aggregateId = aggregateId;
        this.eventType = eventType;
        this.payload = payload;
    }
}
