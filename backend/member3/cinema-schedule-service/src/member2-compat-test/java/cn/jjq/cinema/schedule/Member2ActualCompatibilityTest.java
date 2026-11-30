package cn.jjq.cinema.schedule;

import org.junit.jupiter.api.*;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.context.ApplicationContext;
import org.springframework.security.oauth2.jwt.*;
import org.springframework.security.oauth2.jose.jws.MacAlgorithm;
import com.nimbusds.jose.jwk.source.ImmutableSecret;
import java.time.Instant;
import java.util.*;
import org.slf4j.MDC;
import static org.junit.jupiter.api.Assertions.*;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Actual member3 app + member2 1.2.0 chain. No replacement of credential/role filters. */
@SpringBootTest(properties={"spring.datasource.url=jdbc:h2:mem:actualMember2V12;MODE=MySQL;DB_CLOSE_DELAY=-1",
    "cinema.security-mode=member2-compat","cinema.admin-development-enabled=false",
    "cinema.security.issuer=compat-test","cinema.security.audience=cinema-main-api","cinema.security.token-ttl-seconds=1800",
    "cinema.security.allowed-origins=http://localhost:5173"})
@AutoConfigureMockMvc
class Member2ActualCompatibilityTest {
    static final String SECRET=UUID.randomUUID().toString()+UUID.randomUUID(),
        ORDERS=UUID.randomUUID().toString(),CHECKIN=UUID.randomUUID().toString(),COORDINATOR=UUID.randomUUID().toString();
    @DynamicPropertySource static void properties(DynamicPropertyRegistry r){
        r.add("cinema.security.jwt-secret",()->SECRET);
        r.add("SCHEDULE_ORDER_BEARER_TOKEN",()->ORDERS);
        r.add("SCHEDULE_CHECKIN_BEARER_TOKEN",()->CHECKIN);
        r.add("SCHEDULE_COORDINATOR_BEARER_TOKEN",()->COORDINATOR);
        r.add("SCHEDULE_SERVICE_BEARER_TOKEN",()->"");
    }
    @Autowired MockMvc mvc; @Autowired ApplicationContext context;
    String jwt(String role){
        var encoder=new NimbusJwtEncoder(new ImmutableSecret<>(SECRET.getBytes(java.nio.charset.StandardCharsets.UTF_8)));
        var claims=JwtClaimsSet.builder().issuer("compat-test").audience(List.of("cinema-main-api")).subject("1").issuedAt(Instant.now()).expiresAt(Instant.now().plusSeconds(300)).claim("roles",List.of(role)).build();
        return encoder.encode(JwtEncoderParameters.from(JwsHeader.with(MacAlgorithm.HS256).build(),claims)).getTokenValue();
    }
    @Test void realAdminJwtWorksOnOriginalBoot329()throws Exception{
        assertEquals("3.2.9",org.springframework.boot.SpringBootVersion.getVersion());
        assertNotNull(context.getBean(edu.cinema.security.CinemaSecurityAutoConfiguration.class));
        mvc.perform(get("/api/admin/movies")).andExpect(status().isUnauthorized());
        mvc.perform(get("/api/admin/movies").header("Authorization","Bearer "+jwt("USER"))).andExpect(status().isForbidden());
        mvc.perform(get("/api/admin/movies").header("Authorization","Bearer "+jwt("ADMIN"))).andExpect(status().isOk());
        mvc.perform(get("/api/admin/movies").header("Authorization","Bearer invalid")).andExpect(status().isUnauthorized());
    }
    @Test void fourPreviouslyBlockedPublicFamiliesReachRealControllers()throws Exception{
        for(String path:List.of("/api/cinemas","/api/halls","/api/halls/1/seats"))
            mvc.perform(get(path)).andExpect(status().isOk());
        // No fixture showtime: business 404 proves security allowed the public request through.
        mvc.perform(get("/api/showtimes/999999")).andExpect(status().isNotFound());
        mvc.perform(post("/api/cinemas").header("Authorization","Bearer "+jwt("USER"))).andExpect(status().isForbidden());
    }
    @Test void operationVersionCorsNowPasses()throws Exception{
        mvc.perform(options("/api/admin/showtimes/1").header("Origin","http://localhost:5173")
            .header("Access-Control-Request-Method","PUT").header("Access-Control-Request-Headers","X-Operation-Id,If-Match"))
            .andExpect(status().isOk()).andExpect(header().string("Access-Control-Expose-Headers",org.hamcrest.Matchers.containsString("X-Operation-Id")));
    }
    @Test void userAndAdminJwtCannotActAsInternalServices()throws Exception{
        for(String role:List.of("USER","ADMIN"))
            mvc.perform(get("/internal/showtimes/1").header("Authorization","Bearer "+jwt(role))).andExpect(status().isUnauthorized());
        mvc.perform(get("/internal/cancellations/pending").header("Authorization","Bearer forged-token"))
            .andExpect(status().isUnauthorized());
        mvc.perform(get("/internal/cancellations/pending").header("member3.validatedInternalCaller","COORDINATOR"))
            .andExpect(status().isUnauthorized());
    }
    @Test void coordinatorScopedOpaqueCredentialReachesRealController()throws Exception{
        mvc.perform(get("/internal/cancellations/pending").header("Authorization","Bearer "+COORDINATOR)).andExpect(status().isOk());
        mvc.perform(get("/internal/showtimes/1").header("Authorization","Bearer "+COORDINATOR)).andExpect(status().isForbidden());
    }
    @Test void orderAndCheckinScopesCannotEscalate()throws Exception{
        mvc.perform(get("/internal/halls/1/seats").header("Authorization","Bearer "+ORDERS)).andExpect(status().isOk());
        mvc.perform(get("/internal/showtimes/999999").header("Authorization","Bearer "+CHECKIN)).andExpect(status().isNotFound());
        mvc.perform(get("/internal/halls/1/seats").header("Authorization","Bearer "+CHECKIN)).andExpect(status().isForbidden());
        for(String token:List.of(ORDERS,CHECKIN))
            mvc.perform(post("/internal/operations/operation-test-123/retry").header("Authorization","Bearer "+token))
                .andExpect(status().isForbidden());
    }
    @Test void opaqueServiceCredentialCannotBecomeMainBusinessAdmin()throws Exception{
        mvc.perform(get("/api/admin/movies").header("Authorization","Bearer "+COORDINATOR)).andExpect(status().isUnauthorized());
    }
    @Test void observabilityPreservesTraceAndDistinctErrorFormats()throws Exception{
        assertNotNull(context.getBean("cinemaTraceFilter"));assertNotNull(context.getBean("cinemaTracePropagation"));
        mvc.perform(get("/api/admin/movies").header("X-Trace-Id","actual-member2-trace"))
            .andExpect(status().isUnauthorized()).andExpect(header().string("X-Trace-Id","actual-member2-trace"))
            .andExpect(jsonPath("traceId").value("actual-member2-trace")).andExpect(jsonPath("code").value("UNAUTHORIZED"));
        mvc.perform(get("/internal/showtimes/1").header("Authorization","Bearer wrong").header("X-Trace-Id","internal-trace"))
            .andExpect(status().isUnauthorized()).andExpect(jsonPath("code").value(401));
        assertNull(MDC.get("traceId"));
    }
}
