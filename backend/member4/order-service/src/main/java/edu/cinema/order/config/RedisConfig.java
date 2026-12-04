package edu.cinema.order.config;

import edu.cinema.order.infra.lock.RedisSeatLockPort;
import edu.cinema.order.port.SeatLockPort;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.data.redis.connection.RedisStandaloneConfiguration;
import org.springframework.data.redis.connection.lettuce.LettuceConnectionFactory;
import org.springframework.data.redis.core.StringRedisTemplate;

/**
 * Redis 配置（middleware profile）：连接参数与密码全部走环境变量，不硬编码。
 * Lua 脚本内嵌在 RedisSeatLockPort（EVAL 方式，脚本随代码版本管理）。
 */
@Configuration
@Profile("middleware")
public class RedisConfig {

    @Bean
    public LettuceConnectionFactory redisConnectionFactory(
            @Value("${cinema.redis.host:127.0.0.1}") String host,
            @Value("${cinema.redis.port:6379}") int port,
            @Value("${REDIS_PASSWORD:}") String password) {
        RedisStandaloneConfiguration config = new RedisStandaloneConfiguration(host, port);
        if (password != null && !password.isBlank()) {
            config.setPassword(password);
        }
        return new LettuceConnectionFactory(config);
    }

    @Bean
    public StringRedisTemplate stringRedisTemplate(LettuceConnectionFactory factory) {
        return new StringRedisTemplate(factory);
    }

    @Bean
    public SeatLockPort seatLockPort(StringRedisTemplate redis) {
        return new RedisSeatLockPort(redis);
    }
}
