package edu.cinema.order.domain;

/** showtime_seat 表行。 */
public record SeatRow(
        long id,
        long showtimeId,
        long seatId,
        String seatCode,
        int rowNum,
        int number,
        SeatStatus status,
        Long orderId,
        String lockToken) {
}
