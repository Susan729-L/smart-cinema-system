package cn.jjq.cinema.schedule.api;

import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.context.annotation.*;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.core.Ordered;
import org.springframework.http.*;
import org.springframework.http.server.ServerHttpResponse;
import org.springframework.web.cors.*;
import org.springframework.web.filter.CorsFilter;
import java.io.IOException;
import java.util.*;

/** Standalone API CORS. Does not override member2's fixed security/CORS rules in compatibility mode. */
@Configuration @ConditionalOnProperty(name="cinema.security-mode",havingValue="standalone",matchIfMissing=true)
public class Member3CorsConfiguration {
    @Bean FilterRegistrationBean<CorsFilter> member3Cors(ObjectMapper mapper,
            @Value("${cinema.cors.allowed-origins:${CORS_ALLOWED_ORIGINS:http://localhost:5173,http://localhost:8080}}") String origins){
        CorsConfiguration config=new CorsConfiguration();
        List<String> allowed=Arrays.stream(origins.split(",")).map(String::trim).filter(s->!s.isBlank()).toList();
        if(allowed.contains("*"))throw new IllegalArgumentException("成员3 CORS需要明确来源");
        config.setAllowedOrigins(allowed);config.setAllowedMethods(List.of("GET","POST","PUT","PATCH","DELETE","OPTIONS"));
        config.setAllowedHeaders(List.of("Authorization","Content-Type","Idempotency-Key","X-Trace-Id","X-Operation-Id","If-Match"));
        config.setExposedHeaders(List.of("X-Trace-Id","X-Operation-Id","X-Schedule-Instance"));config.setAllowCredentials(false);
        var source=new UrlBasedCorsConfigurationSource();source.registerCorsConfiguration("/api/**",config);
        var filter=new CorsFilter(source);filter.setCorsProcessor(new DefaultCorsProcessor(){
            @Override protected void rejectRequest(ServerHttpResponse response)throws IOException{
                response.setStatusCode(HttpStatus.FORBIDDEN);response.getHeaders().setContentType(MediaType.APPLICATION_JSON);
                mapper.writeValue(response.getBody(),new Models.ApiError(403,"跨域请求不在允许配置内"));
            }
        });
        var bean=new FilterRegistrationBean<>(filter);bean.setOrder(Ordered.HIGHEST_PRECEDENCE+20);return bean;
    }
}
