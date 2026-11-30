package edu.cinema.checkin.dto;

import jakarta.validation.constraints.NotBlank;

/**
 * 检票请求。operatorId / operatorName 一律由 Shiro 会话推导，禁止客户端传入。
 * showtimeId 可选，但传入时必须与票券所属场次一致，防止跨场次检票。
 */
public record CheckinRequest(
        @NotBlank(message = "票券码不能为空") String ticketCode,
        Long showtimeId,
        String idempotencyKey
) {
}
