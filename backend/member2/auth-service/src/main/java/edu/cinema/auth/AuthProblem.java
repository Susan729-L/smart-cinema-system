package edu.cinema.auth;
import org.springframework.http.HttpStatus;
public class AuthProblem extends RuntimeException {
    final HttpStatus status;
    final String code;
    public AuthProblem(HttpStatus status, String code, String message) { super(message); this.status=status; this.code=code; }
}
