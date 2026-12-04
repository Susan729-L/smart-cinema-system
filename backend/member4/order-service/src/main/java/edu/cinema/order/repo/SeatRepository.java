package edu.cinema.order.repo;

import edu.cinema.order.config.DataSourceRoute;
import edu.cinema.order.domain.SeatRow;
import edu.cinema.order.domain.SeatStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;
import org.springframework.stereotype.Repository;

import java.util.List;
import java.util.Optional;

/**
 * showtime_seat 表仓储（P1-03、P3）。
 *
 * <p>占用状态变更全部是带旧状态条件的 UPDATE + 受影响行数检查，
 * 配合 (showtime_id, seat_id) 唯一索引，即使 Redis 锁失效/过期，
 * 数据库仍是防超卖最终防线（P3-08）。</p>
 */
@Repository
public class SeatRepository {

    private final JdbcTemplate jdbc;

    public SeatRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public static final RowMapper<SeatRow> MAPPER = (rs, i) -> new SeatRow(
            rs.getLong("id"),
            rs.getLong("showtime_id"),
            rs.getLong("seat_id"),
            rs.getString("seat_code"),
            rs.getInt("seat_row"),
            rs.getInt("seat_number"),
            SeatStatus.valueOf(rs.getString("status")),
            (Long) rs.getObject("order_id"),
            rs.getString("lock_token"));

    /** 初始化/重放座位快照：存在则跳过，不重置已有占用（成员3 initialize 契约）。 */
    public int upsertIgnore(long showtimeId, long seatId, String seatCode, int row, int number) {
        return jdbc.update(
                "INSERT INTO showtime_seat (showtime_id, seat_id, seat_code, seat_row, seat_number, status)"
                        + " SELECT ?,?,?,?,?,'AVAILABLE'"
                        + " WHERE NOT EXISTS (SELECT 1 FROM showtime_seat WHERE showtime_id = ? AND seat_id = ?)",
                showtimeId, seatId, seatCode, row, number, showtimeId, seatId);
    }

    /** 展示查询：允许短暂延迟，走只读副本（P3-02）。 */
    public List<SeatRow> findByShowtime(long showtimeId) {
        return DataSourceRoute.replica(() ->
                jdbc.query("SELECT * FROM showtime_seat WHERE showtime_id = ? ORDER BY seat_row, seat_number",
                        MAPPER, showtimeId));
    }

    public List<SeatRow> findByShowtimeOnMaster(long id) {
        return DataSourceRoute.master(() -> jdbc.query("SELECT * FROM showtime_seat WHERE showtime_id=? ORDER BY seat_row,seat_number", MAPPER, id));
    }

    public int releaseRefunded(long seatRowId, long orderId) {
        return jdbc.update("UPDATE showtime_seat SET status='AVAILABLE',order_id=NULL,lock_token=NULL WHERE id=? AND order_id=? AND status='SOLD'", seatRowId, orderId);
    }

    /** 创建订单前的可售性判断：强一致读取，走主库（P3-03）。 */
    public Optional<SeatRow> findByShowtimeAndSeatId(long showtimeId, long seatId) {
        List<SeatRow> rows = jdbc.query(
                "SELECT * FROM showtime_seat WHERE showtime_id = ? AND seat_id = ?",
                MAPPER, showtimeId, seatId);
        return rows.stream().findFirst();
    }

    /**
     * 条件占座：AVAILABLE → HELD。数据库最终防线。
     *
     * @return 1 表示占座成功；0 表示座位已被他人占用
     */
    public int tryHold(long showtimeId, long seatId, long orderId, String lockToken) {
        return jdbc.update(
                "UPDATE showtime_seat SET status = 'HELD', order_id = ?, lock_token = ?"
                        + " WHERE showtime_id = ? AND seat_id = ? AND status = 'AVAILABLE'",
                orderId, lockToken, showtimeId, seatId);
    }

    /** 支付：HELD → SOLD，仅限本订单占用的座位。 */
    public int markSold(long seatRowId, long orderId) {
        return jdbc.update(
                "UPDATE showtime_seat SET status = 'SOLD' WHERE id = ? AND status = 'HELD' AND order_id = ?",
                seatRowId, orderId);
    }

    /** 取消/超时：HELD → AVAILABLE，仅限本订单占用的座位；重复释放返回 0 但无害。 */
    public int releaseByOrder(long seatRowId, long orderId) {
        return jdbc.update(
                "UPDATE showtime_seat SET status = 'AVAILABLE', order_id = NULL, lock_token = NULL"
                        + " WHERE id = ? AND status = 'HELD' AND order_id = ?",
                seatRowId, orderId);
    }

    public long countByStatus(long showtimeId, SeatStatus status) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM showtime_seat WHERE showtime_id = ? AND status = ?",
                Long.class, showtimeId, status.name());
        return n == null ? 0 : n;
    }

    public long countAll(long showtimeId) {
        Long n = jdbc.queryForObject("SELECT COUNT(*) FROM showtime_seat WHERE showtime_id = ?",
                Long.class, showtimeId);
        return n == null ? 0 : n;
    }

    /** 通过 showtime_seat 行 ID 反查物理 seat_id（幂等输入比对用，主库读）。 */
    public java.util.Optional<Long> findSeatIdByRowId(long seatRowId) {
        List<Long> ids = jdbc.queryForList("SELECT seat_id FROM showtime_seat WHERE id = ?",
                Long.class, seatRowId);
        return ids.stream().findFirst();
    }

    /** 对账巡检：HELD 但订单已非 PENDING 或订单不存在的座位（主库读）。 */
    public List<SeatRow> findHeldInconsistencies(int limit) {
        return jdbc.query(
                "SELECT s.* FROM showtime_seat s LEFT JOIN orders o ON o.id = s.order_id"
                        + " WHERE s.status = 'HELD' AND (o.id IS NULL OR o.status <> 'PENDING')"
                        + " LIMIT ?",
                MAPPER, limit);
    }

    /** 对账修复：无条件释放 HELD 座位（仅用于已确认订单缺失/已取消的异常数据）。 */
    public int forceRelease(long seatRowId) {
        return jdbc.update(
                "UPDATE showtime_seat SET status = 'AVAILABLE', order_id = NULL, lock_token = NULL"
                        + " WHERE id = ? AND status = 'HELD'",
                seatRowId);
    }

    /** 对账修复：已支付订单的 HELD 座位修正为 SOLD。 */
    public int forceSold(long seatRowId, long orderId) {
        return jdbc.update(
                "UPDATE showtime_seat SET status = 'SOLD' WHERE id = ? AND status = 'HELD' AND order_id = ?",
                seatRowId, orderId);
    }
}
