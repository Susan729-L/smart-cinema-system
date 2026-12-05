package edu.cinema.order.service;

import org.springframework.stereotype.Service;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import edu.cinema.order.web.BizException;
import java.time.*;
import java.math.BigDecimal;
import java.util.*;

/** 课程运营统计。收入为模拟款项；支付与退款分别按发生日期计算，订单按创建日期。 */
@Service
public class StatisticsService {
    private final JdbcTemplate jdbc;
    private final Clock clock;
    @Autowired public StatisticsService(JdbcTemplate jdbc) { this(jdbc,Clock.system(ZoneId.of("Asia/Shanghai"))); }
    public StatisticsService(JdbcTemplate jdbc,Clock clock) { this.jdbc=jdbc;this.clock=clock; }
    public record Day(String date,long orders,BigDecimal paidAmount,BigDecimal refundedAmount,BigDecimal netAmount) {}
    public record Totals(long orders,BigDecimal paidAmount,BigDecimal refundedAmount,BigDecimal netAmount,long checkedIn) {}
    public record Result(String timezone,String rangeStart,String rangeEndExclusive,String generatedAt,
                         boolean simulatedPayments,Totals totals,List<Day> daily,Map<String,Long> orderStates,Map<String,Long> seatStates) {}
    public Result report(int days) {
        if(days<1 || days>31) throw BizException.badRequest("INVALID_DAYS","days must be 1 to 31");
        LocalDate end=LocalDate.now(clock).plusDays(1),start=end.minusDays(days);
        LocalDateTime from=start.atStartOfDay(),until=end.atStartOfDay();
        Map<String,Long> created=new HashMap<>();Map<String,BigDecimal> paid=new HashMap<>(),refunds=new HashMap<>();
        jdbc.query("SELECT CAST(created_at AS DATE) AS report_date,COUNT(*) n FROM orders WHERE created_at>=? AND created_at<? GROUP BY CAST(created_at AS DATE)",rs->{created.put(rs.getDate("report_date").toLocalDate().toString(),rs.getLong("n"));},from,until);
        jdbc.query("SELECT CAST(paid_at AS DATE) AS report_date,SUM(amount) amount FROM orders WHERE status IN ('PAID','REFUNDED') AND paid_at>=? AND paid_at<? GROUP BY CAST(paid_at AS DATE)",rs->{paid.put(rs.getDate("report_date").toLocalDate().toString(),rs.getBigDecimal("amount"));},from,until);
        jdbc.query("SELECT CAST(refunded_at AS DATE) AS report_date,SUM(amount) amount FROM orders WHERE status='REFUNDED' AND refunded_at>=? AND refunded_at<? GROUP BY CAST(refunded_at AS DATE)",rs->{refunds.put(rs.getDate("report_date").toLocalDate().toString(),rs.getBigDecimal("amount"));},from,until);
        var daily=new ArrayList<Day>();long count=0;BigDecimal gross=BigDecimal.ZERO,returned=BigDecimal.ZERO;
        for(LocalDate date=start;date.isBefore(end);date=date.plusDays(1)) {
            String key=date.toString();long orders=created.getOrDefault(key,0L);var incoming=paid.getOrDefault(key,BigDecimal.ZERO);var refunded=refunds.getOrDefault(key,BigDecimal.ZERO);
            daily.add(new Day(key,orders,incoming,refunded,incoming.subtract(refunded)));count+=orders;gross=gross.add(incoming);returned=returned.add(refunded);
        }
        var states=new LinkedHashMap<String,Long>();for(String s:List.of("PENDING","PAID","CANCELLED","REFUNDED"))states.put(s,0L);
        jdbc.query("SELECT status,COUNT(*) n FROM orders WHERE created_at>=? AND created_at<? GROUP BY status",rs->{states.put(rs.getString("status"),rs.getLong("n"));},from,until);
        var seats=new LinkedHashMap<String,Long>();for(String s:List.of("AVAILABLE","HELD","SOLD"))seats.put(s,0L);
        jdbc.query("SELECT status,COUNT(*) n FROM showtime_seat GROUP BY status",rs->{seats.put(rs.getString("status"),rs.getLong("n"));});
        Long checked=jdbc.queryForObject("SELECT COUNT(*) FROM ticket WHERE checked_in=1 AND checked_at>=? AND checked_at<?",Long.class,from,until);
        return new Result("Asia/Shanghai",from.toString(),until.toString(),LocalDateTime.now(clock).toString(),true,
                new Totals(count,gross,returned,gross.subtract(returned),checked==null?0:checked),daily,states,seats);
    }
}
