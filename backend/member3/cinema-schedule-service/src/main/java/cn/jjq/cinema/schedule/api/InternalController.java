package cn.jjq.cinema.schedule.api;
import cn.jjq.cinema.schedule.service.*;
import org.springframework.web.bind.annotation.*;
import java.util.*;

@RestController @RequestMapping("/internal")
public class InternalController {
    private final ScheduleService schedule;private final ShowtimeLifecycleService lifecycle;
    public InternalController(ScheduleService schedule,ShowtimeLifecycleService lifecycle){this.schedule=schedule;this.lifecycle=lifecycle;}
    @GetMapping("/showtimes/{id}") public Models.Showtime showtime(@PathVariable long id){return schedule.showtime(id);}
    @GetMapping("/halls/{id}/seats") public List<Models.Seat> seats(@PathVariable long id){return schedule.seats(id);}
    @GetMapping("/operations/{operationId}") public Map<String,Object> operation(@PathVariable String operationId){return lifecycle.progress(operationId);}
    @GetMapping("/cancellations/pending") public List<String> pending(){return lifecycle.pendingCancellations();}
    @PostMapping("/operations/{operationId}/retry") public Map<String,Object> retry(@PathVariable String operationId){return lifecycle.resume(operationId);}
}
