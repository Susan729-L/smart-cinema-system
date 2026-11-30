package edu.cinema.auth;

import edu.cinema.security.ApiError;
import org.slf4j.*;
import org.springframework.http.*;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.annotation.*;

@RestControllerAdvice
public class ApiExceptionHandler {
    private static final Logger log=LoggerFactory.getLogger(ApiExceptionHandler.class);
    @ExceptionHandler(AuthProblem.class)
    ResponseEntity<ApiError> problem(AuthProblem e) { return response(e.status,e.code,e.getMessage()); }
    @ExceptionHandler(AuthenticationException.class)
    ResponseEntity<ApiError> unauthenticated(AuthenticationException e) { return response(HttpStatus.UNAUTHORIZED,"UNAUTHORIZED","Invalid username or password"); }
    @ExceptionHandler(AccessDeniedException.class)
    ResponseEntity<ApiError> forbidden(AccessDeniedException e) { return response(HttpStatus.FORBIDDEN,"FORBIDDEN","Access denied"); }
    @ExceptionHandler({MethodArgumentNotValidException.class,HttpMessageNotReadableException.class})
    ResponseEntity<ApiError> invalid(Exception e) { return response(HttpStatus.BAD_REQUEST,"INVALID_INPUT","Invalid request body"); }
    @ExceptionHandler(Exception.class)
    ResponseEntity<ApiError> unexpected(Exception e) {
        // Preserve stack frames without logging possibly sensitive third-party exception messages.
        RuntimeException sanitized = new RuntimeException("Internal failure type="+e.getClass().getName());
        sanitized.setStackTrace(e.getStackTrace());
        log.error("unhandled_exception",sanitized);
        return response(HttpStatus.INTERNAL_SERVER_ERROR,"INTERNAL_ERROR","Internal server error");
    }
    private static ResponseEntity<ApiError> response(HttpStatus status,String code,String message) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore()).body(ApiError.of(code,message));
    }
}
