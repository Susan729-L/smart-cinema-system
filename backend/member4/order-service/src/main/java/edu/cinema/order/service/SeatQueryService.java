package edu.cinema.order.service;

import edu.cinema.order.domain.OrderRow;
import edu.cinema.order.domain.OrderStatus;
import edu.cinema.order.domain.SeatRow;
import edu.cinema.order.domain.SeatStatus;
import edu.cinema.order.port.ScheduleGateway;
import edu.cinema.order.repo.SeatRepository;
import edu.cinema.order.web.BizException;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * 场次座位查询（P5-A）：物理座位（成员3）+ 占用状态（订单侧 showtime_seat）叠加。
 * 展示查询允许短暂延迟走只读副本；前端状态仅用于展示，最终以服务端校验为准。
 */
@Service
public class SeatQueryService {

    private final ScheduleGateway schedule;
    private final SeatRepository seats;

    public SeatQueryService(ScheduleGateway schedule, SeatRepository seats) {
        this.schedule = schedule;
        this.seats = seats;
    }

    public record SeatView(long seatId, String seatCode, int row, int number, SeatStatus status) {
    }

    public List<SeatView> getSeats(long showtimeId) {
        ScheduleGateway.ShowtimeSnapshot showtime;
        try {
            showtime = schedule.getShowtime(showtimeId);
        } catch (IllegalArgumentException e) {
            throw BizException.notFound("SHOWTIME_NOT_FOUND", "showtime not found: " + showtimeId);
        }
        List<SeatRow> occupancy = seats.findByShowtime(showtimeId); // 允许延迟：读副本
        Map<Long, SeatRow> byPhysical = new LinkedHashMap<>();
        for (SeatRow row : occupancy) {
            byPhysical.put(row.seatId(), row);
        }
        return schedule.getHallSeats(showtime.hallId()).stream()
                .map(seat -> {
                    SeatRow row = byPhysical.get(seat.seatId());
                    SeatStatus status = row == null ? SeatStatus.AVAILABLE : row.status();
                    return new SeatView(seat.seatId(), seat.seatCode(), seat.row(), seat.number(), status);
                })
                .toList();
    }
}
