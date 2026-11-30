package cn.jjq.cinema.schedule.api;

import cn.jjq.cinema.schedule.service.ScheduleService;
import jakarta.validation.Valid;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/admin")
public class AdminController {
    @org.springframework.beans.factory.annotation.Autowired private cn.jjq.cinema.schedule.service.ShowtimeLifecycleService lifecycle;
    private final ScheduleService service;
    public AdminController(ScheduleService service) { this.service = service; }

    @GetMapping("/movies")
    public java.util.List<Models.Movie> movies() { return service.movies(); }
    @GetMapping("/movies/{id}")
    public Models.Movie movie(@PathVariable long id) { return service.movie(id); }
    @GetMapping("/showtimes")
    public java.util.List<Models.Showtime> showtimes(@RequestParam(required=false) Long movieId,
            @RequestParam(required=false) Long cinemaId, @RequestParam(required=false) Long hallId) {
        return service.showtimes(movieId,cinemaId,hallId);
    }
    @GetMapping("/showtimes/{id}")
    public Models.Showtime showtime(@PathVariable long id) { return service.showtime(id); }

    @PostMapping("/movies")
    @ResponseStatus(HttpStatus.CREATED)
    public Models.Movie createMovie(@Valid @RequestBody Models.MovieInput input) { return service.createMovie(input); }

    @PutMapping("/movies/{id}")
    public Models.Movie updateMovie(@PathVariable long id, @Valid @RequestBody Models.MovieInput input) {
        return service.updateMovie(id, input);
    }

    @PostMapping("/movies/{id}/unlist")
    public org.springframework.http.ResponseEntity<Models.Movie> unlistMovie(@PathVariable long id,
            @RequestHeader(value="X-Operation-Id",required=false) String operation) {
        String op=operation==null?lifecycle.newId():operation;
        Models.Movie result=service.unlistMovie(id,op);
        return org.springframework.http.ResponseEntity.status("SUCCEEDED".equals(lifecycle.progress(op).get("status"))?200:202).header("X-Operation-Id",op).body(result);
    }

    @PostMapping("/cinemas/{cinemaId}/halls")
    @ResponseStatus(HttpStatus.CREATED)
    public Models.Hall createHall(@PathVariable long cinemaId, @Valid @RequestBody Models.HallInput input) {
        return service.createHall(cinemaId, input);
    }

    @PutMapping("/halls/{id}")
    public Models.Hall updateHall(@PathVariable long id, @Valid @RequestBody Models.HallInput input) {
        return service.updateHall(id, input);
    }

    @PostMapping("/showtimes")
    @ResponseStatus(HttpStatus.CREATED)
    public Models.Showtime createShowtime(@org.springframework.validation.annotation.Validated(Models.Create.class) @RequestBody Models.ShowtimeInput input) {
        return service.createShowtime(input);
    }

    @PutMapping("/showtimes/{id}")
    public Models.Showtime updateShowtime(@PathVariable long id, @Valid @RequestBody Models.ShowtimeInput input,
            @RequestHeader(value="X-Operation-Id",required=false) String operation,
            @RequestHeader(value="If-Match",required=false) Long version,jakarta.servlet.http.HttpServletResponse response) {
        String op=operation==null?lifecycle.newId():operation;response.setHeader("X-Operation-Id",op);
        return service.updateShowtime(id,input,op,version);
    }

    @PostMapping("/showtimes/{id}/cancel")
    public org.springframework.http.ResponseEntity<Models.Showtime> cancelShowtime(@PathVariable long id,
            @RequestHeader(value="X-Operation-Id",required=false) String operation,@RequestHeader(value="If-Match",required=false) Long version) {
        String op=operation==null?lifecycle.newId():operation;var result=service.cancelShowtime(id,op,version);
        return org.springframework.http.ResponseEntity.status("CANCELLING".equals(result.status())?202:200).header("X-Operation-Id",op).body(result);
    }
    @PostMapping("/showtimes/{id}/initialize")
    public Models.Showtime initialize(@PathVariable long id,@Valid @RequestBody Models.OperationCommand command){return lifecycle.initialize(id,command.operationId(),command.version());}
    @PostMapping("/showtimes/{id}/open")
    public Models.Showtime open(@PathVariable long id,@Valid @RequestBody Models.OperationCommand command){return lifecycle.open(id,command.operationId(),command.version());}
    @GetMapping("/operations/{operation}")
    public java.util.Map<String,Object> progress(@PathVariable String operation){return lifecycle.progress(operation);}
    @PostMapping("/operations/{operation}/retry")
    public java.util.Map<String,Object> retry(@PathVariable String operation){return lifecycle.resume(operation);}
}
