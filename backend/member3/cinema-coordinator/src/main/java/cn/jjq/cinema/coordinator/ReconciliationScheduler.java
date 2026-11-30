package cn.jjq.cinema.coordinator;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

import java.util.concurrent.atomic.AtomicBoolean;

@Component
@org.springframework.context.annotation.Profile("!mock-orders")
public class ReconciliationScheduler {
    private static final Logger log = LoggerFactory.getLogger(ReconciliationScheduler.class);
    private final LeaderCoordinator leader;
    private final ReconciliationClient client;
    private final long intervalMs;
    private final int batchSize;
    private final AtomicBoolean running = new AtomicBoolean();
    private volatile String lastSuccessfulRequestId;

    public ReconciliationScheduler(LeaderCoordinator leader, ReconciliationClient client,
                                   @Value("${cinema.coordinator.interval-ms:30000}") long intervalMs,
                                   @Value("${cinema.coordinator.batch-size:100}") int batchSize) {
        if (intervalMs < 1000 || batchSize < 1) throw new IllegalArgumentException("invalid reconcile interval/batch size");
        this.leader = leader;
        this.client = client;
        this.intervalMs = intervalMs;
        this.batchSize = batchSize;
    }

    @Scheduled(fixedDelayString = "${cinema.coordinator.interval-ms:30000}")
    public void scan() {
        if (!leader.hasLeadership()) {
            log.info("instance={} role=FOLLOWER scan=skipped", leader.instanceId());
            return;
        }
        if (!running.compareAndSet(false, true)) return;
        String requestId = "reconcile-" + (System.currentTimeMillis() / intervalMs);
        try (var trace=cn.jjq.cinema.coordinator.support.TraceContext.task(requestId)) {
            if (requestId.equals(lastSuccessfulRequestId)) return;
            for (int attempt = 1; attempt <= 3; attempt++) {
                if (!leader.hasLeadership()) {
                    log.warn("instance={} leadership lost; requestId={} retry stopped", leader.instanceId(), requestId);
                    return;
                }
                try {
                    ReconciliationClient.ReconcileResponse response = client.reconcile(
                            new ReconciliationClient.ReconcileRequest(batchSize, requestId));
                    log.info("instance={} role=LEADER requestId={} scanned={} repaired={} skipped={}",
                            leader.instanceId(), requestId, response.scanned(), response.repaired(), response.skipped());
                    if (leader.hasLeadership()) lastSuccessfulRequestId = requestId;
                    else log.warn("instance={} leadership lost during requestId={}; order service idempotency required",
                            leader.instanceId(), requestId);
                    return;
                } catch (Exception ex) {
                    log.error("instance={} requestId={} attempt={} failedType={}", leader.instanceId(), requestId, attempt, ex.getClass().getSimpleName());
                    if (attempt < 3) {
                        try { Thread.sleep(500); }
                        catch (InterruptedException interrupted) { Thread.currentThread().interrupt(); return; }
                    }
                }
            }
        } finally {
            running.set(false);
        }
    }

    public String lastSuccessfulRequestId() { return lastSuccessfulRequestId; }
}
