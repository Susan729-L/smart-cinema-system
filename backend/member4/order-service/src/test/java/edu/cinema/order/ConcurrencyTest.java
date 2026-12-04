package edu.cinema.order;

import edu.cinema.order.domain.OrderStatus;
import edu.cinema.order.infra.lock.InMemorySeatLockPort;
import edu.cinema.order.port.SeatLockPort;
import edu.cinema.order.repo.OrderRepository;
import edu.cinema.order.repo.SeatRepository;
import edu.cinema.order.service.OrderCreationService;
import edu.cinema.order.web.BizException;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.context.ActiveProfiles;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * T01 并发测试（P7-02）：200 个并发请求竞争同场次 10 个座位（每座 20 个请求）。
 *
 * <p>验收标准：有效占用 ≤ 10；无重复有效订单（同一物理座位最多 1 个有效订单）；
 * 记录成功/失败/耗时/错误类型。本用例为服务层并发（local 桩 + H2）；
 * HTTP 层压测用 {@code SeatRushMain} 对运行实例执行并保留原始数据。</p>
 */
@SpringBootTest(webEnvironment = SpringBootTest.WebEnvironment.NONE)
@ActiveProfiles({"local", "test"})
@Import(TestUserConfig.class)
class ConcurrencyTest {

    static final int SEATS = 10;
    static final int USERS_PER_SEAT = 20; // 200 = 10 × 20

    @Autowired
    OrderCreationService creation;
    @Autowired
    OrderRepository orders;
    @Autowired
    SeatRepository seats;
    @Autowired
    JdbcTemplate jdbc;
    @Autowired
    SeatLockPort seatLock;

    @BeforeEach
    void reset() {
        if (seatLock instanceof InMemorySeatLockPort mem) {
            mem.clear();
        }
        for (String table : List.of("refund_record", "reconcile_result", "internal_operation",
                "outbox_event", "ticket", "orders", "showtime_seat", "showtime_sale_gate")) {
            jdbc.update("DELETE FROM " + table);
        }
        for (long seatId = 101; seatId <= 110; seatId++) {
            int row = seatId <= 105 ? 1 : 2;
            int number = (int) ((seatId - 101) % 5) + 1;
            seats.upsertIgnore(1, seatId, row + "-" + number, row, number);
        }
    }

    @Test
    @DisplayName("T01: 200 并发请求抢 10 座 —— 成功≤10、每座最多1个有效订单、无重复订单")
    void twoHundredRushTenSeats() throws InterruptedException {
        int total = SEATS * USERS_PER_SEAT;
        ExecutorService pool = Executors.newFixedThreadPool(64);
        CountDownLatch start = new CountDownLatch(1);
        AtomicInteger success = new AtomicInteger();
        AtomicInteger seatTaken = new AtomicInteger();
        AtomicInteger otherErrors = new AtomicInteger();
        AtomicLong maxLatencyMs = new AtomicLong();
        AtomicLong totalLatencyMs = new AtomicLong();

        List<Thread> threads = new ArrayList<>();
        for (int i = 0; i < total; i++) {
            final long seatId = 101 + (i % SEATS);
            final long userId = 1000 + i;
            final String key = "rush-" + i;
            threads.add(new Thread(() -> {
                long begin = System.nanoTime();
                try {
                    start.await();
                    creation.create(userId, 1, seatId, key);
                    success.incrementAndGet();
                } catch (BizException e) {
                    if ("SEAT_TAKEN".equals(e.code())) {
                        seatTaken.incrementAndGet();
                    } else {
                        otherErrors.incrementAndGet();
                    }
                } catch (Exception e) {
                    otherErrors.incrementAndGet();
                } finally {
                    long latency = (System.nanoTime() - begin) / 1_000_000;
                    totalLatencyMs.addAndGet(latency);
                    maxLatencyMs.accumulateAndGet(latency, Math::max);
                }
            }));
        }
        threads.forEach(Thread::start);
        start.countDown();
        for (Thread t : threads) {
            t.join(60_000);
        }
        pool.shutdownNow();

        // 结果核对
        long validOrders = jdbc.queryForObject(
                "SELECT COUNT(*) FROM orders WHERE status <> 'CANCELLED'", Long.class);
        long heldOrSold = jdbc.queryForObject(
                "SELECT COUNT(*) FROM showtime_seat WHERE status IN ('HELD','SOLD')", Long.class);
        long dupSeats = jdbc.queryForObject(
                "SELECT COUNT(*) FROM (SELECT seat_id FROM orders WHERE status <> 'CANCELLED'"
                        + " GROUP BY seat_id HAVING COUNT(*) > 1) d", Long.class);

        System.out.printf("T01 summary: total=%d success=%d seatTaken=%d otherErrors=%d"
                        + " avgLatencyMs=%d maxLatencyMs=%d%n",
                total, success.get(), seatTaken.get(), otherErrors.get(),
                success.get() == 0 ? 0 : totalLatencyMs.get() / total, maxLatencyMs.get());
        System.out.printf("T01 db check: validOrders=%d heldOrSold=%d dupSeats=%d%n",
                validOrders, heldOrSold, dupSeats);

        assertThat(success.get()).isLessThanOrEqualTo(SEATS);
        assertThat(validOrders).isEqualTo(success.get());
        assertThat(validOrders).isLessThanOrEqualTo(SEATS);
        assertThat(heldOrSold).isLessThanOrEqualTo(SEATS);
        assertThat(dupSeats).isZero(); // 无重复有效订单
        assertThat(otherErrors.get()).isZero();
        assertThat(success.get() + seatTaken.get()).isEqualTo(total);
    }
}
