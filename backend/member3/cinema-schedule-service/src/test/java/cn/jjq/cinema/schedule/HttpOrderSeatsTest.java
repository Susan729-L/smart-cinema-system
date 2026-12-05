package cn.jjq.cinema.schedule;
import cn.jjq.cinema.schedule.integration.HttpOrderAdapter;
import cn.jjq.cinema.schedule.api.ApiException;
import org.junit.jupiter.api.Test;
import org.springframework.web.client.RestTemplate;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.http.*;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import static org.assertj.core.api.Assertions.*;
class HttpOrderSeatsTest {
    @Test void mapsActualOccupancyAndSendsInternalIdentity(){
        var rest=new RestTemplate();var server=MockRestServiceServer.createServer(rest);
        var client=new HttpOrderAdapter(rest,"","cinema-order-service","test-only");
        server.expect(requestTo("http://cinema-order-service/internal/orders/showtimes/1/seats"))
                .andExpect(header("Authorization","Bearer test-only"))
                .andRespond(withSuccess("[{\"seatId\":3,\"showtimeSeatId\":81,\"seatCode\":\"1-1\",\"row\":1,\"number\":1,\"status\":\"SOLD\"}]",MediaType.APPLICATION_JSON));
        var seat=client.seatsForShowtime(1).get(0);assertThat(seat.seatId()).isEqualTo(3);
        assertThat(seat.seatCode()).isEqualTo("1-1");assertThat(seat.showtimeSeatId()).isEqualTo(81);assertThat(seat.status()).isEqualTo("SOLD");server.verify();
    }
    @Test void malformedIdsFailClosed(){
        var rest=new RestTemplate();var server=MockRestServiceServer.createServer(rest);
        var client=new HttpOrderAdapter(rest,"","order","test-only");
        server.expect(requestTo("http://order/internal/orders/showtimes/1/seats"))
                .andRespond(withSuccess("[{\"seatId\":3,\"seatCode\":\"1-1\",\"status\":\"AVAILABLE\"}]",MediaType.APPLICATION_JSON));
        assertThatThrownBy(()->client.seatsForShowtime(1)).isInstanceOf(ApiException.class)
                .extracting(e->((ApiException)e).status()).isEqualTo(HttpStatus.BAD_GATEWAY);
    }
    @Test void serviceIdentityFailureIsNotBrowserLoginFailure(){
        var rest=new RestTemplate();var server=MockRestServiceServer.createServer(rest);
        var client=new HttpOrderAdapter(rest,"","order","");
        server.expect(requestTo("http://order/internal/orders/showtimes/1/seats")).andRespond(withStatus(HttpStatus.UNAUTHORIZED));
        assertThatThrownBy(()->client.seatsForShowtime(1)).isInstanceOf(ApiException.class)
                .extracting(e->((ApiException)e).status()).isEqualTo(HttpStatus.SERVICE_UNAVAILABLE);
    }
}
