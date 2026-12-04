package edu.cinema.order.web;

import edu.cinema.order.service.ReconcileService;
import edu.cinema.order.service.ShowtimeActionService;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;


/**
 * 订单侧内部接口（成员3契约）：仅内部服务身份可访问。
 *
 * <p>动作类接口校验 {@code ORDER_SERVICE_BEARER_TOKEN}，
 * 对账接口校验 {@code ORDER_RECONCILE_BEARER_TOKEN}；不校验用户 JWT，
 * 用户 JWT 不能执行内部任务（附录A.2）。</p>
 */
@RestController
@RequestMapping("/internal/orders")
public class InternalOrderController {

    private final ShowtimeActionService actions;
    private final ReconcileService reconcile;
    private final edu.cinema.order.service.SeatQueryService seats;

    public InternalOrderController(ShowtimeActionService actions, ReconcileService reconcile, edu.cinema.order.service.SeatQueryService seats) {
        this.actions = actions;
        this.reconcile = reconcile; this.seats = seats;
    }

    @GetMapping("/showtimes/{showtimeId}/seats")
    public java.util.List<edu.cinema.order.service.SeatQueryService.SeatView> seats(@PathVariable long showtimeId) {
        return seats.getSeats(showtimeId);
    }

    @PostMapping("/showtimes/{showtimeId}/initialize")
    public ActionDtos.ActionResult initialize(@PathVariable long showtimeId,
                                              @RequestBody ActionDtos.ActionCommand command) {
        return actions.initialize(command.operationId(), showtimeId, command.version(), command);
    }

    @PostMapping("/showtimes/{showtimeId}/freeze")
    public ActionDtos.ActionResult freeze(@PathVariable long showtimeId,
                                          @RequestBody ActionDtos.ActionCommand command) {
        return actions.freeze(command.operationId(), showtimeId, command.version());
    }

    @PostMapping("/showtimes/{showtimeId}/cancel")
    public ActionDtos.ActionResult cancel(@PathVariable long showtimeId,
                                          @RequestBody ActionDtos.ActionCommand command) {
        return actions.cancel(command.operationId(), showtimeId, command.version());
    }

    @PostMapping("/showtimes/{showtimeId}/unfreeze")
    public ActionDtos.ActionResult unfreeze(@PathVariable long showtimeId,
                                            @RequestBody ActionDtos.ActionCommand command) {
        return actions.unfreeze(command.operationId(), showtimeId, command.version());
    }

    @GetMapping("/operations/{stageOperationId}")
    public ActionDtos.ActionResult operation(@PathVariable String stageOperationId) {
        return actions.getOperation(stageOperationId);
    }

    public record ReconcileRequest(int batchSize, String requestId) {
    }

    @PostMapping("/reconcile")
    public ReconcileService.ReconcileResponse reconcile(@RequestBody ReconcileRequest request) {
        int batch = request.batchSize() > 0 && request.batchSize() <= 1000 ? request.batchSize() : 100;
        if (request.requestId() == null || request.requestId().isBlank()) {
            throw BizException.badRequest("REQUEST_ID_REQUIRED", "requestId required");
        }
        return reconcile.reconcile(batch, request.requestId());
    }
}
