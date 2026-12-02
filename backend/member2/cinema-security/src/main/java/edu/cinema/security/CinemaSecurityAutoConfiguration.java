package edu.cinema.security;

import com.fasterxml.jackson.databind.ObjectMapper;
import jakarta.servlet.http.HttpServletResponse;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpMethod;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.config.annotation.web.builders.HttpSecurity;
import org.springframework.security.config.http.SessionCreationPolicy;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.core.*;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationConverter;
import org.springframework.security.oauth2.server.resource.authentication.JwtGrantedAuthoritiesConverter;
import org.springframework.security.web.SecurityFilterChain;
import org.springframework.web.cors.*;
import javax.crypto.spec.SecretKeySpec;
import java.nio.charset.StandardCharsets;
import java.util.List;

/** Main business application only. Never add this dependency to the Shiro ticket service. */
@AutoConfiguration(before = org.springframework.boot.autoconfigure.security.servlet.SecurityAutoConfiguration.class)
@ConditionalOnWebApplication(type = ConditionalOnWebApplication.Type.SERVLET)
@EnableMethodSecurity
@EnableConfigurationProperties(CinemaSecurityProperties.class)
public class CinemaSecurityAutoConfiguration {
    @Bean
    @Order(0)
    SecurityFilterChain cinemaInternalServiceChain(HttpSecurity http, ObjectMapper mapper,
            ObjectProvider<InternalServiceAccess> access) throws Exception {
        // Opaque service credentials were validated by the owning service's earlier filter.
        // This chain intentionally has no JWT/Bearer-token parser and does not authenticate users.
        http.securityMatcher("/internal", "/internal/**")
            .csrf(c -> c.disable()).cors(c -> c.disable())
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .requestCache(c -> c.disable()).formLogin(c -> c.disable()).httpBasic(c -> c.disable())
            .authorizeHttpRequests(a -> a.anyRequest().access((authentication, context) -> {
                InternalServiceAccess bridge = access.getIfAvailable();
                return new org.springframework.security.authorization.AuthorizationDecision(
                        bridge != null && bridge.isAuthorized(context.getRequest()));
            }))
            .exceptionHandling(e -> e
                .authenticationEntryPoint((r,s,ex) -> error(mapper,s,401,"UNAUTHORIZED","Validated service identity required"))
                .accessDeniedHandler((r,s,ex) -> error(mapper,s,403,"FORBIDDEN","Service access denied")));
        return http.build();
    }
    @Bean
    PasswordEncoder cinemaPasswordEncoder() { return new BCryptPasswordEncoder(12); }

    @Bean
    JwtDecoder cinemaJwtDecoder(CinemaSecurityProperties p) {
        NimbusJwtDecoder decoder = NimbusJwtDecoder.withSecretKey(
                new SecretKeySpec(p.jwtSecret().getBytes(StandardCharsets.UTF_8), "HmacSHA256"))
                .macAlgorithm(MacAlgorithm.HS256).build();
        OAuth2TokenValidator<Jwt> audience = jwt -> jwt.getAudience().contains(p.audience())
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Invalid audience", null));
        OAuth2TokenValidator<Jwt> subject = jwt -> jwt.getSubject() != null && jwt.getSubject().matches("[1-9][0-9]{0,17}")
                && jwt.getExpiresAt() != null
                ? OAuth2TokenValidatorResult.success()
                : OAuth2TokenValidatorResult.failure(new OAuth2Error("invalid_token", "Invalid subject or expiration", null));
        decoder.setJwtValidator(new DelegatingOAuth2TokenValidator<>(
                JwtValidators.createDefaultWithIssuer(p.issuer()), audience, subject));
        return decoder;
    }

    @Bean
    @Order(1)
    SecurityFilterChain cinemaSecurityFilterChain(HttpSecurity http, ObjectMapper mapper,
                                                 CinemaSecurityProperties p) throws Exception {
        JwtGrantedAuthoritiesConverter roles = new JwtGrantedAuthoritiesConverter();
        roles.setAuthoritiesClaimName("roles");
        roles.setAuthorityPrefix("ROLE_");
        JwtAuthenticationConverter converter = new JwtAuthenticationConverter();
        converter.setJwtGrantedAuthoritiesConverter(roles);
        http.csrf(c -> c.disable()) // Only explicit Bearer headers, no authentication cookies.
            .cors(c -> c.configurationSource(cors(p)))
            .sessionManagement(s -> s.sessionCreationPolicy(SessionCreationPolicy.STATELESS))
            .requestCache(c -> c.disable())
            .formLogin(c -> c.disable()).httpBasic(c -> c.disable())
            .authorizeHttpRequests(a -> a
                .requestMatchers(HttpMethod.POST, "/api/auth/login", "/api/auth/register").permitAll()
                .requestMatchers(HttpMethod.GET, "/api/movies", "/api/movies/*", "/api/cinemas", "/api/halls", "/api/halls/*/seats", "/api/showtimes", "/api/showtimes/*", "/api/showtimes/*/seats", "/actuator/health", "/actuator/health/**").permitAll()
                .requestMatchers("/ticket-admin/**", "/actuator/**").denyAll()
                .requestMatchers("/api/admin/**", "/api/statistics/**").hasRole("ADMIN")
                .requestMatchers(HttpMethod.POST, "/api/orders", "/api/orders/*/simulate-payment", "/api/orders/*/cancel").hasRole("USER")
                .requestMatchers(HttpMethod.GET, "/api/orders", "/api/orders/*", "/api/search/orders").hasAnyRole("USER", "ADMIN")
                .requestMatchers(HttpMethod.GET, "/api/auth/me").authenticated()
                .anyRequest().denyAll())
            .exceptionHandling(e -> e
                .authenticationEntryPoint((r, s, ex) -> {
                    s.setHeader("WWW-Authenticate", "Bearer");
                    error(mapper, s, 401, "UNAUTHORIZED", "Login required or token invalid");
                })
                .accessDeniedHandler((r, s, ex) -> error(mapper, s, 403, "FORBIDDEN", "Access denied")))
            .oauth2ResourceServer(o -> o.jwt(j -> j.jwtAuthenticationConverter(converter))
                .authenticationEntryPoint((r, s, ex) -> {
                    s.setHeader("WWW-Authenticate", "Bearer");
                    error(mapper, s, 401, "UNAUTHORIZED", "Login required or token invalid");
                }));
        return http.build();
    }
    private static void error(ObjectMapper mapper, HttpServletResponse response, int status,
                              String code, String message) throws java.io.IOException {
        response.setStatus(status);
        response.setContentType("application/json;charset=UTF-8");
        mapper.writeValue(response.getOutputStream(), ApiError.of(code, message));
    }
    private static CorsConfigurationSource cors(CinemaSecurityProperties p) {
        CorsConfiguration c = new CorsConfiguration();
        c.setAllowedOrigins(p.allowedOrigins() == null ? List.of() : p.allowedOrigins());
        c.setAllowedMethods(List.of("GET", "POST", "PUT", "PATCH", "DELETE", "OPTIONS"));
        c.setAllowedHeaders(List.of("Authorization", "Content-Type", "Idempotency-Key", "X-Trace-Id", "X-Operation-Id", "If-Match"));
        c.setExposedHeaders(List.of("X-Trace-Id", "X-Operation-Id", "X-Schedule-Instance"));
        c.setAllowCredentials(false);
        UrlBasedCorsConfigurationSource source = new UrlBasedCorsConfigurationSource();
        source.registerCorsConfiguration("/**", c);
        return source;
    }
}
