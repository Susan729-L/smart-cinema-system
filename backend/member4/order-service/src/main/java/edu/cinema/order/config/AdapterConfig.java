package edu.cinema.order.config;

import edu.cinema.order.infra.event.LogOrderEventPublisher;
import edu.cinema.order.infra.event.RabbitOrderEventPublisher;
import edu.cinema.order.infra.lock.InMemorySeatLockPort;
import edu.cinema.order.infra.schedule.StubScheduleGateway;
import edu.cinema.order.infra.user.StubCurrentUserPort;
import edu.cinema.order.port.CurrentUserPort;
import edu.cinema.order.port.OrderEventPublisher;
import edu.cinema.order.port.ScheduleGateway;
import edu.cinema.order.port.SeatLockPort;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * 适配器装配：
 * - local：内存占座桩 + 排期桩 + 用户桩；MQ 开启时用真实 RabbitMQ 发布器，否则日志桩。
 * - middleware：Redis Lua + 真实排期网关（用户桩沿用，待 member2 profile 替换）。
 */
@Configuration
public class AdapterConfig {

    // ---- 用户身份 ----

    /** 本地调试桩：member2 profile 激活时让位给 cinema-security 适配器。 */
    @Bean
    @Profile({"local & !member2", "middleware & !member2", "scheduledemo & !member2"})
    @ConditionalOnMissingBean(CurrentUserPort.class)
    public CurrentUserPort stubCurrentUserPort() {
        return new StubCurrentUserPort();
    }

    // ---- 占座 ----

    @Bean
    @Profile({"local", "scheduledemo"})
    public SeatLockPort inMemorySeatLockPort() {
        return new InMemorySeatLockPort();
    }

    // ---- 排期 ----

    @Bean
    @Profile("local")
    public ScheduleGateway stubScheduleGateway() {
        return new StubScheduleGateway();
    }

    // ---- 事件发布 ----

    @Bean
    @ConditionalOnProperty(name = "cinema.mq.enabled", havingValue = "true", matchIfMissing = true)
    public OrderEventPublisher rabbitOrderEventPublisher(RabbitTemplate rabbit, ObjectMapper mapper) {
        return new RabbitOrderEventPublisher(rabbit, mapper);
    }

    @Bean
    @ConditionalOnProperty(name = "cinema.mq.enabled", havingValue = "false")
    public OrderEventPublisher logOrderEventPublisher(ObjectMapper mapper) {
        return new LogOrderEventPublisher(mapper);
    }
}
