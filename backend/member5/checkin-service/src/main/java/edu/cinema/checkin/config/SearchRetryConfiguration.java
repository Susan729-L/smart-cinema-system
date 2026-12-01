package edu.cinema.checkin.config;

import org.springframework.amqp.core.*;
import org.springframework.amqp.rabbit.connection.CachingConnectionFactory.ConfirmType;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.rabbit.retry.MessageRecoverer;
import org.springframework.amqp.rabbit.retry.RepublishMessageRecovererWithConfirms;
import org.springframework.amqp.ImmediateRequeueAmqpException;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.*;

/** Keep shared search queue attributes unchanged. Exhausted retries go to a new durable queue. */
@Configuration
public class SearchRetryConfiguration {
    @Bean
    Declarables searchFailedTopology(@Value("${cinema.mq.exchange:cinema.topic}") String exchange,
                                    @Value("${cinema.mq.search-queue:cinema.search.index}") String queue) {
        DirectExchange failed = new DirectExchange(exchange + ".search.failed",true,false);
        Queue dead = new Queue(queue + ".failed",true);
        return new Declarables(failed,dead,BindingBuilder.bind(dead).to(failed).with("index.failed"));
    }
    @Bean
    MessageRecoverer searchFailedRecoverer(RabbitTemplate rabbit,
            @Value("${cinema.mq.exchange:cinema.topic}") String exchange) {
        // RabbitTemplate Boot config enables correlated confirms + mandatory returns.
        rabbit.setMandatory(true);
        var republish = new RepublishMessageRecovererWithConfirms(rabbit,exchange + ".search.failed",
                "index.failed",ConfirmType.CORRELATED);
        republish.setConfirmTimeout(5000);
        return (message,cause) -> {
            try { republish.recover(message,cause); }
            catch (RuntimeException unavailable) {
                // Never acknowledge the original if even the durable failure queue cannot be confirmed.
                throw new ImmediateRequeueAmqpException("Failure queue publish unconfirmed", unavailable);
            }
        };
    }
}
