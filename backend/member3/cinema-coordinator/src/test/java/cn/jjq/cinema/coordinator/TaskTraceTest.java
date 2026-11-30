package cn.jjq.cinema.coordinator;
import org.junit.jupiter.api.Test;
import org.slf4j.MDC;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.CopyOnWriteArrayList;
import cn.jjq.cinema.coordinator.support.TraceContext;
import static org.junit.jupiter.api.Assertions.*;
import static org.mockito.Mockito.*;
class TaskTraceTest {
    @Test void compensationStartsIndependentTraceAndRestoresContext()throws Exception{
        var traces=new CopyOnWriteArrayList<String>();var credentials=new CopyOnWriteArrayList<String>();String scoped=UUID.randomUUID().toString();
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);server.createContext("/internal/",ex->{
            traces.add(ex.getRequestHeaders().getFirst("X-Trace-Id"));credentials.add(ex.getRequestHeaders().getFirst("Authorization"));
            byte[] body=(ex.getRequestURI().getPath().endsWith("pending")?"[\"trace-operation\"]":"{}").getBytes();ex.getResponseHeaders().set("Content-Type","application/json");ex.sendResponseHeaders(200,body.length);ex.getResponseBody().write(body);ex.close();
        });server.start();var leader=mock(LeaderCoordinator.class);when(leader.hasLeadership()).thenReturn(true);when(leader.instanceId()).thenReturn("trace-test");
        try{
            MDC.put("traceId","parent-context");MDC.put("operationId","parent-operation");
            var worker=new CancellationCompensator(leader,true,"http://127.0.0.1:"+server.getAddress().getPort(),"unused-legacy",scoped);worker.scan();worker.scan();
            assertEquals(6,traces.size());assertEquals(traces.get(0),traces.get(2));assertEquals(traces.get(3),traces.get(5));assertNotEquals(traces.get(0),traces.get(3));assertNotEquals("parent-context",traces.get(0));assertTrue(traces.stream().allMatch(TraceContext::valid));assertTrue(credentials.stream().allMatch(s->s.equals("Bearer "+scoped)));
            assertEquals("parent-context",MDC.get("traceId"));assertEquals("parent-operation",MDC.get("operationId"));
        }finally{MDC.clear();server.stop(0);}
    }
    @Test void failingTaskAlsoCleansItsContext(){var leader=mock(LeaderCoordinator.class);when(leader.hasLeadership()).thenReturn(true);new CancellationCompensator(leader,true,"http://127.0.0.1:1","").scan();assertNull(MDC.get("traceId"));assertNull(MDC.get("requestId"));}
}
