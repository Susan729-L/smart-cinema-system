package edu.cinema.order.domain;

/**
 * 座位占用状态（订单侧事实来源，写主库）：
 * AVAILABLE → HELD（创建订单）→ SOLD（支付）/ AVAILABLE（取消、超时）。
 */
public enum SeatStatus {
    AVAILABLE,
    HELD,
    SOLD
}
