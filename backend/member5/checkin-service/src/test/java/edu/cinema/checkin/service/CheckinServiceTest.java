package edu.cinema.checkin.service;

import edu.cinema.checkin.dto.CheckinRequest;
import edu.cinema.checkin.dto.CheckinResult;
import edu.cinema.checkin.metrics.CheckinMetrics;
import edu.cinema.checkin.model.CheckinRecord;
import edu.cinema.checkin.model.OutboxEvent;
import edu.cinema.checkin.repository.CheckinRecordRepository;
import edu.cinema.checkin.repository.OutboxEventRepository;
import edu.cinema.checkin.repository.TicketRepository;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import java.util.Optional;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.lenient;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** 一次性核销的分支测试：成功、重复、未支付、场次不匹配。 */
@ExtendWith(MockitoExtension.class)
class CheckinServiceTest {

    @Mock private TicketRepository ticketRepository;
    @Mock private CheckinRecordRepository checkinRecordRepository;
    @Mock private OutboxEventRepository outboxEventRepository;
    @Mock private CheckinMetrics metrics;

    private CheckinService service;

    @BeforeEach
    void setUp() {
        service = new CheckinService(ticketRepository, checkinRecordRepository,
                outboxEventRepository, new ObjectMapper(), metrics, mock(CheckinEligibilityGuard.class));
    }

    @Test
    void checkinSuccessWritesRecordAndOutbox() {
        TicketRepository.TicketView view = paidView(1L, 9L);
        when(ticketRepository.findViewByTicketCode("T1")).thenReturn(Optional.of(view));
        when(ticketRepository.checkIn(eq(1L), any(), eq(7L))).thenReturn(1);
        when(checkinRecordRepository.save(any())).thenAnswer(i -> i.getArgument(0));
        when(outboxEventRepository.save(any())).thenAnswer(i -> i.getArgument(0));

        CheckinResult result = service.checkIn(new CheckinRequest("T1", 9L, "idem-1"), 7L, "checker01");

        assertEquals("SUCCESS", result.status());
        verify(checkinRecordRepository).save(org.mockito.ArgumentMatchers.argThat(
                (CheckinRecord r) -> r.ticketId.equals(1L) && "checker01".equals(r.operatorName)));
        verify(outboxEventRepository).save(org.mockito.ArgumentMatchers.argThat(
                (OutboxEvent e) -> "TICKET_CHECKED_IN".equals(e.eventType)));
        verify(metrics).record(eq("SUCCESS"), anyLong());
    }

    @Test
    void repeatedCheckinReturnsAlreadyCheckedIn() {
        TicketRepository.TicketView view = paidView(1L, 9L);
        when(ticketRepository.findViewByTicketCode("T1")).thenReturn(Optional.of(view));
        when(ticketRepository.checkIn(eq(1L), any(), eq(7L))).thenReturn(0);

        CheckinResult result = service.checkIn(new CheckinRequest("T1", 9L, "idem-1"), 7L, "checker01");

        assertEquals("ALREADY_CHECKED_IN", result.status());
        verifyNoInteractions(checkinRecordRepository, outboxEventRepository);
    }

    @Test
    void unpaidOrderIsRejected() {
        TicketRepository.TicketView view = paidView(1L, 9L);
        when(view.getOrderStatus()).thenReturn("PENDING");
        when(ticketRepository.findViewByTicketCode("T1")).thenReturn(Optional.of(view));

        CheckinResult result = service.checkIn(new CheckinRequest("T1", null, null), 7L, "checker01");

        assertEquals("ORDER_NOT_PAID", result.status());
        verifyNoInteractions(checkinRecordRepository, outboxEventRepository);
    }

    @Test
    void wrongShowtimeIsRejected() {
        TicketRepository.TicketView view = paidView(1L, 9L);
        when(ticketRepository.findViewByTicketCode("T1")).thenReturn(Optional.of(view));

        CheckinResult result = service.checkIn(new CheckinRequest("T1", 8L, null), 7L, "checker01");

        assertEquals("WRONG_SHOWTIME", result.status());
        verifyNoInteractions(checkinRecordRepository, outboxEventRepository);
    }

    private TicketRepository.TicketView paidView(Long ticketId, Long showtimeId) {
        TicketRepository.TicketView view = mock(TicketRepository.TicketView.class);
        // 这是一组通用桩：不同分支测试提前返回时只用到其中一部分字段，
        // 因此用 lenient 避免 Mockito 严格模式把"未用到的桩"误报为失败。
        lenient().when(view.getId()).thenReturn(ticketId);
        lenient().when(view.getTicketCode()).thenReturn("T1");
        lenient().when(view.getOrderNo()).thenReturn("O1");
        lenient().when(view.getShowtimeId()).thenReturn(showtimeId);
        lenient().when(view.getOrderStatus()).thenReturn("PAID");
        return view;
    }

    @Test void refundedOrderReportsVoidedTicketWithoutWriting() {
        var view=paidView(1L,9L);when(view.getOrderStatus()).thenReturn("REFUNDED");
        when(ticketRepository.findViewByTicketCode("T1")).thenReturn(Optional.of(view));
        assertEquals("TICKET_VOIDED",service.checkIn(new CheckinRequest("T1",9L,null),7L,"checker01").status());
        verifyNoInteractions(checkinRecordRepository,outboxEventRepository);
    }
}
