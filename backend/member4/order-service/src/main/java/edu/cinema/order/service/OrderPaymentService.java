package edu.cinema.order.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.cinema.order.domain.OrderRow;
import edu.cinema.order.domain.OrderStatus;
import edu.cinema.order.port.CurrentUserPort;
import edu.cinema.order.port.SeatLockPort;
import edu.cinema.order.repo.OrderRepository;
import edu.cinema.order.repo.OutboxRepository;
import edu.cinema.order.repo.SeatRepository;
import edu.cinema.order.repo.TicketRepository;
import edu.cinema.order.web.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 模拟支付（P5-D，1.3 不接真实支付平台）。
 *
 * <p>同一主库事务：订单条件更新 PENDING→PAID + 座位 HELD→SOLD +
 * 写入 ticket（checked_in=0）+ outbox OrderPaid。支付结果强一致读主库；
 * 条件更新受影响行数为 0 返回 409（终态冲突）。</p>
 */
@Service
public class OrderPaymentService {

    private static final Logger log = LoggerFactory.getLogger(OrderPaymentService.class);

    private final CurrentUserPort currentUser;
    private final SeatLockPort seatLock;
    private final OrderRepository orders;
    private final SeatRepository seats;
    private final TicketRepository tickets;
    private final OutboxRepository outbox;
    private final ObjectMapper mapper;
    private final edu.cinema.order.repo.ShowtimeActionRepository actions;

    public OrderPaymentService(CurrentUserPort currentUser, SeatLockPort seatLock,
                               OrderRepository orders, SeatRepository seats,
                               TicketRepository tickets, OutboxRepository outbox,
                               ObjectMapper mapper, edu.cinema.order.repo.ShowtimeActionRepository actions) {
        this.currentUser = currentUser;
        this.seatLock = seatLock;
        this.orders = orders;
        this.seats = seats;
        this.tickets = tickets;
        this.outbox = outbox;
        this.mapper = mapper; this.actions = actions;
    }

    @Transactional
    public OrderRow pay(String orderNo) {
        // 强一致读取主库：先加载真实订单，再做归属检查（P5-D1/P5-G3）
        OrderRow order = orders.findByOrderNo(orderNo)
                .orElseThrow(() -> BizException.notFound("ORDER_NOT_FOUND", "order not found: " + orderNo));
        currentUser.requireOwner(order.userId());
        if (actions.isFrozen(order.showtimeId())) {
            throw BizException.conflict("SHOWTIME_FROZEN", "showtime sale frozen");
        }
        order = orders.lockById(order.id()).orElseThrow();

        int updated = orders.transition(order.id(), OrderStatus.PENDING, OrderStatus.PAID, "paid_at");
        if (updated != 1) {
            log.info("order_pay conflict orderNo={} currentStatus={}", orderNo, order.status());
            throw BizException.conflict("ORDER_STATE_CONFLICT",
                    "order is not PENDING, cannot pay");
        }

        int sold = seats.markSold(order.showtimeSeatId(), order.id());
        if (sold != 1) {
            // 异常：订单刚转为 PAID 但座位不是本订单 HELD —— 回滚，保持订单 PENDING
            throw new IllegalStateException("seat not HELD by this order during payment: " + orderNo);
        }

        String ticketCode = OrderIds.ticketCode();
        tickets.insert(ticketCode, order.id(), order.orderNo(), order.showtimeId(),
                order.showtimeSeatId(), order.seatCode(), order.amount());

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orderNo", orderNo);
        payload.put("status","PAID");payload.put("stateVersion",2);
        payload.put("userId", order.userId());
        payload.put("showtimeId", order.showtimeId());
        payload.put("seatId", order.seatId());
        payload.put("ticketCode", ticketCode);
        payload.put("amount", order.amount());
        payload.put("traceId", MDC.get("traceId"));
        outbox.insert(OrderIds.eventId("OrderPaid", orderNo), orderNo, "OrderPaid", json(payload));

        // 座位已 SOLD，按 token 释放 Redis 占座键（键用物理 seatId，比较值相等才删除）
        seatLock.release(order.showtimeId(), order.seatId(), order.lockToken());

        try (var scope = MDC.putCloseable("orderId", orderNo)) {
            log.info("order_paid userId={} orderNo={} state=PAID ticketCode={}",
                    order.userId(), orderNo, ticketCode);
        }
        return orders.findById(order.id()).orElseThrow();
    }

    private String json(Map<String, Object> payload) {
        try {
            return mapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("event payload serialize failed", e);
        }
    }
}
