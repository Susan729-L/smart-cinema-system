package cn.jjq.cinema.coordinator;

import org.apache.curator.test.TestingServer;
import org.junit.jupiter.api.Test;

import java.util.concurrent.atomic.AtomicInteger;

import static org.junit.jupiter.api.Assertions.*;

class LeaderCoordinatorTest {
    private static void awaitOneLeader(LeaderCoordinator a, LeaderCoordinator b) throws Exception {
        long deadline = System.currentTimeMillis() + 10000;
        while (System.currentTimeMillis() < deadline) {
            if (a.hasLeadership() != b.hasLeadership()) return;
            Thread.sleep(100);
        }
        fail("exactly one leader was not elected in 10 seconds");
    }

    @Test
    void twoInstancesElectAndFailOverWithSingleActiveScan() throws Exception {
        try (TestingServer server = new TestingServer()) {
            LeaderCoordinator a = new LeaderCoordinator(server.getConnectString(), "test-A");
            LeaderCoordinator b = new LeaderCoordinator(server.getConnectString(), "test-B");
            try {
                a.start();
                b.start();
                awaitOneLeader(a, b);
                AtomicInteger callsA = new AtomicInteger();
                AtomicInteger callsB = new AtomicInteger();
                ReconciliationClient clientA = request -> { callsA.incrementAndGet(); return new ReconciliationClient.ReconcileResponse(0, 0, 0); };
                ReconciliationClient clientB = request -> { callsB.incrementAndGet(); return new ReconciliationClient.ReconcileResponse(0, 0, 0); };
                ReconciliationScheduler scanA = new ReconciliationScheduler(a, clientA, 1000, 100);
                ReconciliationScheduler scanB = new ReconciliationScheduler(b, clientB, 1000, 100);
                scanA.scan();
                scanB.scan();
                assertEquals(1, callsA.get() + callsB.get());

                LeaderCoordinator oldLeader = a.hasLeadership() ? a : b;
                LeaderCoordinator follower = a.hasLeadership() ? b : a;
                oldLeader.close();
                long deadline = System.currentTimeMillis() + 10000;
                while (!follower.hasLeadership() && System.currentTimeMillis() < deadline) Thread.sleep(100);
                assertTrue(follower.hasLeadership(), "follower should take over");
                (follower == a ? scanA : scanB).scan();
                assertEquals(2, callsA.get() + callsB.get());
            } finally {
                if (a.hasLeadership()) a.close();
                if (b.hasLeadership()) b.close();
            }
        }
    }

    @Test
    void dryRunDoesNotCallOrderService() {
        ReconciliationClient client = new OrderReconciliationClient(true, "");
        var response = client.reconcile(new ReconciliationClient.ReconcileRequest(100, "reconcile-demo-001"));
        assertEquals(0, response.scanned());
        assertEquals(0, response.repaired());
    }
}
