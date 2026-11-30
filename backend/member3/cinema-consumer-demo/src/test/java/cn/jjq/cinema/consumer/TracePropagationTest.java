package cn.jjq.cinema.consumer;
import org.junit.jupiter.api.Test;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.http.MediaType;
import cn.jjq.cinema.consumer.support.TraceContext;
import org.slf4j.MDC;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
class TracePropagationTest {
    @Test void actualConsumerClientPropagatesIncomingTrace(){
        var client=new DiscoveryDemoController.ClientConfiguration().serviceClient();var server=MockRestServiceServer.bindTo(client).build();
        server.expect(requestTo("http://cinema-schedule-service/api/showtimes")).andExpect(header("X-Trace-Id","consumer-trace" )).andRespond(withSuccess("[]",MediaType.APPLICATION_JSON));
        try(var scope=TraceContext.incoming("consumer-trace")){assertEquals("[]",client.getForObject("http://cinema-schedule-service/api/showtimes",String.class));}server.verify();assertNull(MDC.get("traceId"));
    }
}
