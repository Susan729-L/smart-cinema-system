package cn.jjq.cinema.coordinator;
import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.actuate.health.HealthEndpoint;
import static org.junit.jupiter.api.Assertions.*;

@SpringBootTest(properties={"cinema.coordinator.zk-connect=127.0.0.1:1","cinema.coordinator.interval-ms=60000"})
class CoordinatorReadinessTest {
    @Autowired HealthEndpoint health;
    @Test void missingZooKeeperIsReportedDownInReadinessGroup() {
        assertEquals("DOWN",health.healthForPath("readiness").getStatus().getCode());
    }
}
