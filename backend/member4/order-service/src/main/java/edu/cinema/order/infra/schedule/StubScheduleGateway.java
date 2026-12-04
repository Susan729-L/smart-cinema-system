package edu.cinema.order.infra.schedule;

import edu.cinema.order.port.ScheduleGateway;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 排期网关本地桩（独立开发用）：固定场次 1、1号厅 10 个座位、票价 35.00。
 * 只用于 local profile 联调与测试，不能冒充成员3真实排期数据。
 */
public class StubScheduleGateway implements ScheduleGateway {

    public static final long SHOWTIME_ID = 1;
    public static final long HALL_ID = 1;
    public static final BigDecimal PRICE = new BigDecimal("35.00");

    private final LocalDateTime startTime;
    private final LocalDateTime endTime;
    private final LocalDateTime saleCutoff;

    public StubScheduleGateway() {
        // 固定未来的演示场次：2026-12-20 10:00-12:00，停售 09:55
        this.startTime = LocalDateTime.of(2026, 12, 20, 10, 0);
        this.endTime = LocalDateTime.of(2026, 12, 20, 12, 0);
        this.saleCutoff = LocalDateTime.of(2026, 12, 20, 9, 55);
    }

    @Override
    public ShowtimeSnapshot getShowtime(long showtimeId) {
        if (showtimeId != SHOWTIME_ID) {
            throw new IllegalArgumentException("showtime not found: " + showtimeId);
        }
        return new ShowtimeSnapshot(SHOWTIME_ID, 1, 1, HALL_ID, startTime, endTime,
                PRICE, "SCHEDULED", "OPEN", 1, 1, saleCutoff);
    }

    @Override
    public ShowtimeSnapshot getPublicShowtime(long id) {
        try { return getShowtime(id); }
        catch (IllegalArgumentException e) { throw edu.cinema.order.web.BizException.notFound("SHOWTIME_NOT_FOUND", "showtime not found: " + id); }
    }

    @Override
    public List<PhysicalSeat> getHallSeats(long hallId) {
        if (hallId != HALL_ID) {
            throw new IllegalArgumentException("hall not found: " + hallId);
        }
        return List.of(
                seat(101, "1-1", 1, 1), seat(102, "1-2", 1, 2), seat(103, "1-3", 1, 3),
                seat(104, "1-4", 1, 4), seat(105, "1-5", 1, 5),
                seat(106, "2-1", 2, 1), seat(107, "2-2", 2, 2), seat(108, "2-3", 2, 3),
                seat(109, "2-4", 2, 4), seat(110, "2-5", 2, 5));
    }

    private static PhysicalSeat seat(long id, String code, int row, int number) {
        return new PhysicalSeat(id, code, row, number);
    }
}
