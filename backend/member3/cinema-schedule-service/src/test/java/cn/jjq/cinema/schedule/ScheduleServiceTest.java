package cn.jjq.cinema.schedule;

import cn.jjq.cinema.schedule.api.ApiException;
import cn.jjq.cinema.schedule.api.Models;
import cn.jjq.cinema.schedule.service.ScheduleService;
import cn.jjq.cinema.schedule.governance.SentinelRules;
import cn.jjq.cinema.schedule.integration.UnconnectedOrderAdapter;
import com.alibaba.csp.sentinel.slots.block.flow.FlowRuleManager;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.MockMvc;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.*;

import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

@SpringBootTest
@AutoConfigureMockMvc
class ScheduleServiceTest {
    @Autowired ScheduleService service;
    @Autowired cn.jjq.cinema.schedule.service.ShowtimeLifecycleService lifecycle;
    @Autowired JdbcTemplate jdbc;
    @Autowired MockMvc mvc;

    @BeforeEach
    void clean() {
        jdbc.update("DELETE FROM operation_result");
        jdbc.update("DELETE FROM operation_target");
        jdbc.update("DELETE FROM business_operation");
        jdbc.update("DELETE FROM showtime");
        jdbc.update("DELETE FROM seat WHERE hall_id>2");
        jdbc.update("DELETE FROM movie");
        jdbc.update("DELETE FROM hall WHERE id>2");
    }

    private Models.Movie movie() {
        return service.createMovie(new Models.MovieInput("测试电影", 120, "剧情", "简介", null));
    }

    private Models.ShowtimeInput input(long movieId, long hallId, int hour) {
        return new Models.ShowtimeInput(movieId, hallId,
                java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")).plusDays(30).atTime(hour,0), new BigDecimal("35.00"));
    }

    @Test
    void movieLifecycle() {
        Models.Movie created = movie();
        assertEquals("测试电影", service.movie(created.id()).title());
        assertEquals(1, service.movies().size());
        Models.Movie changed = service.updateMovie(created.id(), new Models.MovieInput("改名", 90, "喜剧", null, null));
        assertEquals("改名", changed.title());
        assertEquals("INACTIVE", service.unlistMovie(created.id()).status());
    }

    @Test
    void showtimeConflictAndOtherHall() {
        long movieId = movie().id();
        Models.Showtime first = service.createShowtime(input(movieId, 1, 10));
        assertEquals(1, service.showtimes(movieId, null, null).size());
        assertEquals(12, first.endTime().getHour());
        ApiException conflict = assertThrows(ApiException.class,
                () -> service.createShowtime(input(movieId, 1, 11)));
        assertEquals(HttpStatus.CONFLICT, conflict.status());
        assertEquals(2, service.createShowtime(input(movieId, 2, 11)).hallId());
        assertEquals(2, service.showtimes(null, 1L, null).size());
    }

    @Test
    void hallManagementAndPhysicalSeatLayout() {
        Models.Hall created = service.createHall(1, new Models.HallInput("测试厅", 2, 3));
        assertEquals(1, created.cinemaId());
        assertEquals(6, service.seats(created.id()).size());
        assertEquals("2-3", service.seats(created.id()).get(5).seatNo());
        assertTrue(service.halls(1L).stream().anyMatch(h -> h.id() == created.id()));

        Models.Hall updated = service.updateHall(created.id(), new Models.HallInput("测试厅改名", 3, 4));
        assertEquals(12, service.seats(updated.id()).size());
        service.createShowtime(input(movie().id(), updated.id(), 10));
        ApiException conflict = assertThrows(ApiException.class,
                () -> service.updateHall(updated.id(), new Models.HallInput("再次改名", 4, 4)));
        assertEquals(HttpStatus.CONFLICT, conflict.status());
    }

    @Test
    void adjacentShowtimesAllowedAndUnlistedMovieRejected() {
        Models.Movie movie = movie();
        service.createShowtime(input(movie.id(), 1, 10));
        service.createShowtime(input(movie.id(), 1, 12));
        assertEquals(2, service.showtimes(movie.id(), 1L, 1L).size());
        service.unlistMovie(movie.id());
        ApiException conflict = assertThrows(ApiException.class,
                () -> service.createShowtime(input(movie.id(), 1, 14)));
        assertEquals(HttpStatus.CONFLICT, conflict.status());
    }

    @Test
    void modificationAlsoChecksConflict() {
        long movieId = movie().id();
        service.createShowtime(input(movieId, 1, 10));
        Models.Showtime second = service.createShowtime(input(movieId, 1, 14));
        assertThrows(ApiException.class, () -> service.updateShowtime(second.id(), input(movieId, 1, 11)));
        assertEquals(14, service.showtime(second.id()).startTime().getHour());
    }

    @Test
    void cancellationAndMovieDurationBoundary() {
        Models.Movie movie = movie();
        Models.Showtime showtime = service.createShowtime(input(movie.id(), 1, 10));
        ApiException changeDuration = assertThrows(ApiException.class,
                () -> service.updateMovie(movie.id(), new Models.MovieInput("测试电影", 90, "剧情", null, null)));
        assertEquals(HttpStatus.CONFLICT, changeDuration.status());
        assertEquals("CANCELLED", service.cancelShowtime(showtime.id()).status());
        assertEquals(1, service.createShowtime(input(movie.id(), 1, 10)).hallId());
    }

    @Test
    void orderBoundaryDeniesCancellationOutsideDemo() {
        var adapter = new UnconnectedOrderAdapter(false);
        var showtime = new Models.Showtime(1, 1, 1, 1, LocalDateTime.now(), LocalDateTime.now().plusHours(2),
                BigDecimal.ONE, "SCHEDULED", LocalDateTime.now());
        ApiException error = assertThrows(ApiException.class, () -> adapter.beforeShowtimeCancellation(showtime));
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE, error.status());
    }

