package cn.jjq.cinema.consumer;

import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.client.RestClientException;
import org.springframework.web.client.RestClientResponseException;

@RestControllerAdvice
public class ConsumerExceptionHandler {
    @ExceptionHandler(CallCircuit.Open.class)
    public ResponseEntity<ApiError> circuitOpen(CallCircuit.Open ex) {
        return ResponseEntity.status(503).header("X-Sentinel-Blocked","degrade")
                .body(new ApiError(503,"下游调用已熔断，稍后允许探测恢复"));
    }
    public record ApiError(int code, String message, String traceId) {
        public ApiError(int code,String message){this(code,message,cn.jjq.cinema.consumer.support.TraceContext.current());}
    }

    @ExceptionHandler(RestClientException.class)
    public ResponseEntity<ApiError> upstream(RestClientException ex) {
        if (ex instanceof RestClientResponseException response && response.getStatusCode().value() == 429)
            return ResponseEntity.status(429).body(new ApiError(429, "当前请求较多，请稍后重试"));
        return ResponseEntity.status(503).body(new ApiError(503, "排期服务暂时不可用，请稍后重试"));
    }

    // Spring Cloud LoadBalancer throws this when no service instance is available.
    @ExceptionHandler(IllegalStateException.class)
    public ResponseEntity<ApiError> unavailable(IllegalStateException ex) {
        return ResponseEntity.status(503).body(new ApiError(503, "排期服务暂时不可用，请稍后重试"));
    }
}
