package edu.cinema.security;

import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.validation.annotation.Validated;
import jakarta.validation.constraints.*;
import java.util.List;

@Validated
@ConfigurationProperties("cinema.security")
public record CinemaSecurityProperties(
        @NotBlank @Size(min = 32) String jwtSecret,
        @NotBlank String issuer,
        @NotBlank String audience,
        @Min(60) @Max(86400) long tokenTtlSeconds,
        List<String> allowedOrigins) { }
