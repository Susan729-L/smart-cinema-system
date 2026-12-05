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
import edu.cinema.order.web.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 订单取消（P5-E 主动取消 / P5-F 超时取消共用核心）。
 *
 * <p>同一主库事务：订单条件更新 PENDING→CANCELLED + 座位 HELD→AVAILABLE +
 * outbox OrderCancelled；随后按 token 释放 Redis。
 * 已支付（PAID）不能被取消（6.1 状态机）；重复取消幂等。</p>
 */
@Service
public class OrderCancelService {

    private static final Logger log = LoggerFactory.getLogger(OrderCancelService.class);

    private final CurrentUserPort currentUser;
    private final SeatLockPort seatLock;
    private final OrderRepository orders;
    private final SeatRepository seats;
    private final OutboxRepository outbox;
    private final ObjectMapper mapper;

    public OrderCancelService(CurrentUserPort currentUser, SeatLockPort seatLock,
                              OrderRepository orders, SeatRepository seats,
                              OutboxRepository outbox, ObjectMapper mapper) {
        this.currentUser = currentUser;
        this.seatLock = seatLock;
        this.orders = orders;
        this.seats = seats;
        this.outbox = outbox;
        this.mapper = mapper;
    }

    /** 用户主动取消：仅本人；终态冲突 409（P5-E2：已支付/已取消）。 */
    @Transactional
    public OrderRow cancelByUser(String orderNo) {
        OrderRow order = orders.findByOrderNo(orderNo)
                .orElseThrow(() -> BizException.notFound("ORDER_NOT_FOUND", "order not found: " + orderNo));
        currentUser.requireOwner(order.userId());
        if (order.status() != OrderStatus.PENDING) {
            throw BizException.conflict("ORDER_STATE_CONFLICT",
                    "order is not PENDING, cannot cancel");
        }
        if (!cancelCore(order, "user")) {
            throw BizException.conflict("ORDER_STATE_CONFLICT", "order state changed concurrently");
        }
        return orders.findById(order.id()).orElseThrow();
    }

    /**
     * 超时/对账取消核心：幂等。
     *
     * @return true 表示本次完成了取消；false 表示无需动作（已支付/已取消）
     */
    @Transactional
    public boolean cancelCore(OrderRow order, String reason) {
        if (order.status() == OrderStatus.PAID) {
            log.info("order_timeout skip paid orderNo={}", order.orderNo());
            return false; // PAID 不得取消（6.1）
        }
        if (order.status() == OrderStatus.CANCELLED) {
            log.info("order_timeout already cancelled orderNo={}", order.orderNo());
            return false; // 幂等结束
        }

        int updated = orders.transition(order.id(), OrderStatus.PENDING, OrderStatus.CANCELLED, "cancelled_at");
        if (updated != 1) {
            // 竞争：支付/其他取消者已先胜出（T05：最终只能是 PAID 或 CANCELLED）
            log.info("order_cancel race_lost orderNo={} currentStatus={}", order.orderNo(),
                    orders.findById(order.id()).map(o -> o.status().name()).orElse("?"));
            return false;
        }

        int released = seats.releaseByOrder(order.showtimeSeatId(), order.id());
        if (released != 1) {
            log.warn("order_cancel seat_not_held orderNo={} seatRowId={}", order.orderNo(), order.showtimeSeatId());
        }

        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orderNo", order.orderNo());
        payload.put("status","CANCELLED");payload.put("stateVersion",2);
        payload.put("userId", order.userId());
        payload.put("showtimeId", order.showtimeId());
        payload.put("seatId", order.seatId());
        payload.put("reason", reason);
        payload.put("traceId", MDC.get("traceId"));
        outbox.insert(OrderIds.eventId("OrderCancelled", order.orderNo()),
                order.orderNo(), "OrderCancelled", json(payload));

        seats.findSeatIdByRowId(order.showtimeSeatId()).ifPresent(physicalSeatId ->
                seatLock.release(order.showtimeId(), physicalSeatId, order.lockToken()));

        try (var scope = MDC.putCloseable("orderId", order.orderNo())) {
            log.info("order_cancelled userId={} orderNo={} reason={} state=CANCELLED",
                    order.userId(), order.orderNo(), reason);
        }
        return true;
    }

    private String json(Map<String, Object> payload) {
        try {
            return mapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("event payload serialize failed", e);
        }
    }
}
