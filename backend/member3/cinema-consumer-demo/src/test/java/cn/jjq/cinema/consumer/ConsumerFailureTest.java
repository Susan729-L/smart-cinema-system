package cn.jjq.cinema.consumer;

import org.junit.jupiter.api.Test;
import org.springframework.cloud.client.discovery.DiscoveryClient;
import org.springframework.http.HttpStatus;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.test.web.servlet.setup.MockMvcBuilders;
import org.springframework.web.client.RestTemplate;

import static org.mockito.Mockito.mock;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.requestTo;
import static org.springframework.test.web.client.response.MockRestResponseCreators.withStatus;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

class ConsumerFailureTest {
    @Test
    void rateLimitAndUnavailableHaveStableJsonResponses() throws Exception {
        RestTemplate client = new RestTemplate();
        MockRestServiceServer upstream = MockRestServiceServer.bindTo(client).build();
        upstream.expect(requestTo("http://cinema-schedule-service/api/showtimes"))
                .andRespond(withStatus(HttpStatus.TOO_MANY_REQUESTS));
        upstream.expect(requestTo("http://cinema-schedule-service/api/showtimes"))
                .andRespond(withStatus(HttpStatus.SERVICE_UNAVAILABLE));
        var mvc = MockMvcBuilders.standaloneSetup(new DiscoveryDemoController(mock(DiscoveryClient.class), client))
                .setControllerAdvice(new ConsumerExceptionHandler()).build();
        mvc.perform(get("/demo/showtimes")).andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value(429));
        mvc.perform(get("/demo/showtimes")).andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.code").value(503));
        upstream.verify();
    }
}
