package edu.cinema.order.web;

import edu.cinema.order.domain.OrderRow;
import edu.cinema.order.port.CurrentUserPort;
import edu.cinema.order.service.OrderCancelService;
import edu.cinema.order.service.OrderCreationService;
import edu.cinema.order.service.OrderPaymentService;
import edu.cinema.order.service.OrderQueryService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Positive;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.env.Environment;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestHeader;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * 订单 API（成员2 allowlist 对齐）：
 * POST /api/orders（USER，Idempotency-Key）、GET /api/orders/{orderNo}（USER/ADMIN）、
 * POST /api/orders/{orderNo}/simulate-payment、/cancel（USER，仅本人）。
 */
@RestController
@RequestMapping("/api/orders")
public class OrderController {

    private static final Logger log = LoggerFactory.getLogger(OrderController.class);

    private final CurrentUserPort currentUser;
    private final OrderCreationService creation;
    private final OrderPaymentService payment;
    private final OrderCancelService cancel;
    private final OrderQueryService query;
    private final Environment env;

    public OrderController(CurrentUserPort currentUser, OrderCreationService creation,
                           OrderPaymentService payment, OrderCancelService cancel,
                           OrderQueryService query, Environment env) {
        this.currentUser = currentUser;
        this.creation = creation;
        this.payment = payment;
        this.cancel = cancel;
        this.query = query;
        this.env = env;
    }

    /** 本地联调探针（非生产接口）：返回当前调试身份与 profile。 */
    @GetMapping("/ping")
    public OrderDtos.PingResponse ping() {
        return new OrderDtos.PingResponse("ok", currentUser.id(),
                String.join(",", env.getActiveProfiles().length == 0
                        ? new String[]{"default"} : env.getActiveProfiles()), "master");
    }

    /** 创建订单：身份从凭证取，金额从主库场次快照取，不信任前端。 */
    @PostMapping
    @ResponseStatus(HttpStatus.CREATED)
    public OrderDtos.OrderResponse create(
            @RequestHeader(value = "Idempotency-Key") String idempotencyKey,
            @Valid @RequestBody OrderDtos.CreateOrderRequest body) {
        if (idempotencyKey == null || idempotencyKey.isBlank()) {
            throw BizException.badRequest("IDEMPOTENCY_KEY_REQUIRED", "Idempotency-Key header required");
        }
        long userId = currentUser.id();
        return toResponse(creation.create(userId, body.showtimeId(), body.seatId(), idempotencyKey));
    }

    @GetMapping("/{orderNo}")
    public OrderDtos.OrderResponse get(@PathVariable String orderNo) {
        return toResponse(query.getByOrderNo(orderNo, true));
    }

    @PostMapping("/{orderNo}/simulate-payment")
    public OrderDtos.OrderResponse pay(@PathVariable String orderNo) {
        return toResponse(payment.pay(orderNo));
    }

    @PostMapping("/{orderNo}/cancel")
    public OrderDtos.OrderResponse cancel(@PathVariable String orderNo) {
        return toResponse(cancel.cancelByUser(orderNo));
    }

    static OrderDtos.OrderResponse toResponse(OrderRow order) {
        return new OrderDtos.OrderResponse(
                order.orderNo(), order.userId(), order.showtimeId(),
                order.seatId(), order.seatCode(), order.status().name(),
                order.amount(), order.createdAt(), order.expireAt());
    }
}
