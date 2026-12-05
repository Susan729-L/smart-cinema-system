package edu.cinema.order.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.cinema.order.config.AppProperties;
import edu.cinema.order.domain.OrderRow;
import edu.cinema.order.domain.OrderStatus;
import edu.cinema.order.repo.OrderRepository;
import edu.cinema.order.repo.SeatRepository;
import edu.cinema.order.repo.ShowtimeActionRepository;
import edu.cinema.order.repo.TicketRepository;
import edu.cinema.order.web.ActionDtos;
import edu.cinema.order.web.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Pattern;

/**
 * 成员3 订单侧内部动作（附录A.2）：initialize / freeze / cancel / unfreeze / 阶段回执。
 *
 * <p>operationId 幂等：同一 ID 同目标同版本返回原回执，不同请求 409；
 * 未执行的阶段回执 404（允许同 ID 幂等发起）。</p>
 */
@Service
public class ShowtimeActionService {

    private static final Logger log = LoggerFactory.getLogger(ShowtimeActionService.class);

    /** 根 ID：8–64 位字母/数字/_/-；阶段 ID：根ID-场次ID-action，最长 128。 */
    private static final Pattern OPERATION_ID = Pattern.compile("^[A-Za-z0-9_-]{8,128}$");

    private final ShowtimeActionRepository actions;
    private final SeatRepository seats;
    private final OrderRepository orders;
    private final TicketRepository tickets;
    private final OrderCancelService cancelService;
    private final AppProperties props;
    private final ObjectMapper mapper;
    private final edu.cinema.order.repo.OutboxRepository outbox;

    public ShowtimeActionService(ShowtimeActionRepository actions, SeatRepository seats,
                                 OrderRepository orders, TicketRepository tickets,
                                 OrderCancelService cancelService, AppProperties props,
                                 ObjectMapper mapper, edu.cinema.order.repo.OutboxRepository outbox) {
        this.actions = actions;
        this.seats = seats;
        this.orders = orders;
        this.tickets = tickets;
        this.cancelService = cancelService;
        this.props = props;
        this.mapper = mapper; this.outbox = outbox;
    }

    private String mode() {
        return props.isAllowMock() ? "MOCK" : "FORMAL";
    }

    @Transactional
    public ActionDtos.ActionResult initialize(String operationId, long showtimeId, int version,
                                              ActionDtos.ActionCommand command) {
        validate(operationId);
        return executeIdempotent(operationId, "initialize", showtimeId, version, () -> {
            int initialized = 0;
            for (ActionDtos.SeatRef seat : command.seats()) {
                initialized += seats.upsertIgnore(showtimeId, seat.seatId(), seat.seatCode(),
                        seat.row(), seat.number());
            }
            long seatCount = seats.countAll(showtimeId);
            log.info("showtime_initialize operationId={} showtimeId={} seatsRequested={} newly={} total={}",
                    operationId, showtimeId, command.seats().size(), initialized, seatCount);
            if (command.seats().isEmpty() || seatCount < command.seats().size()) {
                throw BizException.badRequest("INVALID_SEATS",
                        "initialize requires the full enabled-seat snapshot");
            }
            return ActionDtos.ActionResult.succeeded(operationId, version, mode(),
                    seatCount, 0, 0, 0, 0, 0, List.of(), BigDecimal.ZERO);
        });
    }

    @Transactional
    public ActionDtos.ActionResult freeze(String operationId, long showtimeId, int version) {
        validate(operationId);
        return executeIdempotent(operationId, "freeze", showtimeId, version, () -> {
            actions.setFrozen(showtimeId, true);
            long pending = orders.countByShowtimeAndStatus(showtimeId, OrderStatus.PENDING);
            long paid = orders.countByShowtimeAndStatus(showtimeId, OrderStatus.PAID);
            log.info("showtime_freeze operationId={} showtimeId={} pending={} paid={}",
                    operationId, showtimeId, pending, paid);
            return ActionDtos.ActionResult.succeeded(operationId, version, mode(),
                    seats.countAll(showtimeId), pending, paid, 0, 0, 0, List.of(), BigDecimal.ZERO);
        });
    }

