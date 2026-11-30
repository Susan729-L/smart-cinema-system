package edu.cinema.observability;

import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.boot.web.client.RestClientCustomizer;
import org.slf4j.MDC;

@AutoConfiguration
public class ObservabilityAutoConfiguration {
    @Bean
    RestClientCustomizer cinemaTracePropagation() {
        return builder -> builder.requestInterceptor((request, body, execution) -> {
            String trace = MDC.get("traceId");
            if (trace != null) request.getHeaders().set("X-Trace-Id", trace);
            return execution.execute(request, body);
        });
    }
    @Bean
    FilterRegistrationBean<TraceFilter> cinemaTraceFilter() {
        FilterRegistrationBean<TraceFilter> bean = new FilterRegistrationBean<>(new TraceFilter());
        bean.setOrder(Ordered.HIGHEST_PRECEDENCE);
        bean.addUrlPatterns("/*");
        return bean;
    }
}
