package edu.cinema.order;
import edu.cinema.order.port.ScheduleGateway;
import edu.cinema.order.repo.SeatRepository;
import edu.cinema.order.domain.*;
import edu.cinema.order.service.SeatQueryService;
import edu.cinema.order.infra.schedule.StubScheduleGateway;
import edu.cinema.order.web.BizException;
import org.junit.jupiter.api.Test;
import java.util.List;
import static org.mockito.Mockito.*;
import static org.assertj.core.api.Assertions.*;
class SeatQueryServiceTest {
    final ScheduleGateway gateway=mock(ScheduleGateway.class);
    final SeatRepository repo=mock(SeatRepository.class);
    final SeatQueryService service=new SeatQueryService(gateway,repo);
    void snapshot(){
        when(gateway.getPublicShowtime(1)).thenReturn(new StubScheduleGateway().getShowtime(1));
        when(gateway.getHallSeats(1)).thenReturn(List.of(new ScheduleGateway.PhysicalSeat(101,"1-1",1,1)));
    }
    SeatRow occupied(){return new SeatRow(78,1,101,"1-1",1,1,SeatStatus.SOLD,8L,null);}
    @Test void unavailablePublicShowtimeStopsBeforeOccupancyQuery(){
        when(gateway.getPublicShowtime(1)).thenThrow(BizException.notFound("SHOWTIME_NOT_FOUND","hidden"));
        assertThatThrownBy(()->service.getSeats(1)).isInstanceOf(BizException.class);
        verifyNoInteractions(repo);verify(gateway,never()).getShowtime(anyLong());
    }
    @Test void returnsRealIdsAndCompatibleCodes(){
        snapshot();when(repo.findByShowtime(1)).thenReturn(List.of(occupied()));
        var seat=service.getSeats(1).get(0);
        assertThat(seat.showtimeSeatId()).isEqualTo(78);assertThat(seat.seatId()).isEqualTo(101);
        assertThat(seat.status()).isEqualTo(SeatStatus.SOLD);assertThat(seat.seatNo()).isEqualTo("1-1");
    }
    @Test void replicaMissingRowRetriesMaster(){
        snapshot();when(repo.findByShowtime(1)).thenReturn(List.of());
        when(repo.findByShowtimeOnMaster(1)).thenReturn(List.of(occupied()));
        assertThat(service.getSeats(1).get(0).status()).isEqualTo(SeatStatus.SOLD);
        verify(repo).findByShowtimeOnMaster(1);
    }
    @Test void missingInitializationNeverBecomesAvailable(){
        snapshot();when(repo.findByShowtime(1)).thenReturn(List.of());
        when(repo.findByShowtimeOnMaster(1)).thenReturn(List.of());
        assertThatThrownBy(()->service.getSeats(1)).isInstanceOf(BizException.class)
                .extracting(e->((BizException)e).code()).isEqualTo("SEATS_NOT_INITIALIZED");
    }
}
