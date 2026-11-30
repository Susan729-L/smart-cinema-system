package cn.jjq.cinema.schedule.api;

import cn.jjq.cinema.schedule.service.ScheduleService;
import com.alibaba.csp.sentinel.Entry;
import com.alibaba.csp.sentinel.SphU;
import com.alibaba.csp.sentinel.slots.block.BlockException;
import org.springframework.http.HttpStatus;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.bind.annotation.*;
import java.util.List;

@RestController
@RequestMapping("/api")
public class PublicController {
    private static final Logger log = LoggerFactory.getLogger(PublicController.class);
    private final ScheduleService service;
    public PublicController(ScheduleService service) { this.service = service; }

    @GetMapping("/movies")
    public List<Models.Movie> movies() { return service.publicMovies(); }

    @GetMapping("/movies/{id}")
    public Models.Movie movie(@PathVariable long id) { return service.publicMovie(id); }

    @GetMapping("/cinemas")
    public List<Models.Cinema> cinemas() { return service.cinemas(); }

    @GetMapping("/halls")
    public List<Models.Hall> halls(@RequestParam(required = false) Long cinemaId) { return service.halls(cinemaId); }

    @GetMapping("/halls/{id}/seats")
    public List<Models.Seat> seats(@PathVariable long id) { return service.seats(id); }

    @GetMapping("/showtimes")
    public List<Models.Showtime> showtimes(@RequestParam(required = false) Long movieId,
                                          @RequestParam(required = false) Long cinemaId,
                                          @RequestParam(required = false) Long hallId) {
        Entry entry = null;
        try {
            entry = SphU.entry("showtimes-query");
            return service.publicShowtimes(movieId, cinemaId, hallId);
        } catch (BlockException ex) {
            log.warn("Sentinel blocked showtimes-query movieId={} cinemaId={} hallId={}", movieId, cinemaId, hallId);
            throw new ApiException(HttpStatus.TOO_MANY_REQUESTS, "当前请求较多，请稍后重试");
        } finally {
            if (entry != null) entry.exit();
        }
    }

    @GetMapping("/showtimes/{id}")
    public Models.Showtime showtime(@PathVariable long id) { return service.publicShowtime(id); }

    @GetMapping("/showtimes/{id}/seats")
    public List<Models.SeatStatus> showtimeSeats(@PathVariable long id) {
        return service.seatsForShowtime(id);
    }
}
