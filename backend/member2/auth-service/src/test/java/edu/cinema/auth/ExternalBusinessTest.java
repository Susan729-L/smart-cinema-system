package edu.cinema.auth;

import com.fasterxml.jackson.databind.*;
import org.junit.jupiter.api.*;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import java.net.URI;
import java.net.http.*;
import java.util.*;
import java.util.concurrent.*;
import static org.assertj.core.api.Assertions.*;

/** Opt-in tests against REAL integrated services. Never uses local business fixtures. */
@EnabledIfEnvironmentVariable(named="CINEMA_E2E_BASE_URL", matches=".+")
class ExternalBusinessTest {
    final ObjectMapper json=new ObjectMapper();
    final HttpClient http=HttpClient.newBuilder().connectTimeout(java.time.Duration.ofSeconds(10)).build();
    String base, authBase, viewer, other;
    @BeforeEach void login() throws Exception {
        base=env("CINEMA_E2E_BASE_URL").replaceAll("/$","");
        // A unified gateway remains the default; direct two-service verification needs no proxy.
        authBase=System.getenv().getOrDefault("CINEMA_E2E_AUTH_BASE_URL", base).replaceAll("/$","");
        viewer=loginAs(env("CINEMA_E2E_USERNAME"),env("CINEMA_E2E_PASSWORD"));
        other=loginAs(env("CINEMA_E2E_OTHER_USERNAME"),env("CINEMA_E2E_OTHER_PASSWORD"));
        assertThat(env("CINEMA_E2E_USERNAME")).isNotEqualTo(env("CINEMA_E2E_OTHER_USERNAME"));
    }
    static String env(String key) {
        String v=System.getenv(key);
        if(v==null||v.isBlank()) throw new IllegalArgumentException("Missing environment variable: "+key);
        return v;
    }
    HttpResponse<String> send(String method,String path,String token,String body,String key) throws Exception {
        var b=HttpRequest.newBuilder(URI.create((path.startsWith("/api/auth/")?authBase:base)+path)).timeout(java.time.Duration.ofSeconds(20)).header("Content-Type","application/json");
        if(token!=null)b.header("Authorization","Bearer "+token);
        if(key!=null)b.header("Idempotency-Key",key);
        return http.send(b.method(method,body==null?HttpRequest.BodyPublishers.noBody():HttpRequest.BodyPublishers.ofString(body)).build(),HttpResponse.BodyHandlers.ofString());
    }
    JsonNode body(HttpResponse<String> r) throws Exception { return json.readTree(r.body()); }
    String loginAs(String name,String password) throws Exception {
        var r=send("POST","/api/auth/login",null,json.writeValueAsString(Map.of("username",name,"password",password)),null);
        assertThat(r.statusCode()).isEqualTo(200);
        return body(r).required("accessToken").asText();
    }
    String create(int seatIndex,String key) throws Exception {
        String[] seats=env("CINEMA_E2E_SEAT_IDS").split(",");
        assertThat(seats.length).as("Provide at least three AVAILABLE seats").isGreaterThanOrEqualTo(3);
        var r=send("POST","/api/orders",viewer,json.writeValueAsString(Map.of(
                "showtimeId",Long.parseLong(env("CINEMA_E2E_SHOWTIME_ID")),"seatId",Long.parseLong(seats[seatIndex].trim()))),key);
        assertThat(r.statusCode()).isIn(200,201);
        return body(r).required("orderNo").asText();
    }
    @Test void actualOrderIsIdempotentAndProtectedFromOtherUsers() throws Exception {
        String key=UUID.randomUUID().toString();String order=create(0,key);
        try {
            assertThat(create(0,key)).isEqualTo(order);
            assertThat(send("GET","/api/orders/"+order,viewer,null,null).statusCode()).isEqualTo(200);
            assertThat(send("GET","/api/orders/"+order,other,null,null).statusCode()).isIn(403,404);
            assertThat(send("POST","/api/orders/"+order+"/simulate-payment",other,"{}",null).statusCode()).isIn(403,404);
            assertThat(send("POST","/api/orders/"+order+"/cancel",other,"{}",null).statusCode()).isIn(403,404);
        } finally { assertThat(send("POST","/api/orders/"+order+"/cancel",viewer,"{}",null).statusCode()).isEqualTo(200); }
    }
    @Test void actualPaidOrderCannotBeCancelled() throws Exception {
        String order=create(1,UUID.randomUUID().toString());
        assertThat(send("POST","/api/orders/"+order+"/simulate-payment",viewer,"{}",null).statusCode()).isEqualTo(200);
        assertThat(send("POST","/api/orders/"+order+"/cancel",viewer,"{}",null).statusCode()).isEqualTo(409);
        assertThat(body(send("GET","/api/orders/"+order,viewer,null,null)).required("status").asText()).isEqualTo("PAID");
    }
    @Test void actualConcurrentPaymentAndCancellationHaveOneWinner() throws Exception {
        String order=create(2,UUID.randomUUID().toString());
        var pool=Executors.newFixedThreadPool(2);var start=new CountDownLatch(1);
        try {
            List<Future<Integer>> results=new ArrayList<>();
            for(String action:List.of("simulate-payment","cancel"))results.add(pool.submit(()->{
                start.await();return send("POST","/api/orders/"+order+"/"+action,viewer,"{}",null).statusCode();
            }));
            start.countDown();
            assertThat(List.of(results.get(0).get(30,TimeUnit.SECONDS),results.get(1).get(30,TimeUnit.SECONDS))).containsExactlyInAnyOrder(200,409);
            assertThat(body(send("GET","/api/orders/"+order,viewer,null,null)).required("status").asText()).isIn("PAID","CANCELLED");
        } finally { pool.shutdownNow(); }
    }
}
