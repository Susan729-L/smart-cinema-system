package cn.jjq.cinema.schedule;

import cn.jjq.cinema.schedule.api.*;
import cn.jjq.cinema.schedule.service.*;
import cn.jjq.cinema.schedule.integration.*;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import java.time.*;
import java.math.BigDecimal;
import java.util.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:round3;MODE=MySQL;DB_CLOSE_DELAY=-1","cinema.rules.clearance-minutes=15"})
class Round3BusinessTest {
    @Autowired ScheduleService service;
    @Autowired ShowtimeLifecycleService lifecycle;
    @Autowired ShowtimeMaintenance maintenance;
    @Autowired JdbcTemplate db;
    @MockBean OrderIntegrationPort orders;
    int orderCount,failures,refunds;boolean redeemed;
    @BeforeEach void clean(){
        db.update("DELETE FROM operation_result");db.update("DELETE FROM operation_target");db.update("DELETE FROM business_operation");db.update("DELETE FROM showtime");db.update("DELETE FROM movie");db.update("DELETE FROM seat WHERE hall_id>2");db.update("DELETE FROM hall WHERE id>2");
        orderCount=0;failures=0;refunds=0;redeemed=false;reset(orders);
        when(orders.exchange(anyString(),anyLong(),any())).thenAnswer(call->{
            String action=call.getArgument(0);OrderContracts.Command command=call.getArgument(2);
            if("cancel".equals(action)&&failures-->0)throw new ApiException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"injected");
            boolean anomaly="cancel".equals(action)&&redeemed;
            int repaired="cancel".equals(action)&&!anomaly?orderCount:0;
            if("cancel".equals(action)&&!anomaly){refunds+=orderCount;orderCount=0;}
            return new OrderContracts.Result(command.operationId(),command.version(),"MOCK",anomaly?"MANUAL_REVIEW":"SUCCEEDED",command.seats().size(),0,orderCount,0,repaired,repaired,anomaly?List.of("REDEEMED"):List.of());
        });
    }
    Models.Movie movie(){return service.createMovie(new Models.MovieInput("round3",120,"test",null,null));}
    Models.ShowtimeInput input(long movie,long hall,int hour,int minute){return new Models.ShowtimeInput(movie,hall,LocalDate.now().plusDays(20).atTime(hour,minute),new BigDecimal("35.00"));}
    Models.Showtime create(long movie){return service.createShowtime(input(movie,1,10,0));}
    @Test void stableSeatsGeneratedAndNeverRenumbered(){
        var hall=service.createHall(1,new Models.HallInput("new-layout",2,3));
        var before=service.seats(hall.id());assertEquals(6,before.size());
        assertEquals(before,service.seats(hall.id()));assertTrue(before.stream().allMatch(s->s.seatId()>0&&s.seatCode().equals(s.seatNo())));
        service.updateHall(hall.id(),new Models.HallInput("expanded",3,4));
        for(var original:before)assertTrue(service.seats(hall.id()).stream().anyMatch(s->s.seatCode().equals(original.seatCode())&&s.seatId()==original.seatId()));
        service.createShowtime(input(movie().id(),hall.id(),10,0));
        assertThrows(ApiException.class,()->service.updateHall(hall.id(),new Models.HallInput("bad",2,2)));
        assertThrows(ApiException.class,()->service.createHall(1,new Models.HallInput("huge",50,50)));
    }
    @Test void clearanceFifteenMinutesIsAppliedByDefault(){
        long movie=movie().id();create(movie);
        assertThrows(ApiException.class,()->service.createShowtime(input(movie,1,12,14)));
        assertEquals(12,service.createShowtime(input(movie,1,12,15)).startTime().getHour());
    }
    @Test void initializationAndOpeningAreDistinctAndVersioned(){
        var st=create(movie().id());assertEquals("NOT_OPEN",st.saleStatus());assertEquals("NONE",st.initializationMode());assertTrue(service.publicShowtimes(null,null,null).isEmpty());
        assertThrows(ApiException.class,()->lifecycle.open(st.id(),"not-ready-open",st.version()));assertEquals("REJECTED",lifecycle.progress("not-ready-open").get("status"));
        var initialized=lifecycle.initialize(st.id(),"initialize-seats",st.version());
        assertEquals("MOCK",initialized.initializationMode());assertEquals("NOT_OPEN",initialized.saleStatus());
        var opened=lifecycle.open(st.id(),"open-sales-now",initialized.version());
        assertEquals("OPEN",opened.saleStatus());assertEquals(1,service.publicShowtimes(null,null,null).size());
        assertEquals(opened.id(),service.publicShowtime(st.id()).id());
        db.update("UPDATE showtime SET sale_cutoff=? WHERE id=?",LocalDateTime.now().minusMinutes(1),st.id());
        assertTrue(service.publicShowtimes(null,null,null).isEmpty());maintenance.finish();assertEquals("CLOSED",service.showtime(st.id()).saleStatus());
    }
    @Test void failedCancellationPersistsAndRetryIsIdempotent(){
        var st=create(movie().id());orderCount=1;failures=1;
        var pending=lifecycle.cancel(st.id(),"cancel-failed-once",st.version());
        assertEquals("CANCELLING",pending.status());assertEquals("CLOSED",pending.saleStatus());assertEquals(0,refunds);
        assertEquals("PENDING",lifecycle.progress("cancel-failed-once").get("status"));
        lifecycle.resume("cancel-failed-once");assertEquals("CANCELLED",service.showtime(st.id()).status());assertEquals(1,refunds);
        lifecycle.resume("cancel-failed-once");lifecycle.cancel(st.id(),"cancel-failed-once",st.version());assertEquals(1,refunds);
    }
    @Test void unlistingCancelsFutureButPreservesStartedAndFinished(){
        long movie=movie().id();var future=create(movie);
        var started=service.createShowtime(input(movie,2,10,0));
        var ended=service.createShowtime(input(movie,2,15,0));
        db.update("UPDATE showtime SET start_time=?,end_time=? WHERE id=?",LocalDateTime.now().minusMinutes(30),LocalDateTime.now().plusMinutes(90),started.id());
        db.update("UPDATE showtime SET start_time=?,end_time=? WHERE id=?",LocalDateTime.now().minusHours(4),LocalDateTime.now().minusHours(2),ended.id());maintenance.finish();
        lifecycle.unlist(movie,"unlist-entire-movie");
        assertEquals("CANCELLED",service.showtime(future.id()).status());assertEquals("SCHEDULED",service.showtime(started.id()).status());assertEquals("FINISHED",service.showtime(ended.id()).status());
        assertEquals(3,service.showtimes(movie,null,null).size());assertTrue(service.publicShowtimes(movie,null,null).isEmpty());
        lifecycle.unlist(movie,"unlist-entire-movie");
        assertThrows(ApiException.class,()->service.createShowtime(input(movie,1,15,0)));
    }
    @Test void ordersPreventDirectUpdateAndEmptyUpdateReinitializes(){
        var st=create(movie().id());orderCount=1;
        assertThrows(ApiException.class,()->lifecycle.update(st.id(),input(st.movieId(),1,15,0),"update-with-orders",st.version()));
        assertEquals(10,service.showtime(st.id()).startTime().getHour());
        orderCount=0;
        var empty=service.createShowtime(input(st.movieId(),2,10,0));
        var updated=lifecycle.update(empty.id(),input(st.movieId(),2,15,0),"update-empty-show",empty.version());
        assertEquals(15,updated.startTime().getHour());assertEquals("MOCK",updated.initializationMode());
        assertThrows(ApiException.class,()->lifecycle.update(empty.id(),input(st.movieId(),2,16,0),"update-empty-show",empty.version()));
    }
    @Test void redeemedAnomalyRequiresManualReviewAndCannotPretendRefundSuccess(){
        var st=create(movie().id());orderCount=1;redeemed=true;
        assertEquals("CANCELLING",lifecycle.cancel(st.id(),"redeemed-review",st.version()).status());
        assertEquals("MANUAL_REVIEW",lifecycle.progress("redeemed-review").get("status"));assertEquals(0,refunds);
        assertFalse(lifecycle.pendingCancellations().contains("redeemed-review"));
    }
    @Test void incompleteSuccessfulOrderReplyCannotMarkCancellationComplete(){
        var st=create(movie().id());
        when(orders.exchange(eq("cancel"),eq(st.id()),any())).thenAnswer(call->{OrderContracts.Command c=call.getArgument(2);
            return new OrderContracts.Result(c.operationId(),c.version(),"MOCK","SUCCEEDED",0,1,1,0,0,0,List.of());});
        assertEquals("CANCELLING",lifecycle.cancel(st.id(),"malformed-success",st.version()).status());
        assertEquals("PENDING",lifecycle.progress("malformed-success").get("status"));
    }
    @Test void persistedRequestKeyOrderDoesNotBreakIdempotentReplay()throws Exception{
        var st=create(movie().id());var input=input(st.movieId(),1,15,0);
        var changed=lifecycle.update(st.id(),input,"map-order-replay",st.version());
        String text=db.queryForObject("SELECT payload FROM business_operation WHERE operation_id='map-order-replay'",String.class);
        var mapper=new com.fasterxml.jackson.databind.ObjectMapper();var original=mapper.readTree(text);
        var reversed=new java.util.LinkedHashMap<String,Object>();reversed.put("version",original.get("version"));reversed.put("input",original.get("input"));
        db.update("UPDATE business_operation SET payload=? WHERE operation_id='map-order-replay'",mapper.writeValueAsString(reversed));
        assertEquals(changed.version(),lifecycle.update(st.id(),input,"map-order-replay",st.version()).version());
    }
    @Test void cancellationSupersedesInFlightUpdateWithoutRevivingIt(){
        var st=create(movie().id());
        when(orders.exchange(eq("initialize"),eq(st.id()),any())).thenAnswer(call->{
            lifecycle.cancel(st.id(),"cancel-during-update",null);
            throw new ApiException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"late failed update reply");
        });
        assertThrows(ApiException.class,()->lifecycle.update(st.id(),input(st.movieId(),1,15,0),"update-in-flight",st.version()));
        assertEquals("CANCELLED",service.showtime(st.id()).status());
        assertEquals("CLOSED",service.showtime(st.id()).saleStatus());
        assertEquals("SUPERSEDED",lifecycle.progress("update-in-flight").get("status"));
    }
}
