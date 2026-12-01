package edu.cinema.auth;

import com.fasterxml.jackson.databind.*;
import edu.cinema.security.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.context.annotation.Import;
import org.springframework.http.*;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.*;
import org.springframework.web.bind.annotation.*;
import java.time.Instant;
import java.util.*;
import java.util.concurrent.*;
import java.util.concurrent.atomic.AtomicReference;
import static org.assertj.core.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real HTTP security chain + real JDBC auth; business endpoints below are TEST FIXTURES only. */
@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import(SecurityIntegrationTest.BusinessFixture.class)
class SecurityIntegrationTest {
    @Autowired MockMvc mvc;
    @Autowired ObjectMapper json;
    @Autowired JdbcTemplate jdbc;
    @Autowired UserRepository users;
    @Autowired PasswordEncoder passwords;
    @Autowired JwtEncoder encoder;
    @Autowired BusinessFixture business;
    private String viewer, other, admin, checker;
    private long viewerId;
    @BeforeEach void prepare() throws Exception {
        jdbc.update("DELETE FROM cinema_user");
        String hash=passwords.encode("ValidPass123!");
        for(String[] a:new String[][]{{"viewer","USER"},{"otheruser","USER"},{"admin","ADMIN"},{"checker","CHECKER"}})
            users.create(a[0],hash,a[1]);
        viewerId=users.find("viewer").orElseThrow().id();
        viewer=token("viewer");other=token("otheruser");admin=token("admin");checker=token("checker");
        business.owner=viewerId;business.state.set("PENDING");
    }
    String token(String username) throws Exception {
        var result=mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json.writeValueAsString(Map.of("username",username,"password","ValidPass123!")))).andExpect(status().isOk()).andReturn();
        return json.readTree(result.getResponse().getContentAsString()).get("accessToken").asText();
    }
    @Test void loginAndCurrentUserUseRealSignedJwt() throws Exception {
        mvc.perform(get("/api/auth/me").header("Authorization","Bearer "+viewer))
                .andExpect(status().isOk()).andExpect(jsonPath("$.id").value(viewerId))
                .andExpect(jsonPath("$.roles[0]").value("USER")).andExpect(jsonPath("$.passwordHash").doesNotExist());
    }
    @Test void wrongAndUnknownCredentialsReturnSameError() throws Exception {
        for(String username:List.of("viewer","unknown"))
            mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                    .content(json.writeValueAsString(Map.of("username",username,"password","WrongPass123!"))))
                    .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.message").value("Invalid username or password"));
    }
    @Test void disabledAccountCannotLogin() throws Exception {
        jdbc.update("UPDATE cinema_user SET enabled=false WHERE username='viewer'");
        mvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"viewer\",\"password\":\"ValidPass123!\"}"))
                .andExpect(status().isUnauthorized());
    }
    @Test void registrationHashesPasswordAndCannotChooseRole() throws Exception {
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"newuser\",\"password\":\"NewPass123!\"}"))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.roles[0]").value("USER"));
        var saved=users.find("newuser").orElseThrow();
        assertThat(saved.passwordHash()).isNotEqualTo("NewPass123!");
        assertThat(passwords.matches("NewPass123!",saved.passwordHash())).isTrue();
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"hacker\",\"password\":\"NewPass123!\",\"role\":\"ADMIN\"}"))
                .andExpect(status().isBadRequest());
        mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON)
                .content("{\"username\":\"newuser\",\"password\":\"NewPass123!\"}"))
                .andExpect(status().isConflict());
    }
    @Test void invalidJsonAndPasswordAreRejected() throws Exception {
        for(String body:List.of("{", "{\"username\":\"ab\",\"password\":\"short\"}",
                json.writeValueAsString(Map.of("username","longpass","password","密".repeat(30)))))
            mvc.perform(post("/api/auth/register").contentType(MediaType.APPLICATION_JSON).content(body))
                    .andExpect(status().isBadRequest()).andExpect(jsonPath("$.code").value("INVALID_INPUT"));
    }
    @Test void anonymousCannotCreateOrder() throws Exception {
        mvc.perform(post("/api/orders").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .andExpect(status().isUnauthorized()).andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }
    @Test void publicReadDoesNotMakeWritesPublic() throws Exception {
        mvc.perform(get("/api/movies")).andExpect(status().isOk());
        mvc.perform(get("/api/showtimes/1/seats")).andExpect(status().isOk());
        mvc.perform(post("/api/movies").header("Authorization","Bearer "+viewer)).andExpect(status().isForbidden());
    }
    @Test void schedulePublicReadsAreOpenButWritesStayProtected() throws Exception {
        for(String path:List.of("/api/cinemas","/api/halls","/api/halls/1/seats","/api/showtimes/1")) {
            mvc.perform(get(path)).andExpect(status().isOk());
            mvc.perform(post(path).header("Authorization","Bearer "+viewer)).andExpect(status().isForbidden());
        }
    }
    @Test void internalPathsDenyAllWithoutExplicitTrustedBridge() throws Exception {
        for(String credential:List.of(viewer,admin,"opaque-service-value"))
            mvc.perform(get("/internal/showtimes/1").header("Authorization","Bearer "+credential))
                    .andExpect(status().isUnauthorized());
    }
    @Test void scheduleCorsAcceptsOperationVersionHeadersAndExposesCorrelation() throws Exception {
        mvc.perform(options("/api/admin/showtimes/1").header("Origin","http://localhost:5173")
                .header("Access-Control-Request-Method","PUT")
                .header("Access-Control-Request-Headers","X-Operation-Id,If-Match"))
                .andExpect(status().isOk()).andExpect(header().string("Access-Control-Expose-Headers",
                        org.hamcrest.Matchers.containsString("X-Operation-Id")));
    }
    @Test void rolesHaveSeparateBoundaries() throws Exception {
        mvc.perform(get("/api/statistics/dashboard").header("Authorization","Bearer "+viewer)).andExpect(status().isForbidden());
        mvc.perform(get("/api/statistics/dashboard").header("Authorization","Bearer "+admin)).andExpect(status().isOk());
        mvc.perform(post("/api/orders").header("Authorization","Bearer "+admin)).andExpect(status().isForbidden());
        mvc.perform(post("/api/orders").header("Authorization","Bearer "+checker)).andExpect(status().isForbidden());
        mvc.perform(post("/ticket-admin/api/checkin").header("Authorization","Bearer "+admin)).andExpect(status().isForbidden());
        mvc.perform(get("/actuator/prometheus").header("Authorization","Bearer "+admin)).andExpect(status().isForbidden());
    }
    @Test void orderListAllowsUserAndAdminButRejectsAnonymousAndChecker() throws Exception {
        mvc.perform(get("/api/orders")).andExpect(status().isUnauthorized());
        for (String token : List.of(viewer, admin))
            mvc.perform(get("/api/orders").param("limit", "20").param("offset", "0")
                    .header("Authorization", "Bearer " + token))
                    .andExpect(status().isOk()).andExpect(jsonPath("$[0].fixture").value(true));
        mvc.perform(get("/api/orders").header("Authorization", "Bearer " + checker))
                .andExpect(status().isForbidden());
        mvc.perform(put("/api/orders").header("Authorization", "Bearer " + admin))
                .andExpect(status().isForbidden());
    }
    @Test void ordersRequireRealOwnerAndAllowAdminReadOnly() throws Exception {
        mvc.perform(get("/api/orders/ORDER-1").header("Authorization","Bearer "+viewer)).andExpect(status().isOk());
        mvc.perform(get("/api/orders/ORDER-1").header("Authorization","Bearer "+other)).andExpect(status().isForbidden());
        mvc.perform(get("/api/orders/ORDER-1").header("Authorization","Bearer "+admin)).andExpect(status().isOk());
        for(String action:List.of("simulate-payment","cancel"))
            mvc.perform(post("/api/orders/ORDER-1/"+action).header("Authorization","Bearer "+other)).andExpect(status().isForbidden());
    }
    @Test void creationReadsUserFromPrincipalAndRequiresIdempotencyKey() throws Exception {
        mvc.perform(post("/api/orders").header("Authorization","Bearer "+viewer)).andExpect(status().isBadRequest());
        mvc.perform(post("/api/orders").header("Authorization","Bearer "+viewer).header("Idempotency-Key","test-key"))
                .andExpect(status().isOk()).andExpect(jsonPath("$.userId").value(viewerId));
    }
    @Test void malformedAndTamperedTokensAreRejected() throws Exception {
        mvc.perform(get("/api/auth/me").header("Authorization","Bearer nonsense")).andExpect(status().isUnauthorized());
        String[] parts=viewer.split("\\.");
        parts[1]=Base64.getUrlEncoder().withoutPadding().encodeToString("{\"sub\":\"1\",\"roles\":[\"ADMIN\"]}".getBytes(java.nio.charset.StandardCharsets.UTF_8));
        mvc.perform(get("/api/auth/me").header("Authorization","Bearer "+String.join(".",parts))).andExpect(status().isUnauthorized());
    }
    @ParameterizedTest
    @ValueSource(strings={"expired","issuer","audience","subject","missing-exp"})
    void invalidSignedClaimsAreRejected(String variant) throws Exception {
        var claims=JwtClaimsSet.builder().issuer(variant.equals("issuer")?"wrong":"cinema-test")
                .audience(List.of(variant.equals("audience")?"wrong":"cinema-main-api"))
                .subject(variant.equals("subject")?"bad":Long.toString(viewerId))
                .issuedAt(Instant.now().minusSeconds(1000)).claim("roles",List.of("USER"));
        if(!variant.equals("missing-exp")) claims.expiresAt(Instant.now().plusSeconds(variant.equals("expired")?-300:300));
        String jwt=encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),claims.build())).getTokenValue();
        mvc.perform(get("/api/auth/me").header("Authorization","Bearer "+jwt)).andExpect(status().isUnauthorized());
    }
    @Test void corsAllowsConfiguredOriginAndRejectsUnknownOrigin() throws Exception {
        mvc.perform(options("/api/orders").header("Origin","http://localhost:5173")
                .header("Access-Control-Request-Method","POST").header("Access-Control-Request-Headers","authorization,idempotency-key"))
                .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Origin","http://localhost:5173"));
        mvc.perform(options("/api/orders").header("Origin","https://untrusted.example").header("Access-Control-Request-Method","POST"))
                .andExpect(status().isForbidden());
    }
    @Test void healthOnlyPublicAndUnknownPathsDenied() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/actuator/env").header("Authorization","Bearer "+admin)).andExpect(status().isForbidden());
        mvc.perform(get("/api/future-feature").header("Authorization","Bearer "+admin)).andExpect(status().isForbidden());
    }
    @Test void fixturePaymentAndCancelRespectTerminalStates() throws Exception {
        mvc.perform(post("/api/orders/ORDER-1/simulate-payment").header("Authorization","Bearer "+viewer)).andExpect(status().isOk());
        mvc.perform(post("/api/orders/ORDER-1/cancel").header("Authorization","Bearer "+viewer)).andExpect(status().isConflict());
        mvc.perform(post("/api/orders/ORDER-1/simulate-payment").header("Authorization","Bearer "+viewer)).andExpect(status().isConflict());
        business.state.set("PENDING");
        mvc.perform(post("/api/orders/ORDER-1/cancel").header("Authorization","Bearer "+viewer)).andExpect(status().isOk());
        mvc.perform(post("/api/orders/ORDER-1/simulate-payment").header("Authorization","Bearer "+viewer)).andExpect(status().isConflict());
    }
    @Test void fixtureConcurrentPaymentAndCancelHasSingleWinner() throws Exception {
        var pool=Executors.newFixedThreadPool(2);
        try {
            CountDownLatch start=new CountDownLatch(1);
            List<Future<Integer>> results=new ArrayList<>();
            for(String action:List.of("simulate-payment","cancel")) results.add(pool.submit(() -> {
                start.await();
                return mvc.perform(post("/api/orders/ORDER-1/"+action).header("Authorization","Bearer "+viewer)).andReturn().getResponse().getStatus();
            }));
            start.countDown();
            assertThat(List.of(results.get(0).get(10,TimeUnit.SECONDS),results.get(1).get(10,TimeUnit.SECONDS)))
                    .containsExactlyInAnyOrder(200,409);
            assertThat(business.state.get()).isIn("PAID","CANCELLED");
        } finally { pool.shutdownNow(); }
    }

    @RestController
    static class BusinessFixture {
        volatile long owner;
        final AtomicReference<String> state=new AtomicReference<>("PENDING");
        @GetMapping({"/api/movies","/api/cinemas","/api/halls","/api/halls/{id}/seats","/api/showtimes/{id}","/api/showtimes/{id}/seats","/api/statistics/dashboard"})
        Map<String,Object> read() { return Map.of("fixture",true); }
        @GetMapping("/api/orders") List<Map<String,Object>> list() {
            // Fixture checks the HTTP role boundary only; real ownership filtering stays in member4.
            return List.of(Map.of("fixture", true));
        }
        @GetMapping("/api/orders/{orderNo}") Map<String,Object> order() {
            CurrentUser.requireOwnerOrAdmin(owner);return Map.of("status",state.get());
        }
        @PostMapping("/api/orders") ResponseEntity<?> create(@RequestHeader(value="Idempotency-Key",required=false) String key) {
            if(key==null||key.isBlank()) return ResponseEntity.badRequest().body(Map.of("code","MISSING_IDEMPOTENCY_KEY"));
            return ResponseEntity.ok(Map.of("userId",CurrentUser.id(),"fixture",true));
        }
        @PostMapping("/api/orders/{orderNo}/simulate-payment") ResponseEntity<?> pay() { return change("PAID"); }
        @PostMapping("/api/orders/{orderNo}/cancel") ResponseEntity<?> cancel() { return change("CANCELLED"); }
        private ResponseEntity<?> change(String target) {
            CurrentUser.requireOwner(owner);
            return state.compareAndSet("PENDING",target) ? ResponseEntity.ok(Map.of("status",target))
                    : ResponseEntity.status(409).body(Map.of("code","INVALID_ORDER_STATE"));
        }
    }
}
