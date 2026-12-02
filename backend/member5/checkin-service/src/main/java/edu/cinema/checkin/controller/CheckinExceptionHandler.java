package edu.cinema.checkin.controller;

import org.apache.shiro.authc.AuthenticationException;
import org.apache.shiro.authz.AuthorizationException;
import org.slf4j.MDC;
import org.springframework.http.*;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.bind.MethodArgumentNotValidException;
import org.springframework.web.bind.MissingServletRequestParameterException;
import org.springframework.http.converter.HttpMessageNotReadableException;

@RestControllerAdvice
public class CheckinExceptionHandler {
    public record Error(String code, String message, String traceId) { }
    @ExceptionHandler(AuthenticationException.class)
    ResponseEntity<Error> authentication(AuthenticationException e) {
        return result(401, "UNAUTHORIZED", "Invalid account, password or check-in role");
    }
    @ExceptionHandler(AuthorizationException.class)
    ResponseEntity<Error> authorization(AuthorizationException e) {
        return result(403, "FORBIDDEN", "Check-in permission required");
    }
    @ExceptionHandler({MethodArgumentNotValidException.class, MissingServletRequestParameterException.class,
            HttpMessageNotReadableException.class})
    ResponseEntity<Error> invalid(Exception e) { return result(400,"INVALID_INPUT","Invalid request"); }
    private static ResponseEntity<Error> result(int status, String code, String message) {
        return ResponseEntity.status(status).cacheControl(CacheControl.noStore())
                .body(new Error(code, message, MDC.get("traceId")));
    }
}
