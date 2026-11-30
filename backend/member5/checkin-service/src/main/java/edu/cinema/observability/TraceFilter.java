package edu.cinema.observability;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;
import java.util.Map;
import java.util.UUID;

/**
 * 与成员2 cinema-observability 行为一致的链路过滤器（本地副本，避免依赖成员2的模块）。
 * 不记录 query string / body / Authorization / 密码。
 */
public final class TraceFilter extends OncePerRequestFilter {

    private static final Logger log = LoggerFactory.getLogger(TraceFilter.class);

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        Map<String, String> previous = MDC.getCopyOfContextMap();
        String trace = request.getHeader("X-Trace-Id");
        if (trace == null || !trace.matches("[A-Za-z0-9_-]{1,64}")) {
            trace = UUID.randomUUID().toString();
        }
        MDC.clear();
        MDC.put("traceId", trace);
        response.setHeader("X-Trace-Id", trace);
        long start = System.nanoTime();
        try {
            chain.doFilter(request, response);
        } catch (IOException | ServletException | RuntimeException ex) {
            log.error("request_failed method={} exceptionType={}", request.getMethod(), ex.getClass().getName());
            throw ex;
        } finally {
            log.info("http_request method={} status={} durationMs={}", request.getMethod(),
                    response.getStatus(), (System.nanoTime() - start) / 1_000_000);
            MDC.clear();
            if (previous != null) MDC.setContextMap(previous);
        }
    }
}