    /**
     * 场次取消：取消全部待支付并释放座位；已支付未核销全额模拟退款并作废券；
     * 已核销进入 MANUAL_REVIEW + anomalies，保持冻结，不得伪造成功。
     */
    @Transactional
    public ActionDtos.ActionResult cancel(String operationId, long showtimeId, int version) {
        validate(operationId);
        return executeIdempotent(operationId, "cancel", showtimeId, version, () -> {
            actions.setFrozen(showtimeId, true);
            List<String> anomalies = new ArrayList<>();
            long cancelled = 0;
            long refunded = 0;
            long voided = 0;
            BigDecimal refundedAmount = BigDecimal.ZERO;

            for (OrderRow order : orders.findByShowtimeAndStatus(showtimeId, OrderStatus.PENDING)) {
                if (cancelService.cancelCore(order, "showtime-cancel")) {
                    cancelled++;
                }
            }
            for (OrderRow order : orders.findByShowtimeAndStatus(showtimeId, OrderStatus.PAID)) {
                if (tickets.countCheckedInByOrder(order.id()) > 0) {
                    anomalies.add("order " + order.orderNo() + " has checked-in ticket, manual review required");
                    continue;
                }
                if (orders.transition(order.id(), OrderStatus.PAID, OrderStatus.REFUNDED, "refunded_at") != 1) {
                    throw new IllegalStateException("refund state transition failed");
                }
                int voidedTickets = tickets.voidByOrder(order.orderNo());
                if (voidedTickets != 1 || seats.releaseRefunded(order.showtimeSeatId(), order.id()) != 1) {
                    throw new IllegalStateException("refund ticket/seat inconsistent; transaction rolled back");
                }
                tickets.insertRefundRecord(order.orderNo(), order.amount(), "showtime-cancel simulated refund");
                try {
                    var event = new java.util.LinkedHashMap<String,Object>();
                    event.put("orderNo",order.orderNo());event.put("userId",order.userId());
                    event.put("showtimeId",order.showtimeId());event.put("seatId",order.seatId());
                    event.put("seatCode",order.seatCode());event.put("amount",order.amount());
                    event.put("status","REFUNDED");event.put("stateVersion",3);event.put("ticketStatus","VOIDED");
                    event.put("operationId",operationId);event.put("simulated",true);
                    event.put("traceId",org.slf4j.MDC.get("traceId"));
                    outbox.insert(OrderIds.eventId("OrderRefunded",order.orderNo()),order.orderNo(),"OrderRefunded",mapper.writeValueAsString(event));
                } catch(com.fasterxml.jackson.core.JsonProcessingException e) { throw new IllegalStateException("refund event serialization failed",e); }
                refunded++;
                voided += voidedTickets;
                refundedAmount = refundedAmount.add(order.amount());
                log.info("showtime_cancel simulated_refund orderNo={} amount={} voidedTickets={}",
                        order.orderNo(), order.amount(), voidedTickets);
            }
            log.info("showtime_cancel operationId={} showtimeId={} cancelled={} refunded={} voided={} anomalies={}",
                    operationId, showtimeId, cancelled, refunded, voided, anomalies.size());
            return ActionDtos.ActionResult.succeeded(operationId, version, mode(),
                    seats.countAll(showtimeId), orders.countByShowtimeAndStatus(showtimeId, OrderStatus.PENDING), orders.countByShowtimeAndStatus(showtimeId, OrderStatus.PAID),
                    cancelled, refunded, voided, anomalies, refundedAmount);
        });
    }

    @Transactional
    public ActionDtos.ActionResult unfreeze(String operationId, long showtimeId, int version) {
        validate(operationId);
        return executeIdempotent(operationId, "unfreeze", showtimeId, version, () -> {
            if (seats.countAll(showtimeId) == 0) {
                throw BizException.conflict("SEATS_NOT_INITIALIZED",
                        "unfreeze requires seat initialization");
            }
            actions.setFrozen(showtimeId, false);
            log.info("showtime_unfreeze operationId={} showtimeId={}", operationId, showtimeId);
            return ActionDtos.ActionResult.succeeded(operationId, version, mode(),
                    seats.countAll(showtimeId), 0, 0, 0, 0, 0, List.of(), BigDecimal.ZERO);
        });
    }

    /** 阶段回执查询：已知操作返回原结果；未知 404（可用同 ID 幂等发起）。 */
    public ActionDtos.ActionResult getOperation(String stageOperationId) {
        var row = actions.findByOperationId(stageOperationId)
                .orElseThrow(() -> BizException.notFound("OPERATION_NOT_FOUND",
                        "stage operation not found: " + stageOperationId));
        if (row.resultJson() == null || row.resultJson().isBlank()) {
            throw BizException.notFound("OPERATION_NOT_FOUND",
                    "stage operation not executed: " + stageOperationId);
        }
        try {
            return mapper.readValue(row.resultJson(), ActionDtos.ActionResult.class);
        } catch (Exception e) {
            throw new IllegalStateException("stored result unreadable for " + stageOperationId, e);
        }
    }

    private void validate(String operationId) {
        if (operationId == null || !OPERATION_ID.matcher(operationId).matches()) {
            throw BizException.badRequest("INVALID_OPERATION_ID",
                    "operationId must be 8-128 chars of letters/digits/_/-");
        }
    }

    /** 幂等回执：同 ID 同 action/场次/版本重放原结果；不同请求 409。 */
    private ActionDtos.ActionResult executeIdempotent(String operationId, String action,
                                                      long showtimeId, int version,
                                                      java.util.function.Supplier<ActionDtos.ActionResult> work) {
        var existing = actions.findByOperationId(operationId);
        if (existing.isPresent()) {
            var row = existing.get();
            if (row.action().equals(action) && row.showtimeId() == showtimeId && row.version() == version
                    && row.resultJson() != null && !row.resultJson().isBlank()) {
                log.info("showtime_action replay operationId={}", operationId);
                try {
                    return mapper.readValue(row.resultJson(), ActionDtos.ActionResult.class);
                } catch (Exception e) {
                    throw new IllegalStateException("stored result unreadable for " + operationId, e);
                }
            }
            throw BizException.conflict("OPERATION_ID_REUSED",
                    "same operationId with different request/target/version");
        }
        try {
            actions.insertOperation(operationId, action, showtimeId, version);
        } catch (DuplicateKeyException dup) {
            var row = actions.findByOperationId(operationId).orElseThrow();
            if (row.action().equals(action) && row.showtimeId() == showtimeId && row.version() == version
                    && row.resultJson() != null && !row.resultJson().isBlank()) {
                try {
                    return mapper.readValue(row.resultJson(), ActionDtos.ActionResult.class);
                } catch (Exception e) {
                    throw new IllegalStateException("stored result unreadable for " + operationId, e);
                }
            }
            throw BizException.conflict("OPERATION_ID_REUSED",
                    "same operationId with different request/target/version");
        }
        ActionDtos.ActionResult result = work.get();
        String resultJson;
        try {
            resultJson = mapper.writeValueAsString(result);
        } catch (Exception e) {
            throw new IllegalStateException("result serialize failed", e);
        }
        if ("MANUAL_REVIEW".equals(result.status())) {
            actions.markManualReview(operationId, resultJson);
        } else {
            actions.markSucceeded(operationId, resultJson);
        }
        return result;
    }
}
