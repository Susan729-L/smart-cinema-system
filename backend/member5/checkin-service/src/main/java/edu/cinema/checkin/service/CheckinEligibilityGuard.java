package edu.cinema.checkin.service;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;
import org.springframework.transaction.support.TransactionSynchronizationManager;
import org.springframework.web.server.ResponseStatusException;
import org.springframework.http.HttpStatus;
import java.time.LocalDateTime;
import java.util.Map;

/** 共享 MySQL 主库方案。与核销使用同一个 JPA 事务和 DataSource，锁保持到事务结束。
 * 锁顺序：场次 -> 订单 -> 票券。退款先锁订单再检查票券，双方互斥。
 * 独立数据库需要另行实现冻结/核销协议，不能用一次 HTTP 查询冒充此保证。
 */
@Component
public class CheckinEligibilityGuard {
    private final JdbcTemplate jdbc;
    private final boolean sharedSchedule;
    private final String schema;
    private final boolean windowEnabled;
    private final int beforeMinutes, afterMinutes;
    public CheckinEligibilityGuard(JdbcTemplate jdbc,
            @Value("${cinema.checkin.shared-schedule-enabled:true}") boolean sharedSchedule,
            @Value("${cinema.checkin.schedule-schema:cinema_schedule}") String schema,
            @Value("${cinema.checkin.window.enabled:true}") boolean windowEnabled,
            @Value("${cinema.checkin.window.before-minutes:30}") int beforeMinutes,
            @Value("${cinema.checkin.window.after-minutes:15}") int afterMinutes) {
        if (!schema.matches("[A-Za-z0-9_]+") || beforeMinutes<0 || afterMinutes<0
                || beforeMinutes>1440 || afterMinutes>1440) throw new IllegalArgumentException("invalid checkin configuration");
        this.jdbc=jdbc; this.sharedSchedule=sharedSchedule; this.schema=schema;
        this.windowEnabled=windowEnabled; this.beforeMinutes=beforeMinutes; this.afterMinutes=afterMinutes;
    }
    /** 返回拒绝原因；null 表示允许。所有资格事实用加锁的当前读，避免RR快照读过期。 */
    public String reject(long showtimeId, String orderNo, long ticketId, LocalDateTime now) {
        if (!TransactionSynchronizationManager.isActualTransactionActive()) {
            throw new IllegalStateException("checkin eligibility requires the checkin transaction");
        }
        try {
            if (sharedSchedule) {
                var shows=jdbc.queryForList("SELECT status,start_time,end_time FROM "+schema+".showtime WHERE id=? FOR UPDATE", showtimeId);
                if (shows.size()!=1) return "SHOWTIME_NOT_FOUND";
                Map<String,Object> show=shows.get(0);
                var start=time(show.get("start_time"));
                var end=time(show.get("end_time"));
                if (!"SCHEDULED".equals(show.get("status")) || !now.isBefore(end)) return "SHOWTIME_NOT_CHECKINABLE";
                String timeFailure=windowFailure(now,start);
                if(timeFailure!=null)return timeFailure;
            }
            var orders=jdbc.queryForList("SELECT id,status,showtime_id FROM orders WHERE order_no=? FOR UPDATE", orderNo);
            if(orders.size()!=1 || !"PAID".equals(orders.get(0).get("status")))return "ORDER_NOT_PAID";
            var tickets=jdbc.queryForList("SELECT order_id,showtime_id,status,checked_in FROM ticket WHERE id=? FOR UPDATE", ticketId);
            if(tickets.size()!=1)return "INVALID_TICKET";
            var ticket=tickets.get(0);
            if(((Number)ticket.get("order_id")).longValue()!=((Number)orders.get(0).get("id")).longValue()
                    || ((Number)ticket.get("showtime_id")).longValue()!=showtimeId
                    || ((Number)orders.get(0).get("showtime_id")).longValue()!=showtimeId)return "WRONG_SHOWTIME";
            if(!"VALID".equals(ticket.get("status")))return "TICKET_VOIDED";
            if(Boolean.TRUE.equals(ticket.get("checked_in")) || ticket.get("checked_in") instanceof Number n && n.intValue()!=0)
                return "ALREADY_CHECKED_IN";
            return null;
        } catch(org.springframework.dao.DataAccessException e) {
            throw new ResponseStatusException(HttpStatus.SERVICE_UNAVAILABLE,"checkin primary database verification unavailable");
        }
    }
    private static LocalDateTime time(Object value) {
        if(value instanceof LocalDateTime date)return date;
        return ((java.sql.Timestamp)value).toLocalDateTime();
    }
    String windowFailure(LocalDateTime now,LocalDateTime start) {
        if(!windowEnabled)return null;
        if(now.isBefore(start.minusMinutes(beforeMinutes)))return "CHECKIN_TOO_EARLY";
        if(now.isAfter(start.plusMinutes(afterMinutes)))return "CHECKIN_TOO_LATE";
        return null;
    }
}
