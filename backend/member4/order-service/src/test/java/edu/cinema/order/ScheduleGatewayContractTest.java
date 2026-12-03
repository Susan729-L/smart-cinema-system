package edu.cinema.order;
import edu.cinema.order.infra.schedule.RestScheduleGateway;
import edu.cinema.order.config.InternalTokenProperties;
import edu.cinema.order.web.BizException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestClient;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.http.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import static org.assertj.core.api.Assertions.*;
class ScheduleGatewayContractTest {
    @Test void publicGateDoesNotSendOpaqueInternalTokenAndPreservesHidden404(){
        var builder=RestClient.builder();var server=MockRestServiceServer.bindTo(builder).build();
        var tokens=new InternalTokenProperties();tokens.setScheduleOrderBearerToken("test-internal-only");
        var client=new RestScheduleGateway(builder,new ObjectMapper(),tokens,"http://schedule");
        server.expect(requestTo("http://schedule/api/showtimes/1")).andExpect(headerDoesNotExist("Authorization"))
            .andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThatThrownBy(()->client.getPublicShowtime(1)).isInstanceOf(BizException.class)
            .extracting(e->((BizException)e).status()).isEqualTo(HttpStatus.NOT_FOUND);
        server.verify();
    }
    @Test void internalHistoryKeepsServiceIdentity(){
        var builder=RestClient.builder();var server=MockRestServiceServer.bindTo(builder).build();
        var tokens=new InternalTokenProperties();tokens.setScheduleOrderBearerToken("test-internal-only");
        var client=new RestScheduleGateway(builder,new ObjectMapper(),tokens,"http://schedule");
        server.expect(requestTo("http://schedule/internal/showtimes/1")).andExpect(header("Authorization","Bearer test-internal-only"))
            .andRespond(withStatus(HttpStatus.NOT_FOUND));
        assertThatThrownBy(()->client.getShowtime(1)).isInstanceOf(BizException.class);server.verify();
    }
}
