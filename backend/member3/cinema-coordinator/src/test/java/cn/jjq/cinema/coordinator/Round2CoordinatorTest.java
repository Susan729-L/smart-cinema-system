package cn.jjq.cinema.coordinator;

import org.junit.jupiter.api.Test;
import org.apache.curator.test.TestingServer;
import com.sun.net.httpserver.HttpServer;
import com.fasterxml.jackson.databind.ObjectMapper;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.*;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;

class Round2CoordinatorTest {
    @Test void actualHttpMockRepairsAreComputedAndIdempotent() throws Exception {
        var simulator=new MockOrderController();
        var mapper=new ObjectMapper();
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal/orders/reconcile",exchange->{
            var request=mapper.readValue(exchange.getRequestBody(),ReconciliationClient.ReconcileRequest.class);
            var result=simulator.reconcile(request,"http-test","");
            byte[] body=mapper.writeValueAsBytes(result);
            exchange.getResponseHeaders().set("Content-Type","application/json");
            exchange.sendResponseHeaders(200,body.length);exchange.getResponseBody().write(body);exchange.close();
        });server.start();
        try {
            var client=new OrderReconciliationClient(false,"http://127.0.0.1:"+server.getAddress().getPort()+"/internal/orders/reconcile");
            var request=new ReconciliationClient.ReconcileRequest(100,"idempotent-http");
            var first=client.reconcile(request);
            assertEquals(4,first.scanned());assertEquals(3,first.repaired());assertEquals(1,first.skipped());
            assertEquals(first,client.reconcile(request));
            assertEquals(3,simulator.state().get("repairEffects"));
            assertEquals(0,client.reconcile(new ReconciliationClient.ReconcileRequest(100,"new-window")).repaired());
        } finally {server.stop(0);}
    }

    @Test void lostLeadershipStopsRetryAfterInFlightFailure() {
        var leader=mock(LeaderCoordinator.class); AtomicBoolean owns=new AtomicBoolean(true);
        when(leader.hasLeadership()).thenAnswer(i->owns.get());when(leader.instanceId()).thenReturn("test");
        AtomicInteger calls=new AtomicInteger();
        ReconciliationClient client=request->{calls.incrementAndGet();owns.set(false);throw new IllegalStateException("in flight failed");};
        var scheduler=new ReconciliationScheduler(leader,client,1000,100);
        scheduler.scan();scheduler.scan();
        assertEquals(1,calls.get());assertNull(scheduler.lastSuccessfulRequestId());
    }

    @Test void zooKeeperOutageDisablesScansAndRecoveryReelects() throws Exception {
        try(var server=new TestingServer();var leader=new LeaderCoordinator(server.getConnectString(),"outage-test")) {
            leader.start(); await(leader::hasLeadership,15000);
            AtomicInteger calls=new AtomicInteger();
            var scheduler=new ReconciliationScheduler(leader,request->{calls.incrementAndGet();return new ReconciliationClient.ReconcileResponse(0,0,0);},1000,100);
            scheduler.scan();assertEquals(1,calls.get());
            server.stop();await(()->!leader.connected(),15000);
            scheduler.scan();assertEquals(1,calls.get());assertFalse(leader.hasLeadership());
            server.restart();await(leader::hasLeadership,20000);
            Thread.sleep(1100);scheduler.scan();assertEquals(2,calls.get());
        }
    }
    private static void await(java.util.function.BooleanSupplier condition,long timeout) throws Exception {
        long end=System.currentTimeMillis()+timeout;
        while(!condition.getAsBoolean() && System.currentTimeMillis()<end)Thread.sleep(100);
        assertTrue(condition.getAsBoolean());
    }
}
