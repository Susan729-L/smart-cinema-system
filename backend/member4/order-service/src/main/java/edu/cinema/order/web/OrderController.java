package edu.cinema.order.web;

import edu.cinema.order.domain.OrderRow;
import edu.cinema.order.domain.OrderStatus;
import edu.cinema.order.port.CurrentUserPort;
import edu.cinema.order.repo.TicketRepository;
import edu.cinema.order.service.OrderCancelService;
import edu.cinema.order.service.OrderCreationService;
import edu.cinema.order.service.OrderPaymentService;
import edu.cinema.order.service.OrderQueryService;
import jakarta.validation.Valid;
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
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.ResponseStatus;
import org.springframework.web.bind.annotation.RestController;

import java.util.List;

/**
 * 订单 API（成员2 allowlist 对齐）：
 * POST /api/orders（USER，Idempotency-Key）、GET /api/orders/{orderNo}（USER/ADMIN）、
 * GET /api/orders（订单列表，USER/ADMIN——**需成员2扩展 allowlist**）、
 * POST /api/orders/{orderNo}/simulate-payment、/cancel（USER，仅本人）。
 * 支付成功后响应/详情含 ticketCode（前端票券展示用）。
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
    private final TicketRepository tickets;
    private final Environment env;

    public OrderController(CurrentUserPort currentUser, OrderCreationService creation,
                           OrderPaymentService payment, OrderCancelService cancel,
                           OrderQueryService query, TicketRepository tickets, Environment env) {
        this.currentUser = currentUser;
        this.creation = creation;
        this.payment = payment;
        this.cancel = cancel;
        this.query = query;
        this.tickets = tickets;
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
        long userId = currentUser.id();
        return toResponse(creation.create(userId, body.showtimeId(), body.seatId(), idempotencyKey));
    }

    /** 当前登录用户订单列表：USER 强制本人；ADMIN 全量。历史列表允许短暂延迟（副本读）。 */
    @GetMapping
    public List<OrderDtos.OrderResponse> list(
            @RequestParam(defaultValue = "50") int limit,
            @RequestParam(defaultValue = "0") int offset) {
        return query.listOrders(limit, offset).stream().map(this::toResponse).toList();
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

    /** 支付成功后附 ticketCode；未支付为 null。 */
    OrderDtos.OrderResponse toResponse(OrderRow order) {
        String ticketCode = order.status() == OrderStatus.PAID
                ? tickets.findTicketCodeByOrderNo(order.orderNo()).orElse(null) : null;
        return new OrderDtos.OrderResponse(
                order.orderNo(), order.userId(), order.showtimeId(),
                order.seatId(), order.seatCode(), order.status().name(),
                order.amount(), order.createdAt(), order.expireAt(), ticketCode);
    }
}
