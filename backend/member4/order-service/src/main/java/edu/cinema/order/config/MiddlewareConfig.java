package edu.cinema.order.config;

import com.fasterxml.jackson.databind.ObjectMapper;
import edu.cinema.order.infra.schedule.RestScheduleGateway;
import edu.cinema.order.port.ScheduleGateway;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.web.client.RestClient;

/**
 * 真实排期网关（middleware profile：MySQL+Redis 全套；scheduledemo profile：
 * H2+内存桩 + 真实成员3排期服务联调）。
 */
@Configuration
@Profile({"middleware", "scheduledemo"})
public class MiddlewareConfig {

    @Bean
    public ScheduleGateway restScheduleGateway(RestClient.Builder builder, ObjectMapper mapper,
                                               InternalTokenProperties tokens,
                                               @Value("${cinema.schedule.base-url:http://127.0.0.1:38081}") String baseUrl) {
        return new RestScheduleGateway(builder, mapper, tokens, baseUrl);
    }
}
