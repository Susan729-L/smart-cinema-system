package edu.cinema.order.repo;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * outbox_event 表仓储（P4-03）。表结构与成员5一致：
 * event_id PK / aggregate_id / event_type / payload(JSON) / status / created_at / sent_at。
 * 订单与 outbox 在同一 MySQL 事务提交（8.2），发布器异步扫描发送。
 */
@Repository
public class OutboxRepository {

    private final JdbcTemplate jdbc;

    public OutboxRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public record OutboxRow(String eventId, String aggregateId, String eventType,
                            String payloadJson, String status, LocalDateTime createdAt) {
    }

    public void insert(String eventId, String aggregateId, String eventType, String payloadJson) {
        jdbc.update(
                "INSERT INTO outbox_event (event_id, aggregate_id, event_type, payload, status) VALUES (?,?,?,?, 'PENDING')",
                eventId, aggregateId, eventType, payloadJson);
    }

    public List<OutboxRow> fetchPending(int limit) {
        return jdbc.query(
                "SELECT event_id, aggregate_id, event_type, payload, status, created_at"
                        + " FROM outbox_event WHERE status = 'PENDING' ORDER BY created_at LIMIT ?",
                (rs, i) -> new OutboxRow(
                        rs.getString("event_id"),
                        rs.getString("aggregate_id"),
                        rs.getString("event_type"),
                        rs.getString("payload"),
                        rs.getString("status"),
                        rs.getTimestamp("created_at").toLocalDateTime()),
                limit);
    }

    /** 发布确认成功后标记 SENT。重复标记无害（幂等）。 */
    public int markSent(String eventId) {
        return jdbc.update(
                "UPDATE outbox_event SET status = 'SENT', sent_at = CURRENT_TIMESTAMP"
                        + " WHERE event_id = ? AND status = 'PENDING'",
                eventId);
    }

    public Optional<LocalDateTime> findSentAt(String eventId) {
        List<Timestamp> ts = jdbc.query(
                "SELECT sent_at FROM outbox_event WHERE event_id = ?",
                (rs, i) -> rs.getTimestamp("sent_at"), eventId);
        return ts.isEmpty() || ts.get(0) == null
                ? Optional.empty()
                : Optional.of(ts.get(0).toLocalDateTime());
    }

    public long countByStatus(String status) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM outbox_event WHERE status = ?",
                Long.class, status);
        return n == null ? 0 : n;
    }
}
