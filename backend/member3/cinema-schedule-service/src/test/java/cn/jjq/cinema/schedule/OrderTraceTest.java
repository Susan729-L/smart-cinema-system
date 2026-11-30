package cn.jjq.cinema.schedule;
import org.junit.jupiter.api.Test;
import cn.jjq.cinema.schedule.integration.*;
import cn.jjq.cinema.schedule.support.TraceContext;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.junit.jupiter.api.Assertions.*;
class OrderTraceTest {
    @Test void actualHttpOrderClientPreservesCredentialAndTrace()throws Exception{
        String credential=UUID.randomUUID().toString();var trace=new AtomicReference<String>();var auth=new AtomicReference<String>();
        var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal/orders/showtimes/1/freeze",ex->{
            trace.set(ex.getRequestHeaders().getFirst("X-Trace-Id"));auth.set(ex.getRequestHeaders().getFirst("Authorization"));ex.getRequestBody().readAllBytes();
            byte[] body="{\"operationId\":\"trace-operation\",\"version\":2,\"mode\":\"MOCK\",\"status\":\"SUCCEEDED\",\"anomalies\":[]}".getBytes();ex.getResponseHeaders().set("Content-Type","application/json");ex.sendResponseHeaders(200,body.length);ex.getResponseBody().write(body);ex.close();
        });server.start();try{
            var client=new HttpOrderAdapter(new org.springframework.web.client.RestTemplate(),"http://127.0.0.1:"+server.getAddress().getPort(),"cinema-order-service",credential);
            try(var scope=TraceContext.incoming("order-trace")){assertTrue(client.exchange("freeze",1,new OrderContracts.Command("trace-operation",2,"test",List.of())).complete());}
            assertEquals("order-trace",trace.get());assertEquals("Bearer "+credential,auth.get());assertEquals("unassigned",TraceContext.current());
        }finally{server.stop(0);}
    }
}