    @Test
    void concurrentCreationAllowsOnlyOne() throws Exception {
        long movieId = movie().id();
        long otherMovieId = movie().id();
        ExecutorService pool = Executors.newFixedThreadPool(2);
        CountDownLatch gate = new CountDownLatch(1);
        try {
            java.util.function.LongFunction<Callable<Boolean>> task = candidateMovie -> () -> {
                gate.await();
                try {
                    service.createShowtime(input(candidateMovie, 1, 10));
                    return true;
                } catch (ApiException ex) {
                    assertEquals(HttpStatus.CONFLICT, ex.status());
                    return false;
                }
            };
            Future<Boolean> a = pool.submit(task.apply(movieId));
            Future<Boolean> b = pool.submit(task.apply(otherMovieId));
            gate.countDown();
            List<Boolean> results = List.of(a.get(10, TimeUnit.SECONDS), b.get(10, TimeUnit.SECONDS));
            assertEquals(1, results.stream().filter(Boolean::booleanValue).count());
            assertEquals(1, service.showtimes(null, null, 1L).size());
        } finally {
            pool.shutdownNow();
        }
    }

    @Test
    void invalidParameterAndDuplicateHallReturnUnifiedErrors() throws Exception {
        mvc.perform(get("/api/movies/not-a-number"))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value(400));
        mvc.perform(post("/api/admin/cinemas/1/halls").contentType("application/json")
                        .content("{\"name\":\"1号厅\",\"rowsCount\":5,\"seatsPerRow\":8}"))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(409));
    }

    @Test
    void restApiReturnsJsonAndConflictStatus() throws Exception {
        long movieId = movie().id();
        String body = "{\"movieId\":" + movieId + ",\"hallId\":1,\"startTime\":\"" + input(movieId,1,10).startTime() + "\",\"price\":35.00}";
        mvc.perform(post("/api/admin/showtimes").contentType("application/json").content(body))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.status").value("SCHEDULED"));
        mvc.perform(post("/api/admin/showtimes").contentType("application/json").content(body))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.code").value(409));
        long openedId=service.showtimes(movieId,null,null).get(0).id();
        var initialized=lifecycle.initialize(openedId,"old-test-init",0L);
        lifecycle.open(openedId,"old-test-open",initialized.version());
        mvc.perform(get("/api/showtimes").param("movieId", Long.toString(movieId)))
                .andExpect(status().isOk()).andExpect(jsonPath("$[0].movieId").value(movieId));
        long showtimeId = service.showtimes(movieId, null, null).get(0).id();
        mvc.perform(get("/api/showtimes/" + showtimeId + "/seats"))
                .andExpect(status().isNotImplemented()).andExpect(jsonPath("$.code").value(501));
        mvc.perform(get("/api/halls/1/seats"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.length()").value(40));
    }

    @Test
    void sentinelRuleChangeChangesHttpResponse() throws Exception {
        try {
            FlowRuleManager.loadRules(List.of(SentinelRules.qpsRule(SentinelRules.SHOWTIMES, 0)));
            mvc.perform(get("/api/showtimes"))
                    .andExpect(status().isTooManyRequests())
                    .andExpect(jsonPath("$.code").value(429));
            FlowRuleManager.loadRules(List.of(SentinelRules.qpsRule(SentinelRules.SHOWTIMES, 100)));
            mvc.perform(get("/api/showtimes")).andExpect(status().isOk());
        } finally {
            FlowRuleManager.loadRules(List.of(SentinelRules.qpsRule(SentinelRules.SHOWTIMES, 5),
                    SentinelRules.qpsRule(SentinelRules.TICKET_ENTRY, 10)));
        }
    }

    @Test
    void openApiListsShowtimeEndpoint() throws Exception {
        mvc.perform(get("/v3/api-docs"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.paths['/api/showtimes']").exists());
    }

    @Test
    void round2ParameterBounds() throws Exception {
        for (String body : List.of("{\"title\":\"x\",\"duration\":601,\"genre\":\"x\"}",
                "{\"title\":\"" + "x".repeat(201) + "\",\"duration\":120,\"genre\":\"x\"}"))
            mvc.perform(post("/api/admin/movies").contentType("application/json").content(body)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/admin/cinemas/1/halls").contentType("application/json")
                .content("{\"name\":\"huge\",\"rowsCount\":101,\"seatsPerRow\":100}"))
                .andExpect(status().isBadRequest());
        long id=movie().id();
        for(String price:List.of("-1","1.001","100000000"))
            mvc.perform(post("/api/admin/showtimes").contentType("application/json")
                .content("{\"movieId\":"+id+",\"hallId\":1,\"startTime\":\"2030-01-01T10:00:00\",\"price\":"+price+"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/admin/showtimes").contentType("application/json")
                .content("{\"movieId\":"+id+",\"hallId\":1,\"startTime\":\"2020-01-01T10:00:00\",\"price\":35}"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void round2DatabaseBoundsAndPublicVisibility() throws Exception {
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
            () -> jdbc.update("UPDATE hall SET rows_count=101 WHERE id=1"));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
            () -> jdbc.update("INSERT INTO movie(title,duration,genre,status) VALUES ('bad',601,'x','ACTIVE')"));
        Models.Movie m=movie();
        Models.Showtime st=service.createShowtime(input(m.id(),1,10));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
            () -> jdbc.update("UPDATE showtime SET price=-1 WHERE id=?",st.id()));
        assertThrows(org.springframework.dao.DataIntegrityViolationException.class,
            () -> jdbc.update("UPDATE showtime SET end_time=start_time WHERE id=?",st.id()));
        service.unlistMovie(m.id());
        assertTrue(service.publicMovies().isEmpty());
        assertTrue(service.publicShowtimes(null,null,null).isEmpty());
        assertEquals(1,service.showtimes(null,null,null).size());
        mvc.perform(get("/api/movies/"+m.id())).andExpect(status().isNotFound());
        mvc.perform(get("/api/admin/movies/"+m.id())).andExpect(status().isOk());
        assertEquals(st.id(),service.showtime(st.id()).id());
    }

    @Test
    void round2UpdateOrderBoundaryAndClosedAdmin() throws Exception {
        var adapter=new UnconnectedOrderAdapter(false);
        var st=new Models.Showtime(1,1,1,1,LocalDateTime.now(),LocalDateTime.now().plusHours(2),BigDecimal.ONE,"SCHEDULED",LocalDateTime.now());
        assertEquals(HttpStatus.SERVICE_UNAVAILABLE,assertThrows(ApiException.class,
            () -> adapter.beforeShowtimeUpdate(st,input(1,1,10))).status());
        var filter=new cn.jjq.cinema.schedule.api.DevelopmentAccessFilter(false);
        var req=new org.springframework.mock.web.MockHttpServletRequest("GET","/api/admin/movies");
        var res=new org.springframework.mock.web.MockHttpServletResponse();
        filter.doFilter(req,res,new org.springframework.mock.web.MockFilterChain());
        assertEquals(503,res.getStatus());
    }
}
