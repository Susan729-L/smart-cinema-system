package edu.cinema.auth;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.hamcrest.Matchers.containsString;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

/** Real security chain with the frontend's configured 8088 origins; no production allowlist expansion. */
@SpringBootTest(properties = {
        "cinema.security.allowed-origins[0]=http://127.0.0.1:8088",
        "cinema.security.allowed-origins[1]=http://localhost:8088"
})
@AutoConfigureMockMvc
@ActiveProfiles("test")
class FrontendOriginCompatibilityTest {
    @Autowired MockMvc mvc;

    @ParameterizedTest
    @ValueSource(strings = {"http://127.0.0.1:8088", "http://localhost:8088"})
    void exactConfiguredFrontendOriginsCanPreflightLoginAndReadUnauthorizedIdentity(String origin) throws Exception {
        mvc.perform(options("/api/auth/login").header("Origin", origin)
                        .header("Access-Control-Request-Method", "POST")
                        .header("Access-Control-Request-Headers", "content-type,authorization,x-trace-id"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Origin", origin))
                .andExpect(header().doesNotExist("Access-Control-Allow-Credentials"));
        // CORS permission must not silently authenticate an anonymous user.
        mvc.perform(get("/api/auth/me").header("Origin", origin))
                .andExpect(status().isUnauthorized())
                .andExpect(header().string("Access-Control-Allow-Origin", origin))
                .andExpect(jsonPath("$.code").value("UNAUTHORIZED"));
    }

    @ParameterizedTest
    @ValueSource(strings = {"http://127.0.0.1:8089", "https://localhost:8088", "http://localhost.attacker.example:8088"})
    void differentPortSchemeOrHostIsNotImplicitlyAllowed(String origin) throws Exception {
        mvc.perform(options("/api/auth/login").header("Origin", origin)
                        .header("Access-Control-Request-Method", "POST"))
                .andExpect(status().isForbidden())
                .andExpect(header().doesNotExist("Access-Control-Allow-Origin"));
    }

    @Test
    void frontendCanSendOperationVersionHeadersAndReadResponseCorrelation() throws Exception {
        mvc.perform(options("/api/admin/showtimes/1").header("Origin", "http://127.0.0.1:8088")
                        .header("Access-Control-Request-Method", "PUT")
                        .header("Access-Control-Request-Headers", "Authorization,X-Operation-Id,If-Match"))
                .andExpect(status().isOk())
                .andExpect(header().string("Access-Control-Allow-Headers", containsString("If-Match")))
                .andExpect(header().string("Access-Control-Expose-Headers", containsString("X-Trace-Id")))
                .andExpect(header().string("Access-Control-Expose-Headers", containsString("X-Operation-Id")))
                .andExpect(header().string("Access-Control-Expose-Headers", containsString("X-Schedule-Instance")));
    }
}
