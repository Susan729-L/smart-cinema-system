package edu.cinema.checkin.service;

import edu.cinema.checkin.dto.CheckinRequest;
import edu.cinema.checkin.dto.CheckinResult;
import edu.cinema.checkin.metrics.CheckinMetrics;
import edu.cinema.checkin.model.CheckinRecord;
import edu.cinema.checkin.repository.CheckinRecordRepository;
import edu.cinema.checkin.repository.OutboxEventRepository;
import edu.cinema.checkin.repository.TicketRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/**
 * 并发核销测试：20 个线程同时提交同一票券。
 * 用 AtomicInteger 模拟数据库条件更新 WHERE checked_in = 0 的原子性。
 * 验收要求：只有 1 次 SUCCESS，其余全部 ALREADY_CHECKED_IN，检票流水只写 1 条。
 */
@ExtendWith(MockitoExtension.class)
class CheckinConcurrencyTest {

    @Mock private TicketRepository ticketRepository;
    @Mock private CheckinRecordRepository checkinRecordRepository;
    @Mock private OutboxEventRepository outboxEventRepository;
    @Mock private CheckinMetrics metrics;

    @Test
    void onlyOneThreadCanCheckInSameTicket() throws Exception {
        TicketRepository.TicketView view = mock(TicketRepository.TicketView.class);
        when(view.getId()).thenReturn(1L);
        when(view.getTicketCode()).thenReturn("TKT-CONCURRENT-0001");
        when(view.getOrderNo()).thenReturn("ORD-CONCURRENT-0001");
        when(view.getShowtimeId()).thenReturn(9L);
        when(view.getOrderStatus()).thenReturn("PAID");
        when(ticketRepository.findViewByTicketCode("TKT-CONCURRENT-0001")).thenReturn(Optional.of(view));

        AtomicInteger atomicGate = new AtomicInteger(0);
        when(ticketRepository.checkIn(eq(1L), any(), eq(7L)))
                .thenAnswer(inv -> atomicGate.compareAndSet(0, 1) ? 1 : 0);

        CheckinService service = new CheckinService(ticketRepository, checkinRecordRepository,
                outboxEventRepository, new ObjectMapper(), metrics, mock(CheckinEligibilityGuard.class));

        int threads = 20;
        ExecutorService pool = Executors.newFixedThreadPool(threads);
        CountDownLatch start = new CountDownLatch(1);
        CheckinRequest request = new CheckinRequest("TKT-CONCURRENT-0001", 9L, "idem-concurrent");
        List<Future<CheckinResult>> futures = new ArrayList<>();
        for (int i = 0; i < threads; i++) {
            futures.add(pool.submit(() -> {
                start.await();
                return service.checkIn(request, 7L, "checker01");
            }));
        }
        start.countDown();

        int success = 0;
        int duplicate = 0;
        for (Future<CheckinResult> future : futures) {
            CheckinResult result = future.get();
            if ("SUCCESS".equals(result.status())) {
                success++;
            } else if ("ALREADY_CHECKED_IN".equals(result.status())) {
                duplicate++;
            }
        }
        pool.shutdown();

        assertEquals(1, success, "并发提交同一票券只能成功一次");
        assertEquals(threads - 1, duplicate, "其余请求必须返回已核销");
        verify(ticketRepository, times(threads)).checkIn(eq(1L), any(), eq(7L));
        verify(checkinRecordRepository, times(1)).save(any(CheckinRecord.class));
        verify(metrics, times(threads)).record(any(), anyLong());
    }
}
