package edu.cinema.order.web;

import edu.cinema.order.service.SeatQueryService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 场次座位状态查询（P5-A）：GET /api/showtimes/{id}/seats（成员2 allowlist 公开）。
 * 返回物理座位 + 占用状态（AVAILABLE/HELD/SOLD），前端状态仅用于展示。
 */
@RestController
@RequestMapping("/api/showtimes")
public class SeatQueryController {

    private final SeatQueryService seatQuery;

    public SeatQueryController(SeatQueryService seatQuery) {
        this.seatQuery = seatQuery;
    }

    @GetMapping("/{showtimeId}/seats")
    public List<SeatQueryService.SeatView> seats(@PathVariable long showtimeId) {
        return seatQuery.getSeats(showtimeId);
    }
}
