package edu.cinema.security;

import org.slf4j.MDC;
public record ApiError(String code, String message, String traceId) {
    public static ApiError of(String code, String message) {
        return new ApiError(code, message, MDC.get("traceId"));
    }
}
