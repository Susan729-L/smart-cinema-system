package edu.cinema.order.repo;

import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

import java.math.BigDecimal;

/**
 * ticket 表写入（成员5建表，成员4支付成功事务内写入；不维护 checked_in）。
 * ticket_code 唯一、(showtime_id, showtime_seat_id) 唯一是防重复票券的数据库防线。
 */
@Repository
public class TicketRepository {

    private final JdbcTemplate jdbc;

    public TicketRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    public long insert(String ticketCode, long orderId, String orderNo, long showtimeId,
                       long showtimeSeatId, String seatLabel, BigDecimal price) {
        return jdbc.update(
                "INSERT INTO ticket (ticket_code, order_id, order_no, showtime_id, showtime_seat_id,"
                        + " seat_label, price, checked_in) VALUES (?,?,?,?,?,?,?, 0)",
                ticketCode, orderId, orderNo, showtimeId, showtimeSeatId, seatLabel, price);
    }

    /** 按订单查票券码（支付成功后存在；前端展示用，主库读）。 */
    public java.util.Optional<String> findTicketCodeByOrderNo(String orderNo) {
        return jdbc.queryForList("SELECT ticket_code FROM ticket WHERE order_no = ?",
                String.class, orderNo).stream().findFirst();
    }

    public int voidByOrder(String orderNo) {
        // 保留原票券，退款事务内作废；历史检票与票券码均可追溯。
        return jdbc.update("UPDATE ticket SET status='VOIDED' WHERE order_no = ? AND checked_in = 0 AND status='VALID'", orderNo);
    }

    public long countCheckedInByShowtime(long showtimeId) {
        Long n = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ticket WHERE showtime_id = ? AND checked_in = 1",
                Long.class, showtimeId);
        return n == null ? 0 : n;
    }

    public long countCheckedInByOrder(long orderId) {
        // 加锁当前读：RR下不能使用事务早期建立的快照判断退款资格。
        return jdbc.queryForList("SELECT id FROM ticket WHERE order_id=? AND checked_in=1 FOR UPDATE",
                Long.class, orderId).size();
    }

    public void insertRefundRecord(String orderNo, BigDecimal amount, String reason) {
        jdbc.update("INSERT INTO refund_record (order_no, amount, reason) VALUES (?,?,?)",
                orderNo, amount, reason);
    }
}
