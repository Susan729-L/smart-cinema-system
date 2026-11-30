package edu.cinema.checkin.config;

import edu.cinema.observability.TraceFilter;
import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.web.servlet.FilterRegistrationBean;
import org.springframework.context.annotation.Bean;
import org.springframework.core.Ordered;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

/** RabbitMQ 队列绑定、链路过滤器与 outbox 定时补发开关。 */
@Configuration
@EnableScheduling
public class CinemaCheckinConfig {

    @Bean
    public FilterRegistrationBean<TraceFilter> traceFilterRegistration() {
        FilterRegistrationBean<TraceFilter> registration = new FilterRegistrationBean<>(new TraceFilter());
        registration.setOrder(Ordered.HIGHEST_PRECEDENCE);
        registration.addUrlPatterns("/*");
        return registration;
    }

    @Value("${cinema.mq.exchange:cinema.topic}")
    private String exchange;

    @Value("${cinema.mq.search-queue:cinema.search.index}")
    private String queue;

    @Bean
    @ConditionalOnMissingBean(name = "cinemaTopicExchange")
    public TopicExchange cinemaTopicExchange() {
        return new TopicExchange(exchange, true, false);
    }

    @Bean
    @ConditionalOnMissingBean(name = "searchIndexQueue")
    public Queue searchIndexQueue() {
        return new Queue(queue, true);
    }

    @Bean
    @ConditionalOnMissingBean(name = "searchIndexBinding")
    public Binding searchIndexBinding(Queue searchIndexQueue, TopicExchange cinemaTopicExchange) {
        return BindingBuilder.bind(searchIndexQueue).to(cinemaTopicExchange).with("ticket.#");
    }

    @Bean
    @ConditionalOnMissingBean(name = "orderIndexBinding")
    public Binding orderIndexBinding(Queue searchIndexQueue, TopicExchange cinemaTopicExchange) {
        return BindingBuilder.bind(searchIndexQueue).to(cinemaTopicExchange).with("order.#");
    }
}
