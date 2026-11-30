package cn.jjq.cinema.coordinator;

import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.apache.curator.framework.CuratorFramework;
import org.apache.curator.framework.CuratorFrameworkFactory;
import org.apache.curator.framework.recipes.leader.LeaderLatch;
import org.apache.curator.framework.recipes.leader.LeaderLatchListener;
import org.apache.curator.framework.state.ConnectionState;
import org.apache.curator.retry.ExponentialBackoffRetry;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

@org.springframework.context.annotation.Profile("!mock-orders")
@Component
public class LeaderCoordinator implements AutoCloseable {
    private static final Logger log = LoggerFactory.getLogger(LeaderCoordinator.class);
    public static final String ELECTION_PATH = "/cinema/reconciliation/leader";
    private final CuratorFramework curator;
    private final LeaderLatch latch;
    private final String instanceId;
    private volatile boolean connected;
    private final java.util.concurrent.atomic.AtomicBoolean closed=new java.util.concurrent.atomic.AtomicBoolean();

    public LeaderCoordinator(@Value("${cinema.coordinator.zk-connect:localhost:2181}") String zkConnect,
                             @Value("${cinema.coordinator.instance-id:demo}") String instanceId) {
        this.instanceId = instanceId;
        this.curator = CuratorFrameworkFactory.builder().connectString(zkConnect)
                .sessionTimeoutMs(6000).connectionTimeoutMs(3000)
                .retryPolicy(new ExponentialBackoffRetry(1000, 3)).build();
        this.latch = new LeaderLatch(curator, ELECTION_PATH, instanceId);
        this.latch.addListener(new LeaderLatchListener() {
            @Override public void isLeader() { log.info("instance={} role=LEADER", instanceId); }
            @Override public void notLeader() { log.info("instance={} role=FOLLOWER", instanceId); }
        });
        curator.getConnectionStateListenable().addListener((client, state) -> {
            connected = state == ConnectionState.CONNECTED || state == ConnectionState.RECONNECTED;
            if (state == ConnectionState.SUSPENDED || state == ConnectionState.LOST)
                log.warn("instance={} ZooKeeper state={} scan disabled", instanceId, state);
            else log.info("instance={} ZooKeeper state={}", instanceId, state);
        });
    }

    @PostConstruct
    public void start() throws Exception {
        curator.start();
        latch.start();
        log.info("instance={} election started; waiting for ZooKeeper", instanceId);
    }

    public boolean hasLeadership() {
        return connected && latch.hasLeadership() && curator.getZookeeperClient().isConnected();
    }

    public boolean connected() { return connected && curator.getZookeeperClient().isConnected(); }

    public String instanceId() { return instanceId; }

    @Override
    @PreDestroy
    public void close() throws Exception {
        if (!closed.compareAndSet(false,true)) return;
        connected=false;
        latch.close();
        curator.close();
    }
}
