package cn.jjq.cinema.coordinator;

import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@org.springframework.context.annotation.Profile("!mock-orders")
public class CoordinatorStatusController {
    private final LeaderCoordinator leader;
    private final ReconciliationScheduler scheduler;

    public CoordinatorStatusController(LeaderCoordinator leader, ReconciliationScheduler scheduler) {
        this.leader = leader;
        this.scheduler = scheduler;
    }

    @GetMapping("/internal/coordinator/status")
    public Status status() {
        return new Status(leader.instanceId(), leader.hasLeadership() ? "LEADER" : "FOLLOWER",
                scheduler.lastSuccessfulRequestId());
    }

    public record Status(String instanceId, String role, String lastSuccessfulRequestId) {}
}
