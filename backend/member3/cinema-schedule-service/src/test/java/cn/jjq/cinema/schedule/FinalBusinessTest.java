package cn.jjq.cinema.schedule;

import cn.jjq.cinema.schedule.api.*;
import cn.jjq.cinema.schedule.service.*;
import cn.jjq.cinema.schedule.integration.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;
import java.time.*;
import java.math.BigDecimal;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicInteger;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
import static org.mockito.ArgumentMatchers.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:finalBusiness;MODE=MySQL;DB_CLOSE_DELAY=-1"})
@AutoConfigureMockMvc
class FinalBusinessTest {
    @Autowired ScheduleService service; @Autowired ShowtimeLifecycleService lifecycle;
    @Autowired JdbcTemplate db; @Autowired MockMvc mvc;
    @MockBean OrderIntegrationPort orders;
    final Map<String,OrderContracts.Result> receipts=new ConcurrentHashMap<>();
    final AtomicInteger failures=new AtomicInteger(),refundEffects=new AtomicInteger();
    @BeforeEach void clean(){
        for(String table:List.of("operation_result","operation_target","business_operation","showtime","movie"))db.update("DELETE FROM "+table);
        receipts.clear();failures.set(0);refundEffects.set(0);reset(orders);
        when(orders.exchange(anyString(),anyLong(),any())).thenAnswer(call->{
            String phase=call.getArgument(0);OrderContracts.Command cmd=call.getArgument(2);
            if("cancel".equals(phase)&&failures.getAndUpdate(n->Math.max(0,n-1))>0)
                throw new ApiException(org.springframework.http.HttpStatus.SERVICE_UNAVAILABLE,"injected before commit");
            return receipts.computeIfAbsent(cmd.operationId(),key->{
                boolean refund="cancel".equals(phase);if(refund)refundEffects.incrementAndGet();
                return new OrderContracts.Result(key,cmd.version(),"MOCK","SUCCEEDED",cmd.seats().size(),0,0,0,refund?1:0,refund?1:0,List.of(),refund?new BigDecimal("35.00"):BigDecimal.ZERO);
            });
        });
        when(orders.seatsForShowtime(anyLong())).thenThrow(new ApiException(org.springframework.http.HttpStatus.NOT_IMPLEMENTED,"订单座位未接入"));
    }
    Models.Showtime create(){
        var movie=service.createMovie(new Models.MovieInput("final-test",120,"test",null,null));
        return service.createShowtime(new Models.ShowtimeInput(movie.id(),1L,LocalDate.now().plusDays(50).atTime(10,0),new BigDecimal("35.00")));
    }
    Models.Showtime open(Models.Showtime st){
        var ready=lifecycle.initialize(st.id(),"initialize-final",st.version());
        return lifecycle.open(st.id(),"open-final-sales",ready.version());
    }
    @ParameterizedTest @ValueSource(strings={"NOT_OPEN","CANCELLING","CANCELLED","FINISHED","UNLISTED","CUTOFF"})
    void publicSeatsEnforceEligibilityButInternalAndAdminKeepHistory(String state)throws Exception{
        var st=open(create());
        switch(state){
            case "NOT_OPEN"->db.update("UPDATE showtime SET sale_status='NOT_OPEN' WHERE id=?",st.id());
            case "UNLISTED"->db.update("UPDATE movie SET status='INACTIVE' WHERE id=?",st.movieId());
            case "CUTOFF"->db.update("UPDATE showtime SET sale_cutoff=? WHERE id=?",LocalDateTime.now().minusMinutes(1),st.id());
            default->db.update("UPDATE showtime SET status=?,sale_status='CLOSED' WHERE id=?",state,st.id());
        }
        mvc.perform(get("/api/showtimes/{id}/seats",st.id()).header("X-Trace-Id","public-seat-check"))
            .andExpect(status().isNotFound()).andExpect(jsonPath("code").value(404)).andExpect(jsonPath("traceId").value("public-seat-check"));
        verify(orders,never()).seatsForShowtime(anyLong());
        mvc.perform(get("/internal/showtimes/{id}",st.id())).andExpect(status().isOk()).andExpect(jsonPath("id").value(st.id()));
        mvc.perform(get("/api/admin/showtimes/{id}",st.id())).andExpect(status().isOk()).andExpect(jsonPath("id").value(st.id()));
    }
    @Test void eligibleSeatsRemainUnavailableWithoutRealOccupancy()throws Exception{
        var st=open(create());
        mvc.perform(get("/api/showtimes/{id}/seats",st.id())).andExpect(status().isNotImplemented()).andExpect(jsonPath("traceId").isString());
        var old=new Models.SeatStatus("R1-S1","AVAILABLE");assertNull(old.seatId());assertNull(old.showtimeSeatId());
        var candidate=new Models.SeatStatus("R1-S1","AVAILABLE",11L,1001L,1,1);
        assertNotEquals(candidate.seatId(),candidate.showtimeSeatId());assertEquals(old.seatNo(),candidate.seatNo());
    }
    @Test void operationValidationAndMissingOperationsHaveDifferentStatus()throws Exception{
        mvc.perform(get("/internal/operations/bad!")).andExpect(status().isBadRequest());
        mvc.perform(post("/internal/operations/bad!/retry")).andExpect(status().isBadRequest());
        mvc.perform(get("/internal/operations/missing-operation")).andExpect(status().isNotFound());
        mvc.perform(post("/internal/operations/missing-operation/retry")).andExpect(status().isNotFound());
    }
    @Test void rejectedCancellationCannotBecomeFalseSuccess(){
        var st=create();db.update("UPDATE showtime SET start_time=? WHERE id=?",LocalDateTime.now().minusMinutes(1),st.id());
        assertThrows(ApiException.class,()->lifecycle.cancel(st.id(),"reject-started-show",st.version()));
        assertEquals("REJECTED",lifecycle.progress("reject-started-show").get("status"));
        assertThrows(ApiException.class,()->lifecycle.resume("reject-started-show"));assertEquals(0,refundEffects.get());
    }
    @Test void acceptedCancellationContinuesAfterStartAndReplaysWithoutRefundingTwice(){
        var st=create();failures.set(1);
        assertEquals("CANCELLING",lifecycle.cancel(st.id(),"accepted-before-start",st.version()).status());
        db.update("UPDATE showtime SET start_time=? WHERE id=?",LocalDateTime.now().minusMinutes(1),st.id());
        assertEquals("CANCELLED",lifecycle.cancel(st.id(),"accepted-before-start",st.version()).status());
        lifecycle.resume("accepted-before-start");lifecycle.cancel(st.id(),"accepted-before-start",st.version());
        assertEquals(1,refundEffects.get());assertEquals("SUCCEEDED",lifecycle.progress("accepted-before-start").get("status"));
    }
    @Test void concurrentManualAndAutomaticRetriesShareOrderSideIdempotency()throws Exception{
        var st=create();failures.set(1);lifecycle.cancel(st.id(),"manual-and-leader",st.version());
        ExecutorService pool=Executors.newFixedThreadPool(3);
        try{
            var futures=pool.invokeAll(List.of(()->lifecycle.resume("manual-and-leader"),()->lifecycle.resume("manual-and-leader"),()->lifecycle.resume("manual-and-leader")));
            for(var result:futures)assertEquals("SUCCEEDED",((Map<?,?>)result.get(10,TimeUnit.SECONDS)).get("status"));
        }finally{pool.shutdownNow();}
        lifecycle.unlist(st.movieId(),"repeat-unlisting-a");lifecycle.unlist(st.movieId(),"repeat-unlisting-b");
        assertEquals(1,refundEffects.get());assertEquals("CANCELLED",service.showtime(st.id()).status());
    }
    @Test void unlistWhileUpdateFrozenCannotReviveTheShowtime()throws Exception{
        var st=create();CountDownLatch frozen=new CountDownLatch(1),release=new CountDownLatch(1);
        var original=orders;
        when(original.exchange(eq("freeze"),eq(st.id()),any())).thenAnswer(call->{
            OrderContracts.Command cmd=call.getArgument(2);
            if(cmd.operationId().startsWith("update-race")){frozen.countDown();assertTrue(release.await(10,TimeUnit.SECONDS));}
            return new OrderContracts.Result(cmd.operationId(),cmd.version(),"MOCK","SUCCEEDED",0,0,0,0,0,0,List.of());
        });
        ExecutorService pool=Executors.newSingleThreadExecutor();
        try{
            var updated=pool.submit(()->assertThrows(ApiException.class,()->lifecycle.update(st.id(),new Models.ShowtimeInput(st.movieId(),2L,st.startTime().plusHours(5),st.price()),"update-race-operation",st.version())));
            assertTrue(frozen.await(10,TimeUnit.SECONDS));lifecycle.unlist(st.movieId(),"unlist-race-operation");release.countDown();updated.get(10,TimeUnit.SECONDS);
        }finally{release.countDown();pool.shutdownNow();}
        assertEquals("CANCELLED",service.showtime(st.id()).status());assertEquals("SUPERSEDED",lifecycle.progress("update-race-operation").get("status"));
    }
}
