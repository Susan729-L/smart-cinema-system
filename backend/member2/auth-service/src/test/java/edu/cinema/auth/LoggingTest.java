package edu.cinema.auth;

import ch.qos.logback.classic.*;
import ch.qos.logback.classic.spi.ILoggingEvent;
import ch.qos.logback.core.read.ListAppender;
import edu.cinema.observability.TraceFilter;
import org.junit.jupiter.api.*;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.mock.web.*;
import static org.assertj.core.api.Assertions.*;

class LoggingTest {
    Logger logger;
    ListAppender<ILoggingEvent> appender;
    @BeforeEach void attach() {
        logger=(Logger) LoggerFactory.getLogger(TraceFilter.class);
        appender=new ListAppender<>();
        // Capture MDC before the filter clears it, just as a synchronous encoder does.
        appender=new ListAppender<>() {
            @Override protected void append(ILoggingEvent event) { event.prepareForDeferredProcessing();super.append(event); }
        };
        appender.start();logger.addAppender(appender);
    }
    @AfterEach void detach() { logger.detachAppender(appender);MDC.clear(); }
    @Test void traceAndOrderAreCorrelatedWithoutLoggingSecrets() throws Exception {
        var request=new MockHttpServletRequest("POST","/api/orders");
        request.addHeader("X-Trace-Id","test-trace_123");
        request.addHeader("Authorization","Bearer TOP_SECRET_TOKEN");
        request.setQueryString("password=TOP_SECRET_PASSWORD");
        request.setContent("{\"password\":\"TOP_SECRET_PASSWORD\"}".getBytes());
        var response=new MockHttpServletResponse();
        new TraceFilter().doFilter(request,response,(r,s)->MDC.put("orderId","ORDER-123"));
        assertThat(response.getHeader("X-Trace-Id")).isEqualTo("test-trace_123");
        var event=appender.list.get(0);
        assertThat(event.getMDCPropertyMap()).containsEntry("traceId","test-trace_123").containsEntry("orderId","ORDER-123");
        assertThat(event.getFormattedMessage()).doesNotContain("TOP_SECRET","password","Authorization");
        assertThat(MDC.getCopyOfContextMap()).isNullOrEmpty();
    }
    @Test void invalidTraceIsReplacedAndMdcRestoredOnFailure() {
        MDC.put("caller","outer");
        var request=new MockHttpServletRequest("GET","/api/movies");
        request.addHeader("X-Trace-Id","bad\ntrace");
        var response=new MockHttpServletResponse();
        assertThatThrownBy(()->new TraceFilter().doFilter(request,response,(r,s)->{throw new IllegalStateException("SECRET_MESSAGE");}))
                .isInstanceOf(IllegalStateException.class);
        assertThat(response.getHeader("X-Trace-Id")).matches("[a-f0-9-]{36}");
        assertThat(MDC.getCopyOfContextMap()).containsExactlyEntriesOf(java.util.Map.of("caller","outer"));
        assertThat(appender.list).allSatisfy(e->assertThat(e.getFormattedMessage()).doesNotContain("SECRET_MESSAGE"));
    }
    @Test void reusedThreadDoesNotLeakPreviousTrace() throws Exception {
        var filter=new TraceFilter();
        var first=new MockHttpServletRequest("GET","/api/movies");first.addHeader("X-Trace-Id","first-trace");
        filter.doFilter(first,new MockHttpServletResponse(),(r,s)->MDC.put("orderId","old-order"));
        var second=new MockHttpServletResponse();
        filter.doFilter(new MockHttpServletRequest("GET","/api/movies"),second,(r,s)->{});
        assertThat(second.getHeader("X-Trace-Id")).isNotEqualTo("first-trace");
        assertThat(appender.list.get(1).getMDCPropertyMap()).doesNotContainKey("orderId");
    }
}
