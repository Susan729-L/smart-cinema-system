package edu.cinema.order.service;

import edu.cinema.order.domain.SeatRow;
import edu.cinema.order.domain.SeatStatus;
import edu.cinema.order.port.ScheduleGateway;
import edu.cinema.order.repo.SeatRepository;
import edu.cinema.order.web.BizException;
import org.springframework.stereotype.Service;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/** 排期公众可售门 + 订单占用；缺失初始化记录绝不推定 AVAILABLE。 */
@Service
public class SeatQueryService {
    private final ScheduleGateway schedule;
    private final SeatRepository seats;
    public SeatQueryService(ScheduleGateway schedule, SeatRepository seats) {
        this.schedule = schedule; this.seats = seats;
    }
    public record SeatView(long seatId, String seatCode, int row, int number, SeatStatus status,
                           long showtimeSeatId, String seatNo) {}
    public List<SeatView> getSeats(long showtimeId) {
        var showtime = schedule.getPublicShowtime(showtimeId);
        var physical = schedule.getHallSeats(showtime.hallId());
        Map<Long, SeatRow> occupancy = index(seats.findByShowtime(showtimeId));
        var replica = occupancy;
        if (physical.stream().anyMatch(s -> !replica.containsKey(s.seatId()))) {
            occupancy = index(seats.findByShowtimeOnMaster(showtimeId));
        }
        final var initialized = occupancy;
        if (physical.isEmpty() || physical.stream().anyMatch(s -> !initialized.containsKey(s.seatId()))) {
            throw BizException.conflict("SEATS_NOT_INITIALIZED", "full seat initialization required");
        }
        return physical.stream().map(s -> {
            var row = initialized.get(s.seatId());
            return new SeatView(s.seatId(), s.seatCode(), s.row(), s.number(), row.status(), row.id(), s.seatCode());
        }).toList();
    }
    private Map<Long, SeatRow> index(List<SeatRow> rows) {
        return rows.stream().collect(Collectors.toMap(SeatRow::seatId, Function.identity()));
    }
}
