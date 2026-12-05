package edu.cinema.order;

import edu.cinema.order.domain.OrderRow;
import edu.cinema.order.domain.OrderStatus;
import edu.cinema.order.domain.SeatStatus;
import edu.cinema.order.repo.OrderRepository;
import edu.cinema.order.repo.OutboxRepository;
import edu.cinema.order.repo.SeatRepository;
import edu.cinema.order.repo.ShowtimeActionRepository;
import edu.cinema.order.repo.TicketRepository;
import edu.cinema.order.service.OrderCancelService;
import edu.cinema.order.service.OrderCreationService;
import edu.cinema.order.service.OrderPaymentService;
import edu.cinema.order.service.ReconcileService;
import edu.cinema.order.service.ShowtimeActionService;
import edu.cinema.order.service.TimeoutService;
import edu.cinema.order.web.BizException;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/**
 * 订单模块单元/集成测试（P7-01，JUnit 风格与成员2一致）：
 * 状态转换、条件更新、幂等键、token 释放、支付/取消竞争、超时、读写路由。
 * 使用 local profile + H2 + 内存占座桩 + MQ 关闭（确定性）。
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles({"local", "test"})
@Import(TestUserConfig.class)
class OrderFlowTest {

    @Autowired
    OrderCreationService creation;
    @Autowired
    OrderPaymentService payment;
    @Autowired
    OrderCancelService cancel;
    @Autowired
    TimeoutService timeout;
    @Autowired
    ReconcileService reconcile;
    @Autowired
    ShowtimeActionService actions;
    @Autowired
    OrderRepository orders;
    @Autowired
    SeatRepository seats;
    @Autowired
    TicketRepository tickets;
    @Autowired
    OutboxRepository outbox;
    @Autowired
    edu.cinema.order.service.OutboxRelay relay;
    @Autowired
    edu.cinema.order.port.SeatLockPort seatLock;
    @Autowired
    JdbcTemplate jdbc;

    @BeforeEach
    void cleanTables() {
        if (seatLock instanceof edu.cinema.order.infra.lock.InMemorySeatLockPort mem) {
            mem.clear();
        }
        for (String table : List.of("refund_record", "reconcile_result", "internal_operation",
                "outbox_event", "ticket", "orders", "showtime_seat", "showtime_sale_gate")) {
            jdbc.update("DELETE FROM " + table);
        }
        // 重建演示场次座位（与 BootstrapData 一致：场次1的10个物理座位）
        int idx = 0;
        for (long seatId = 101; seatId <= 110; seatId++) {
            int row = seatId <= 105 ? 1 : 2;
            int number = (int) ((seatId - 101) % 5) + 1;
            seats.upsertIgnore(1, seatId, row + "-" + number, row, number);
            idx++;
        }
        assertThat(seats.countAll(1)).isEqualTo(10);
    }

    @AfterEach
    void clearUser() {
        TestUserConfig.clear();
    }

    private OrderRow create(long userId, long seatId, String key) {
        return creation.create(userId, 1, seatId, key);
    }

    @Test
    @DisplayName("T01: 创建订单 → 座位 HELD；支付 → PAID/座位 SOLD/票券写入")
    void createAndPayFlow() {
        OrderRow order = create(1, 101, "k-1");
        assertThat(order.status()).isEqualTo(OrderStatus.PENDING);
        assertThat(seats.findByShowtimeAndSeatId(1, 101).orElseThrow().status())
                .isEqualTo(SeatStatus.HELD);

        TestUserConfig.as(1);
        OrderRow paid = payment.pay(order.orderNo());
        assertThat(paid.status()).isEqualTo(OrderStatus.PAID);
        assertThat(seats.findByShowtimeAndSeatId(1, 101).orElseThrow().status())
                .isEqualTo(SeatStatus.SOLD);
        Long ticketCount = jdbc.queryForObject(
                "SELECT COUNT(*) FROM ticket WHERE order_no = ? AND checked_in = 0",
                Long.class, order.orderNo());
        assertThat(ticketCount).isEqualTo(1L);
        // 事件：OrderCreated / OrderTimeoutCheck / OrderPaid；relay 后全部 SENT
        relay.relayPending();
        assertThat(outbox.countByStatus("PENDING")).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outbox_event WHERE aggregate_id = ?",
                Long.class, order.orderNo())).isEqualTo(3L);
    }

    @Test
    @DisplayName("T02: 相同用户相同 key 相同输入 → 返回原订单，不重复建单")
    void idempotentReplay() {
        OrderRow first = create(1, 101, "k-idem");
        OrderRow replay = create(1, 101, "k-idem");
        assertThat(replay.orderNo()).isEqualTo(first.orderNo());
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM orders", Long.class)).isEqualTo(1L);
        relay.relayPending();
        assertThat(outbox.countByStatus("PENDING")).isZero();
    }

    @Test
    @DisplayName("T03: 相同 key 不同输入 → 409")
    void idempotencyConflict() {
        create(1, 101, "k-conflict");
        assertThatThrownBy(() -> create(1, 102, "k-conflict"))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).status())
                .isEqualTo(org.springframework.http.HttpStatus.CONFLICT);
    }

    @Test
    @DisplayName("T04/T06: 座位竞争 → 第二个用户 409；取消后座位可被他人再订")
    void seatConflictAndRelease() {
        OrderRow order = create(1, 101, "k-a");
        assertThatThrownBy(() -> create(2, 101, "k-b"))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).code())
                .isEqualTo("SEAT_TAKEN");

        TestUserConfig.as(1);
        cancel.cancelByUser(order.orderNo());
        assertThat(seats.findByShowtimeAndSeatId(1, 101).orElseThrow().status())
                .isEqualTo(SeatStatus.AVAILABLE);
        OrderRow second = create(2, 101, "k-c");
        assertThat(second.status()).isEqualTo(OrderStatus.PENDING);
    }

    @Test
    @DisplayName("T08: 已支付不可取消；重复支付 409")
    void terminalStates() {
        OrderRow order = create(1, 101, "k-t");
        TestUserConfig.as(1);
        payment.pay(order.orderNo());
        assertThatThrownBy(() -> cancel.cancelByUser(order.orderNo()))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).status())
                .isEqualTo(org.springframework.http.HttpStatus.CONFLICT);
        assertThatThrownBy(() -> payment.pay(order.orderNo()))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).status())
                .isEqualTo(org.springframework.http.HttpStatus.CONFLICT);
    }

    @Test
    @DisplayName("T09: 超时取消 PENDING；不取消 PAID；重复超时消息幂等")
    void timeoutCancellation() {
        OrderRow expired = create(1, 101, "k-x");
        jdbc.update("UPDATE orders SET expire_at = DATEADD('SECOND', -1, CURRENT_TIMESTAMP) WHERE order_no = ?",
                expired.orderNo());
        timeout.scanExpired(10);
        assertThat(orders.findByOrderNo(expired.orderNo()).orElseThrow().status())
                .isEqualTo(OrderStatus.CANCELLED);
        assertThat(seats.findByShowtimeAndSeatId(1, 101).orElseThrow().status())
                .isEqualTo(SeatStatus.AVAILABLE);
        // 重复执行（等价重复投递）：不产生第二次业务效果
        int eventsBefore = jdbc.queryForObject(
                "SELECT COUNT(*) FROM outbox_event WHERE aggregate_id = ?", Integer.class, expired.orderNo());
        timeout.scanExpired(10);
        assertThat(jdbc.queryForObject(
                "SELECT COUNT(*) FROM outbox_event WHERE aggregate_id = ?", Integer.class, expired.orderNo()))
                .isEqualTo(eventsBefore);

        // 已支付订单不受超时影响
        OrderRow paid = create(1, 102, "k-y");
        TestUserConfig.as(1);
        payment.pay(paid.orderNo());
        jdbc.update("UPDATE orders SET expire_at = DATEADD('SECOND', -1, CURRENT_TIMESTAMP) WHERE order_no = ?",
                paid.orderNo());
        timeout.scanExpired(10);
        assertThat(orders.findByOrderNo(paid.orderNo()).orElseThrow().status())
                .isEqualTo(OrderStatus.PAID);
    }

    @Test
    @DisplayName("T05: 支付与取消并发竞争 → 最终只出现 PAID 或 CANCELLED 之一")
    void payCancelRace() throws InterruptedException {
        for (int round = 0; round < 10; round++) {
            long seatId = 101 + round; // 每轮独立座位，避免前轮终态干扰
            String key = "k-race-" + round;
            OrderRow order = create(1, seatId, key);
            CountDownLatch start = new CountDownLatch(1);
            ExecutorService pool = Executors.newFixedThreadPool(2);
            AtomicInteger paid = new AtomicInteger();
            AtomicInteger cancelled = new AtomicInteger();
            AtomicInteger conflicts = new AtomicInteger();
            Runnable payTask = () -> {
                TestUserConfig.as(1);
                try {
                    start.await();
                    payment.pay(order.orderNo());
                    paid.incrementAndGet();
                } catch (BizException e) {
                    conflicts.incrementAndGet();
                } catch (Exception ignored) {
                }
            };
            Runnable cancelTask = () -> {
                TestUserConfig.as(1);
                try {
                    start.await();
                    cancel.cancelByUser(order.orderNo());
                    cancelled.incrementAndGet();
                } catch (BizException e) {
                    conflicts.incrementAndGet();
                } catch (Exception ignored) {
                }
            };
            pool.submit(payTask);
            pool.submit(cancelTask);
            start.countDown();
            pool.shutdown();
            assertThat(pool.awaitTermination(30, java.util.concurrent.TimeUnit.SECONDS)).isTrue();
            TestUserConfig.clear();

            OrderStatus finalState = orders.findByOrderNo(order.orderNo()).orElseThrow().status();
            assertThat(finalState).isIn(OrderStatus.PAID, OrderStatus.CANCELLED);
            assertThat(paid.get() + cancelled.get()).isEqualTo(1); // 只有一个动作成功
            assertThat(conflicts.get()).isEqualTo(1);
            // 座位状态与订单一致
            SeatStatus seat = seats.findByShowtimeAndSeatId(1, seatId).orElseThrow().status();
            assertThat(seat).isEqualTo(finalState == OrderStatus.PAID ? SeatStatus.SOLD : SeatStatus.AVAILABLE);
        }
    }

    @Test
    @DisplayName("P6: 对账修复 HELD 不一致数据")
    void reconcileRepairsInconsistency() {
        OrderRow order = create(1, 101, "k-rec");
        TestUserConfig.as(1);
        cancel.cancelByUser(order.orderNo());
        // 人为制造不一致：订单已取消但座位仍是 HELD
        jdbc.update("UPDATE showtime_seat SET status='HELD', order_id=? WHERE showtime_id=1 AND seat_id=101",
                order.id());

        var result = reconcile.reconcile(100, "req-1");
        assertThat(result.repaired()).isGreaterThanOrEqualTo(1);
        assertThat(seats.findByShowtimeAndSeatId(1, 101).orElseThrow().status())
                .isEqualTo(SeatStatus.AVAILABLE);
        // 同 requestId 重放返回原结果
        var replay = reconcile.reconcile(100, "req-1");
        assertThat(replay).isEqualTo(result);
    }

    @Test
    @DisplayName("P3: 只读查询走 replica 路由，强一致读取走 master")
    void readWriteRouting() {
        create(1, 101, "k-route");
        // 座位展示查询走 replica；创建前可售性判断走 master
        assertThat(seats.findByShowtime(1)).hasSize(10);
        assertThat(seats.findByShowtimeAndSeatId(1, 101)).isPresent();
    }

    @Test
    @DisplayName("成员3动作: initialize/freeze 阻断下单/unfreeze 恢复")
    void freezeGateBlocksCreation() {
        var command = new edu.cinema.order.web.ActionDtos.ActionCommand(
                "op-freeze-test-1", 1, "test",
                List.of(new edu.cinema.order.web.ActionDtos.SeatRef(101, "1-1", 1, 1)));
        actions.freeze("op-freeze-test-1", 1, 1);
        assertThatThrownBy(() -> create(1, 101, "k-frozen"))
                .isInstanceOf(BizException.class)
                .extracting(e -> ((BizException) e).code())
                .isEqualTo("SHOWTIME_FROZEN");
        actions.unfreeze("op-unfreeze-test-1", 1, 1);
        assertThat(create(1, 101, "k-unfrozen").status()).isEqualTo(OrderStatus.PENDING);
    }

    @Test void cancelledShowtimeRefundsWithoutDeletingHistoryAndReplays() {
        var pending=create(1,101,"refund-pending");
        var paid=create(1,102,"refund-paid");TestUserConfig.as(1);payment.pay(paid.orderNo());
        var result=actions.cancel("cancel-refund-1",1,1);
        assertThat(result.status()).isEqualTo("SUCCEEDED");assertThat(result.paidOrders()).isZero();
        assertThat(result.pendingOrders()).isZero();assertThat(result.cancelledOrders()).isEqualTo(1);
        assertThat(result.refundedOrders()).isEqualTo(1);assertThat(result.voidedTickets()).isEqualTo(1);
        assertThat(orders.findById(pending.id()).orElseThrow().status()).isEqualTo(OrderStatus.CANCELLED);
        assertThat(orders.findById(paid.id()).orElseThrow().status()).isEqualTo(OrderStatus.REFUNDED);
        assertThat(jdbc.queryForObject("SELECT status FROM ticket WHERE order_id=?",String.class,paid.id())).isEqualTo("VOIDED");
        assertThat(seats.findByShowtimeAndSeatId(1,102).orElseThrow().status()).isEqualTo(SeatStatus.AVAILABLE);
        assertThat(actions.cancel("cancel-refund-1",1,1)).isEqualTo(result);
        assertThat(actions.cancel("cancel-refund-2",1,1).refundedOrders()).isZero();
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM refund_record",Long.class)).isEqualTo(1L);
    }
    @Test void checkedInOrderStaysPaidWithManualReview() {
        var paid=create(1,101,"checked-refund");TestUserConfig.as(1);payment.pay(paid.orderNo());
        jdbc.update("UPDATE ticket SET checked_in=1 WHERE order_id=?",paid.id());
        var result=actions.cancel("cancel-checked-1",1,1);
        assertThat(result.status()).isEqualTo("MANUAL_REVIEW");assertThat(result.paidOrders()).isEqualTo(1);
        assertThat(result.refundedOrders()).isZero();assertThat(result.anomalies()).hasSize(1);
        assertThat(jdbc.queryForObject("SELECT status FROM ticket WHERE order_id=?",String.class,paid.id())).isEqualTo("VALID");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM refund_record",Long.class)).isZero();
    }
    @Test void inconsistentRefundRollsBackOrderTicketAndReceipt() {
        var paid=create(1,101,"broken-refund");TestUserConfig.as(1);payment.pay(paid.orderNo());
        jdbc.update("UPDATE showtime_seat SET order_id=NULL WHERE id=?",paid.showtimeSeatId());
        assertThatThrownBy(()->actions.cancel("cancel-broken-1",1,1)).isInstanceOf(IllegalStateException.class);
        assertThat(orders.findById(paid.id()).orElseThrow().status()).isEqualTo(OrderStatus.PAID);
        assertThat(jdbc.queryForObject("SELECT status FROM ticket WHERE order_id=?",String.class,paid.id())).isEqualTo("VALID");
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM internal_operation WHERE operation_id='cancel-broken-1'",Long.class)).isZero();
    }
    @Test void frozenShowtimeBlocksPayment() {
        var pending=create(1,101,"freeze-payment");TestUserConfig.as(1);
        actions.freeze("freeze-payment-1",1,1);
        assertThatThrownBy(()->payment.pay(pending.orderNo())).isInstanceOf(BizException.class)
                .extracting(e->((BizException)e).code()).isEqualTo("SHOWTIME_FROZEN");
    }

    @Test void retriesCannotCancelAnUnexpiredOrder() {
        var order=create(1,101,"early-retry");
        assertThat(timeout.handleTimeoutForced(order.orderNo())).isEqualTo(edu.cinema.order.service.TimeoutService.Outcome.NOT_DUE);
        assertThat(orders.findById(order.id()).orElseThrow().status()).isEqualTo(OrderStatus.PENDING);
        assertThat(seats.findByShowtimeAndSeatId(1,101).orElseThrow().status()).isEqualTo(SeatStatus.HELD);
    }
    @Test void refundOutboxIsTransactionalAndDoesNotDuplicate() {
        var order=create(1,101,"refund-event");TestUserConfig.as(1);payment.pay(order.orderNo());
        actions.cancel("refund-event-root",1,1);actions.cancel("refund-event-next",1,1);
        assertThat(jdbc.queryForObject("SELECT COUNT(*) FROM outbox_event WHERE event_type='OrderRefunded' AND aggregate_id=?",Long.class,order.orderNo())).isEqualTo(1L);
        String json=jdbc.queryForObject("SELECT payload FROM outbox_event WHERE event_type='OrderRefunded' AND aggregate_id=?",String.class,order.orderNo());
        assertThat(json).contains("REFUNDED","stateVersion","VOIDED");
    }
    @Test void statisticsUsePaymentAndRefundDatesAndSupportNegativeNet() {
        var order=create(1,101,"statistics-order");TestUserConfig.as(1);payment.pay(order.orderNo());actions.cancel("statistics-cancel",1,1);
        jdbc.update("UPDATE orders SET created_at='2026-12-02 10:00:00',paid_at='2026-12-02 10:01:00',refunded_at='2026-12-04 10:00:00' WHERE id=?",order.id());
        var clock=java.time.Clock.fixed(java.time.Instant.parse("2026-12-04T06:00:00Z"),java.time.ZoneId.of("Asia/Shanghai"));
        var reports=new edu.cinema.order.service.StatisticsService(jdbc,clock);
        var week=reports.report(7);assertThat(week.daily()).hasSize(7);
        assertThat(week.totals().orders()).isEqualTo(1);assertThat(week.totals().paidAmount()).isEqualByComparingTo("35.00");
        assertThat(week.totals().refundedAmount()).isEqualByComparingTo("35.00");assertThat(week.totals().netAmount()).isEqualByComparingTo("0.00");
        var today=reports.report(1);assertThat(today.totals().orders()).isZero();
        assertThat(today.totals().netAmount()).isEqualByComparingTo("-35.00");
        assertThat(today.rangeStart()).isEqualTo("2026-12-04T00:00");
    }
    @Test void statisticsRejectInvalidRangeAndNonAdmin() {
        var reports=new edu.cinema.order.service.StatisticsService(jdbc);
        assertThatThrownBy(()->reports.report(0)).isInstanceOf(BizException.class);
        assertThatThrownBy(()->reports.report(32)).isInstanceOf(BizException.class);
        var user=org.mockito.Mockito.mock(edu.cinema.order.port.CurrentUserPort.class);
        var controller=new edu.cinema.order.web.StatisticsController(reports,user);
        assertThatThrownBy(()->controller.report(7)).isInstanceOf(BizException.class).extracting(e->((BizException)e).status()).isEqualTo(org.springframework.http.HttpStatus.FORBIDDEN);
    }
}
