package edu.cinema.checkin.service;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.cinema.checkin.messaging.CheckinIndexListener;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.amqp.core.*;
import org.slf4j.MDC;
import java.nio.charset.StandardCharsets;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;
import org.springframework.boot.web.client.RestTemplateBuilder;
import org.springframework.test.web.client.MockRestServiceServer;
import org.springframework.web.client.RestTemplate;
import static org.springframework.test.web.client.match.MockRestRequestMatchers.*;
import static org.springframework.test.web.client.response.MockRestResponseCreators.*;
import org.springframework.http.*;

class SearchCompatibilityTest {
    private Message event(String type,String payload) {
        var props=new MessageProperties();props.setHeader("traceId","search-test-trace");
        return new Message(("{\"eventType\":\""+type+"\",\"aggregateId\":\"O123\",\"payload\":"+payload+"}").getBytes(StandardCharsets.UTF_8),props);
    }
    @ParameterizedTest
    @ValueSource(strings={"OrderCreated","OrderPaid","OrderCancelled","ORDER_CREATED","ORDER_PAID","ORDER_CANCELLED","OrderRefunded","ORDER_REFUNDED"})
    void actualAndLegacyOrderEventsUseStableBusinessId(String type) {
        var search=mock(SearchService.class);var listener=new CheckinIndexListener(search,new ObjectMapper());
        MDC.put("outer","original");
        try {
            doAnswer(invocation->{assertThat(MDC.get("traceId")).isEqualTo("search-test-trace");return null;})
                    .when(search).indexOrder(anyString(),anyString());
            listener.consume(event(type,"{\"orderNo\":\"O123\",\"userId\":7}"));
            verify(search).indexOrder(eq("order-O123"),contains("\"userId\":7"));
            assertThat(MDC.getCopyOfContextMap()).containsExactlyEntriesOf(java.util.Map.of("outer","original"));
        } finally { MDC.clear(); }
    }
    @Test void timeoutEventsDoNotOverwriteOrderHistory() {
        var search=mock(SearchService.class);new CheckinIndexListener(search,new ObjectMapper())
                .consume(event("OrderTimeoutCheck","{\"orderNo\":\"O123\"}"));
        verifyNoInteractions(search);
    }
    @Test void indexFailureEscapesConsumerAndRestoresMdc() {
        var search=mock(SearchService.class);doThrow(new IllegalStateException("unavailable")).when(search).indexOrder(anyString(),anyString());
        var listener=new CheckinIndexListener(search,new ObjectMapper());
        assertThatThrownBy(()->listener.consume(event("OrderPaid","{\"orderNo\":\"O123\"}"))).isInstanceOf(IllegalStateException.class);
        assertThat(MDC.getCopyOfContextMap()).isNullOrEmpty();
    }
    @Test void realRestIndexWriteFailureIsNotSwallowed() {
        RestTemplate rest=new RestTemplate();var server=MockRestServiceServer.bindTo(rest).build();
        RestTemplateBuilder builder=mock(RestTemplateBuilder.class);when(builder.build()).thenReturn(rest);
        var search=new SearchService(builder,new ObjectMapper(),"http://es","checkin","orders");
        server.expect(requestTo("http://es/orders/_doc/order-O123")).andExpect(method(HttpMethod.PUT)).andRespond(withServerError());
        assertThatThrownBy(()->search.indexOrder("order-O123","{}")).isInstanceOf(IllegalStateException.class);
        server.verify();
    }
    @Test void readFailureStillReturnsExplicitLaggingFallback() {
        RestTemplate rest=new RestTemplate();var server=MockRestServiceServer.bindTo(rest).build();
        RestTemplateBuilder builder=mock(RestTemplateBuilder.class);when(builder.build()).thenReturn(rest);
        var search=new SearchService(builder,new ObjectMapper(),"http://es","checkin","orders");
        server.expect(requestTo("http://es/checkin,orders/_search")).andRespond(withServerError());
        var result=search.search(new edu.cinema.checkin.dto.SearchQuery(null,null,null,null,null));
        assertThat(result.indexMayLag()).isTrue();assertThat(result.hits()).isEmpty();server.verify();
    }
    @Test void malformedRecognizedEventCannotCreateEmptyBusinessId() {
        var search=mock(SearchService.class);var listener=new CheckinIndexListener(search,new ObjectMapper());
        assertThatThrownBy(()->listener.consume(event("TICKET_CHECKED_IN","{}"))).isInstanceOf(IllegalStateException.class);
        verifyNoInteractions(search);
    }

    @Test void refundIndexUsesAnAtomicBusinessStateGuard() {
        RestTemplate rest=new RestTemplate();var server=MockRestServiceServer.bindTo(rest).build();
        RestTemplateBuilder builder=mock(RestTemplateBuilder.class);when(builder.build()).thenReturn(rest);
        var search=new SearchService(builder,new ObjectMapper(),"http://es","checkin","orders");
        server.expect(requestTo("http://es/orders/_update/order-O123?retry_on_conflict=3"))
            .andExpect(method(HttpMethod.POST))
            .andExpect(content().string(org.hamcrest.Matchers.containsString("ctx.op = 'none'")))
            .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath("$.script.params.doc.stateVersion").value(3))
            .andExpect(org.springframework.test.web.client.match.MockRestRequestMatchers.jsonPath("$.scripted_upsert").value(true))
            .andRespond(withSuccess("{}",MediaType.APPLICATION_JSON));
        search.indexOrder("order-O123","{\"orderNo\":\"O123\",\"status\":\"REFUNDED\",\"stateVersion\":3}");server.verify();
    }
}
