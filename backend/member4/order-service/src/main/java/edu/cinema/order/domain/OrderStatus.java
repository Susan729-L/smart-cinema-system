package edu.cinema.order.domain;

/** 订单状态机（设计方案 6.1）：PENDING → PAID；PENDING → CANCELLED。终态不可再变。 */
public enum OrderStatus {
    PENDING,
    PAID,
    CANCELLED,
    REFUNDED;

    public boolean isTerminal() {
        return this != PENDING;
    }
}
