package edu.cinema.order.service;

import edu.cinema.order.domain.OrderRow;
import edu.cinema.order.domain.OrderStatus;
import edu.cinema.order.repo.OrderRepository;
import edu.cinema.order.repo.SeatRepository;
import edu.cinema.order.repo.ShowtimeActionRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 对账与补偿（P6）：成员3 协调器调用 {@code POST /internal/orders/reconcile}，
 * 幂等修复“长时间 HELD 但订单状态不一致”的数据，不替代正常超时消息流程。
 *
 * <p>requestId 去重：重复请求返回原结果（scanned/repaired/skipped 是原计数，
 * 不表示重复执行产生了第二次业务效果）。</p>
 */
@Service
public class ReconcileService {

    private static final Logger log = LoggerFactory.getLogger(ReconcileService.class);

    private final OrderRepository orders;
    private final SeatRepository seats;
    private final ShowtimeActionRepository actions;
    private final OrderCancelService cancelService;

    public ReconcileService(OrderRepository orders, SeatRepository seats,
                            ShowtimeActionRepository actions, OrderCancelService cancelService) {
        this.orders = orders;
        this.seats = seats;
        this.actions = actions;
        this.cancelService = cancelService;
    }

    public record ReconcileResponse(int scanned, int repaired, int skipped) {
    }

    @Transactional
    public ReconcileResponse reconcile(int batchSize, String requestId) {
        var prior = actions.findReconcileResult(requestId);
        if (prior.isPresent()) {
            log.info("reconcile replay requestId={} scanned={} repaired={} skipped={}",
                    requestId, prior.get().scanned(), prior.get().repaired(), prior.get().skipped());
            return new ReconcileResponse(prior.get().scanned(), prior.get().repaired(), prior.get().skipped());
        }
        int scanned = 0;
        int repaired = 0;

        // 巡检1：已过期仍未支付的订单 → 幂等取消（与超时消息同一核心）
        for (OrderRow order : orders.findExpiredPending(LocalDateTime.now(), batchSize)) {
            scanned++;
            if (cancelService.cancelCore(order, "reconcile")) {
                repaired++;
            }
        }
        // 巡检2：HELD 但订单已非 PENDING / 订单不存在
        for (var seat : seats.findHeldInconsistencies(batchSize)) {
            scanned++;
            if (seat.orderId() == null) {
                if (seats.forceRelease(seat.id()) > 0) {
                    repaired++;
                    log.info("reconcile released orphan HELD seat showtimeId={} seatId={}",
                            seat.showtimeId(), seat.seatId());
                }
                continue;
            }
            var order = orders.findById(seat.orderId());
            if (order.isEmpty() || order.get().status() == OrderStatus.CANCELLED) {
                if (seats.forceRelease(seat.id()) > 0) {
                    repaired++;
                    log.info("reconcile released HELD seat for cancelled/absent order showtimeId={} seatId={}",
                            seat.showtimeId(), seat.seatId());
                }
            } else if (order.get().status() == OrderStatus.PAID) {
                // 已支付但座位仍是 HELD：修正为 SOLD
                if (seats.forceSold(seat.id(), order.get().id()) > 0) {
                    repaired++;
                    log.info("reconcile fixed HELD->SOLD for paid order orderNo={}", order.get().orderNo());
                }
            }
        }

        int skipped = scanned - repaired;
        actions.saveReconcileResult(requestId, scanned, repaired, skipped);
        log.info("reconcile done requestId={} scanned={} repaired={} skipped={}",
                requestId, scanned, repaired, skipped);
        return new ReconcileResponse(scanned, repaired, skipped);
    }
}
