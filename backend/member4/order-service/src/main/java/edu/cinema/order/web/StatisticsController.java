package edu.cinema.order.web;
import edu.cinema.order.service.StatisticsService;
import edu.cinema.order.port.CurrentUserPort;
import org.springframework.web.bind.annotation.*;
@RestController
@RequestMapping("/api/admin/statistics")
public class StatisticsController {
    private final StatisticsService service;private final CurrentUserPort user;
    public StatisticsController(StatisticsService service,CurrentUserPort user){this.service=service;this.user=user;}
    @GetMapping public StatisticsService.Result report(@RequestParam(defaultValue="7") int days) {
        if(!user.isAdmin())throw BizException.forbidden("ACCESS_DENIED","ADMIN required");
        return service.report(days);
    }
}
