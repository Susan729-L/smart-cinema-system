package edu.cinema.order.repo;

import edu.cinema.order.domain.OrderRow;
import edu.cinema.order.domain.OrderStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.jdbc.support.GeneratedKeyHolder;
import org.springframework.jdbc.support.KeyHolder;
import org.springframework.stereotype.Repository;

import java.sql.PreparedStatement;
import java.sql.Statement;
import java.sql.Timestamp;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Optional;

/**
 * orders 表仓储。所有写与强一致读取走主库（不切 replica）；
 * 状态迁移一律条件更新并检查受影响行数（P3-07）。
 */
@Repository
public class OrderRepository {

    private final JdbcTemplate jdbc;

    public OrderRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public static final RowMapper<OrderRow> MAPPER = (rs, i) -> new OrderRow(
            rs.getLong("id"),
            rs.getString("order_no"),
            rs.getLong("user_id"),
            rs.getLong("showtime_id"),
            rs.getLong("seat_id"),
            rs.getLong("showtime_seat_id"),
            rs.getString("seat_code"),
            OrderStatus.valueOf(rs.getString("status")),
            rs.getBigDecimal("amount"),
            rs.getString("idempotency_key"),
            toLdt(rs.getTimestamp("expire_at")),
            rs.getString("lock_token"),
            toLdt(rs.getTimestamp("created_at")),
            toLdt(rs.getTimestamp("paid_at")),
            toLdt(rs.getTimestamp("cancelled_at")));

    private static LocalDateTime toLdt(Timestamp ts) {
        return ts == null ? null : ts.toLocalDateTime();
    }

    public long insert(OrderRow order) {
        KeyHolder key = new GeneratedKeyHolder();
        jdbc.update(con -> {
            PreparedStatement ps = con.prepareStatement(
                    "INSERT INTO orders (order_no, user_id, showtime_id, seat_id, showtime_seat_id, seat_code,"
                            + " status, amount, idempotency_key, expire_at, lock_token) VALUES (?,?,?,?,?,?,?,?,?,?,?)",
                    Statement.RETURN_GENERATED_KEYS);
            ps.setString(1, order.orderNo());
            ps.setLong(2, order.userId());
            ps.setLong(3, order.showtimeId());
            ps.setLong(4, order.seatId());
            ps.setLong(5, order.showtimeSeatId());
            ps.setString(6, order.seatCode());
            ps.setString(7, order.status().name());
            ps.setBigDecimal(8, order.amount());
            ps.setString(9, order.idempotencyKey());
            ps.setTimestamp(10, Timestamp.valueOf(order.expireAt()));
            ps.setString(11, order.lockToken());
            return ps;
        }, key);
        Number id = null;
        if (key.getKeys() != null && key.getKeys().get("id") instanceof Number n) {
            id = n; // H2 会同时返回 id 与 created_at 等生成键
        } else if (key.getKey() != null) {
            id = key.getKey(); // MySQL 只返回自增主键
        }
        if (id == null) {
            throw new IllegalStateException("no generated id for order " + order.orderNo());
        }
        return id.longValue();
    }

    /** 强一致读取：主库。 */
    public Optional<OrderRow> findByOrderNo(String orderNo) {
        List<OrderRow> rows = jdbc.query("SELECT * FROM orders WHERE order_no = ?", MAPPER, orderNo);
        return rows.stream().findFirst();
    }

    public Optional<OrderRow> findById(long id) {
        List<OrderRow> rows = jdbc.query("SELECT * FROM orders WHERE id = ?", MAPPER, id);
        return rows.stream().findFirst();
    }

    /** 幂等：按 Idempotency-Key 查原订单。 */
    public Optional<OrderRow> findByIdempotencyKey(String key) {
        List<OrderRow> rows = jdbc.query("SELECT * FROM orders WHERE idempotency_key = ?", MAPPER, key);
        return rows.stream().findFirst();
    }

    /**
     * 条件更新：PENDING → PAID / PENDING → CANCELLED。
     *
     * @return 受影响行数；0 表示状态已变（终态冲突 409）
     */
    public int transition(long orderId, OrderStatus from, OrderStatus to, String timeColumn) {
        return jdbc.update(
                "UPDATE orders SET status = ?, " + timeColumn + " = CURRENT_TIMESTAMP"
                        + " WHERE id = ? AND status = ?",
                to.name(), orderId, from.name());
    }

    public Optional<OrderRow> lockById(long id) {
        return jdbc.query("SELECT * FROM orders WHERE id=? FOR UPDATE", MAPPER, id).stream().findFirst();
    }

    public List<OrderRow> findByShowtimeAndStatus(long showtimeId, OrderStatus status) {
        return jdbc.query("SELECT * FROM orders WHERE showtime_id = ? AND status = ? ORDER BY id FOR UPDATE",
                MAPPER, showtimeId, status.name());
    }

    public long countByShowtimeAndStatus(long showtimeId, OrderStatus status) {
        return jdbc.queryForList("SELECT id FROM orders WHERE showtime_id=? AND status=? ORDER BY id FOR UPDATE",
                Long.class,showtimeId,status.name()).size();
    }

    /** 已过期的 PENDING 订单（超时消费者与对账巡检用，主库读）。 */
    public List<OrderRow> findExpiredPending(LocalDateTime now, int limit) {
        return jdbc.query(
                "SELECT * FROM orders WHERE status = 'PENDING' AND expire_at < ? ORDER BY expire_at LIMIT ?",
                MAPPER, Timestamp.valueOf(now), limit);
    }

    /** 本人历史订单列表（允许短暂延迟，副本读）。 */
    public List<OrderRow> findByUserId(long userId, int limit, int offset) {
        return edu.cinema.order.config.DataSourceRoute.replica(() -> jdbc.query(
                "SELECT * FROM orders WHERE user_id = ? ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?",
                MAPPER, userId, limit, offset));
    }

    /** ADMIN 全量订单列表（管理视角，允许短暂延迟，副本读）。 */
    public List<OrderRow> findAll(int limit, int offset) {
        return edu.cinema.order.config.DataSourceRoute.replica(() -> jdbc.query(
                "SELECT * FROM orders ORDER BY created_at DESC, id DESC LIMIT ? OFFSET ?",
                MAPPER, limit, offset));
    }
}
