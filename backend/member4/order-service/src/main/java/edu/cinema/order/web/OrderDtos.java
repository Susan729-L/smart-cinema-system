package edu.cinema.order.web;

import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/** 订单接口响应 DTO（成员2契约：创建返回顶层 orderNo；查询返回顶层 status）。 */
public final class OrderDtos {

    private OrderDtos() {
    }

    public record CreateOrderRequest(
            @NotNull(message = "must not be null") @Positive(message = "must be positive") Long showtimeId,
            @NotNull(message = "must not be null") @Positive(message = "must be positive") Long seatId) {
    }

    public record OrderResponse(
            String orderNo,
            Long userId,
            Long showtimeId,
            Long seatId,
            String seatCode,
            String status,
            BigDecimal amount,
            LocalDateTime createdAt,
            LocalDateTime expireAt,
            String ticketCode) {
    }

    public record PingResponse(String status, long userId, String profile, String route) {
    }
}
