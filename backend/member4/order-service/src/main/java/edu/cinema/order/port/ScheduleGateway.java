package edu.cinema.order.port;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;

/**
 * 排期数据网关（成员3内部接口）。
 *
 * <p>订单服务只读取场次/物理座位，不维护电影/影厅/物理座位数据；
 * 物理座位与 {@code showtime_seat} 占用状态由订单服务叠加。</p>
 */
public interface ScheduleGateway {

    /** 场次完整快照（成员3 {@code GET /internal/showtimes/{id}}）。 */
    record ShowtimeSnapshot(
            long id,
            long movieId,
            long cinemaId,
            long hallId,
            LocalDateTime startTime,
            LocalDateTime endTime,
            BigDecimal price,
            String status,
            String saleStatus,
            int version,
            int initializedVersion,
            LocalDateTime saleCutoff) {
    }

    /** 影厅启用的物理座位（成员3 {@code GET /internal/halls/{id}/seats}）。 */
    record PhysicalSeat(long seatId, String seatCode, int row, int number) {
    }

    /** 场次快照：强一致性读取，创建订单校验票价/开售状态用。 */
    ShowtimeSnapshot getShowtime(long showtimeId);

    /** 公众可售详情：统一由排期校验电影、状态、初始化版本和停售时间。 */
    ShowtimeSnapshot getPublicShowtime(long showtimeId);

    /** 影厅物理座位。 */
    List<PhysicalSeat> getHallSeats(long hallId);
}
