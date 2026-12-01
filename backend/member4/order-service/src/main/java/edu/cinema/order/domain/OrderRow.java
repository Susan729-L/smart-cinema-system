package edu.cinema.order.domain;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** orders 表行（主库事实来源）。 */
public record OrderRow(
        long id,
        String orderNo,
        long userId,
        long showtimeId,
        long seatId,
        long showtimeSeatId,
        String seatCode,
        OrderStatus status,
        BigDecimal amount,
        String idempotencyKey,
        LocalDateTime expireAt,
        String lockToken,
        LocalDateTime createdAt,
        LocalDateTime paidAt,
        LocalDateTime cancelledAt) {
}
