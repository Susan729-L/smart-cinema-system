package cn.jjq.cinema.coordinator;

import cn.jjq.cinema.coordinator.support.TraceContext;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.server.ResponseStatusException;

@RestControllerAdvice
public class CoordinatorExceptionHandler {
    public record ApiError(int code,String message,String traceId) { }
    @ExceptionHandler(ResponseStatusException.class)
    ResponseEntity<ApiError> rejected(ResponseStatusException ex){
        int code=ex.getStatusCode().value();return ResponseEntity.status(code).body(new ApiError(code,"协调接口请求未获受理",TraceContext.current()));
    }
    @ExceptionHandler({org.springframework.http.converter.HttpMessageNotReadableException.class,
            org.springframework.web.method.annotation.MethodArgumentTypeMismatchException.class})
    ResponseEntity<ApiError> invalid(Exception ex){return ResponseEntity.badRequest().body(new ApiError(400,"请求参数不合法",TraceContext.current()));}
    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> failed(Exception ex){return ResponseEntity.internalServerError().body(new ApiError(500,"协调接口暂时不可用",TraceContext.current()));}
}
