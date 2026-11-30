package cn.jjq.cinema.coordinator;
import org.junit.jupiter.api.Test;
import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import java.util.concurrent.atomic.*;
import static org.mockito.Mockito.*;
import static org.junit.jupiter.api.Assertions.*;
class CancellationCompensatorTest {
    @Test void onlyLeaderRetriesAndLeadershipLossStopsNewRequests()throws Exception{
        var leader=mock(LeaderCoordinator.class);AtomicBoolean owns=new AtomicBoolean(false);when(leader.hasLeadership()).thenAnswer(i->owns.get());when(leader.instanceId()).thenReturn("test-A");
        AtomicInteger posts=new AtomicInteger();var server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
        server.createContext("/internal/",exchange->{
            String path=exchange.getRequestURI().getPath();byte[] body=(path.endsWith("pending")?"[\"first-operation\",\"second-operation\"]":"{\"status\":\"PENDING\"}").getBytes();
            if(exchange.getRequestMethod().equals("POST")){posts.incrementAndGet();owns.set(false);}
            exchange.getResponseHeaders().set("Content-Type","application/json");exchange.sendResponseHeaders(200,body.length);exchange.getResponseBody().write(body);exchange.close();
        });server.start();
        try{
            var worker=new CancellationCompensator(leader,true,"http://127.0.0.1:"+server.getAddress().getPort(),"");worker.scan();assertEquals(0,posts.get());
            owns.set(true);worker.scan();assertEquals(1,posts.get());worker.scan();assertEquals(1,posts.get());
        }finally{server.stop(0);}
    }
}
