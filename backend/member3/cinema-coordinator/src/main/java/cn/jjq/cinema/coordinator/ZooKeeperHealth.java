package cn.jjq.cinema.coordinator;
import org.springframework.stereotype.Component;
import org.springframework.context.annotation.Profile;
import org.springframework.boot.actuate.health.*;
@Component("zooKeeper") @Profile("!mock-orders")
public class ZooKeeperHealth implements HealthIndicator {
    private final LeaderCoordinator leader;
    public ZooKeeperHealth(LeaderCoordinator leader){this.leader=leader;}
    public Health health(){return (leader.connected()?Health.up():Health.down()).withDetail("instance",leader.instanceId()).build();}
}
