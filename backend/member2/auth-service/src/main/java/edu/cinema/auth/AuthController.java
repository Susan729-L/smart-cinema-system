package edu.cinema.auth;

import edu.cinema.security.CinemaSecurityProperties;
import jakarta.validation.Valid;
import jakarta.validation.constraints.*;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.http.*;
import org.springframework.security.authentication.*;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.web.bind.annotation.*;
import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.util.*;

@RestController
@RequestMapping("/api/auth")
public class AuthController {
    private static final Logger log = LoggerFactory.getLogger(AuthController.class);
    public record Credentials(@NotBlank @Pattern(regexp="[A-Za-z0-9_]{3,32}") String username,
                              @NotBlank @Size(min=8,max=64) String password) {
        @Override public String toString() { return "Credentials[REDACTED]"; }
    }
    public record UserView(long id, String username, List<String> roles) { }
    public record LoginResponse(String accessToken, String tokenType, long expiresIn, UserView user) { }
    private final AuthenticationManager manager;
    private final UserRepository users;
    private final PasswordEncoder passwords;
    private final JwtEncoder encoder;
    private final CinemaSecurityProperties properties;
    public AuthController(AuthenticationManager manager, UserRepository users, PasswordEncoder passwords,
                          JwtEncoder encoder, CinemaSecurityProperties properties) {
        this.manager=manager; this.users=users; this.passwords=passwords; this.encoder=encoder; this.properties=properties;
    }
    @PostMapping("/register")
    public ResponseEntity<UserView> register(@Valid @RequestBody Credentials input) {
        validatePassword(input.password());
        try { users.create(input.username(), passwords.encode(input.password()), "USER"); }
        catch (DuplicateKeyException ex) { throw new AuthProblem(HttpStatus.CONFLICT, "USERNAME_EXISTS", "Username already exists"); }
        var account = users.find(input.username()).orElseThrow();
        log.info("registration_success userId={} role=USER", account.id());
        return ResponseEntity.status(201).cacheControl(CacheControl.noStore()).body(view(account));
    }
    @PostMapping("/login")
    public ResponseEntity<LoginResponse> login(@Valid @RequestBody Credentials input) {
        validatePassword(input.password());
        try { manager.authenticate(UsernamePasswordAuthenticationToken.unauthenticated(input.username(), input.password())); }
        catch (org.springframework.security.core.AuthenticationException ex) {
            log.warn("login_failed reason=bad_credentials");
            throw new BadCredentialsException("Invalid username or password");
        }
        var account = users.find(input.username()).orElseThrow();
        Instant now=Instant.now();
        JwtClaimsSet claims = JwtClaimsSet.builder().issuer(properties.issuer()).subject(Long.toString(account.id()))
                .audience(List.of(properties.audience())).issuedAt(now)
                .expiresAt(now.plusSeconds(properties.tokenTtlSeconds())).id(UUID.randomUUID().toString())
                .claim("username",account.username()).claim("roles",List.of(account.role())).build();
        String token=encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),claims)).getTokenValue();
        log.info("login_success userId={} role={}",account.id(),account.role());
        return ResponseEntity.ok().cacheControl(CacheControl.noStore())
                .body(new LoginResponse(token,"Bearer",properties.tokenTtlSeconds(),view(account)));
    }
    @GetMapping("/me")
    public ResponseEntity<UserView> me(@org.springframework.security.core.annotation.AuthenticationPrincipal Jwt jwt) {
        return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(new UserView(Long.parseLong(jwt.getSubject()),
                jwt.getClaimAsString("username"),jwt.getClaimAsStringList("roles")));
    }
    private static UserView view(UserRepository.Account a) { return new UserView(a.id(),a.username(),List.of(a.role())); }
    private static void validatePassword(String password) {
        if(password.getBytes(StandardCharsets.UTF_8).length>72)
            throw new AuthProblem(HttpStatus.BAD_REQUEST,"INVALID_INPUT","Password exceeds 72 UTF-8 bytes");
    }
}
