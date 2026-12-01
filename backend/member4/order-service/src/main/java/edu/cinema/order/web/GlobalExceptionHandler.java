package edu.cinema.order.web;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.method.annotation.MethodArgumentTypeMismatchException;

/**
 * 统一错误体（成员2契约）：{code, message, traceId}。
 * 400 输入不合法 / 401 未登录 / 403 无权限 / 404 不存在 / 409 重复或状态冲突 / 500 内部异常。
 * 响应不返回堆栈；日志不打印密码、完整 token、Authorization。
 */
@RestControllerAdvice
public class GlobalExceptionHandler {

    private static final Logger log = LoggerFactory.getLogger(GlobalExceptionHandler.class);

    public record ApiError(String code, String message, String traceId) {
    }

    @ExceptionHandler(BizException.class)
    public ResponseEntity<ApiError> biz(BizException e) {
        log.info("biz_error code={} status={} message={}", e.code(), e.status(), e.getMessage());
        return ResponseEntity.status(e.status())
                .body(new ApiError(e.code(), e.getMessage(), traceId()));
    }

    @ExceptionHandler(MethodArgumentNotValidException.class)
    public ResponseEntity<ApiError> validation(MethodArgumentNotValidException e) {
        FieldError field = e.getBindingResult().getFieldError();
        String detail = field == null ? "invalid input" : field.getField() + " " + field.getDefaultMessage();
        return ResponseEntity.badRequest().body(new ApiError("INVALID_INPUT", detail, traceId()));
    }

    @ExceptionHandler(MethodArgumentTypeMismatchException.class)
    public ResponseEntity<ApiError> typeMismatch(MethodArgumentTypeMismatchException e) {
        return ResponseEntity.badRequest()
                .body(new ApiError("INVALID_INPUT", "invalid path parameter", traceId()));
    }

    /** 缺少必填请求头（如 Idempotency-Key）→ 400，而不是 500。 */
    @ExceptionHandler(org.springframework.web.bind.MissingRequestHeaderException.class)
    public ResponseEntity<ApiError> missingHeader(org.springframework.web.bind.MissingRequestHeaderException e) {
        String code = "Idempotency-Key".equals(e.getHeaderName())
                ? "IDEMPOTENCY_KEY_REQUIRED" : "MISSING_HEADER";
        return ResponseEntity.badRequest()
                .body(new ApiError(code, "required header missing: " + e.getHeaderName(), traceId()));
    }

    @ExceptionHandler(Exception.class)
    public ResponseEntity<ApiError> unexpected(Exception e) {
        log.error("internal_error {}", e.getMessage(), e);
        return ResponseEntity.status(HttpStatus.INTERNAL_SERVER_ERROR)
                .body(new ApiError("INTERNAL_ERROR", "internal server error", traceId()));
    }

    private static String traceId() {
        String traceId = MDC.get("traceId");
        return traceId == null ? InternalTokenPropertiesShim.newTraceId() : traceId;
    }

    private static final class InternalTokenPropertiesShim {
        static String newTraceId() {
            return java.util.UUID.randomUUID().toString().substring(0, 8);
        }
    }
}
