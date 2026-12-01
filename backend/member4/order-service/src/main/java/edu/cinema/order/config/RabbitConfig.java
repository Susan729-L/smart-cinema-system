package edu.cinema.order.config;

import org.springframework.amqp.core.Binding;
import org.springframework.amqp.core.BindingBuilder;
import org.springframework.amqp.core.DirectExchange;
import org.springframework.amqp.core.Queue;
import org.springframework.amqp.core.QueueBuilder;
import org.springframework.amqp.core.TopicExchange;
import org.springframework.amqp.rabbit.connection.ConnectionFactory;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * RabbitMQ 拓扑（P4-01，与成员5对齐）：
 *
 * <pre>
 * cinema.topic (topic, durable)
 *   ├─ order.# / ticket.# ──▶ cinema.search.index            （成员5 搜索/统计消费）
 *   └─ order.timeout.check ─▶ cinema.order.timeout           （x-message-ttl = 订单超时+宽限）
 *                                   │ (过期) DLX cinema.dlx, RK order.timeout.dlx
 *                                   ▼
 *                          cinema.order.timeout.dlx           （成员4 超时消费者）
 *                                   │ 失败重试(≤N次): republish RK order.timeout.retry
 *                                   ▼
 *                          cinema.order.timeout.retry         （5s TTL → 回到 .dlx）
 *                                   │ 超过 N 次: republish RK order.timeout.dead
 *                                   ▼
 *                          cinema.order.timeout.dlq           （死信，人工/补偿检查）
 * </pre>
 */
@Configuration
@ConditionalOnProperty(name = "cinema.mq.enabled", havingValue = "true", matchIfMissing = true)
public class RabbitConfig {

    public static final String EXCHANGE = "cinema.topic";
    public static final String DLX = "cinema.dlx";

    public static final String QUEUE_SEARCH_INDEX = "cinema.search.index";
    public static final String QUEUE_TIMEOUT = "cinema.order.timeout";
    public static final String QUEUE_TIMEOUT_DLX = "cinema.order.timeout.dlx";
    public static final String QUEUE_TIMEOUT_RETRY = "cinema.order.timeout.retry";
    public static final String QUEUE_TIMEOUT_DEAD = "cinema.order.timeout.dlq";

    public static final String RK_TIMEOUT_CHECK = "order.timeout.check";
    public static final String RK_TIMEOUT_DLX = "order.timeout.dlx";
    public static final String RK_TIMEOUT_RETRY = "order.timeout.retry";
    public static final String RK_TIMEOUT_DEAD = "order.timeout.dead";

    // ---- 交换机 ----

    @Bean
    public TopicExchange cinemaTopic() {
        return new TopicExchange(EXCHANGE, true, false);
    }

    @Bean
    public DirectExchange cinemaDlx() {
        return new DirectExchange(DLX, true, false);
    }

    // ---- 队列 ----

    /** 成员5 搜索/统计队列：绑定 order.# 与 ticket.#。 */
    @Bean
    public Queue searchIndexQueue() {
        return QueueBuilder.durable(QUEUE_SEARCH_INDEX).build();
    }

    /** 超时延迟队列：队列级 TTL + 死信交换机，到期自动进入 .dlx。 */
    @Bean
    public Queue timeoutQueue(AppProperties props) {
        long ttl = props.getTimeout().toMillis() + props.getTimeoutGrace().toMillis();
        return QueueBuilder.durable(QUEUE_TIMEOUT)
                .withArgument("x-message-ttl", ttl)
                .withArgument("x-dead-letter-exchange", DLX)
                .withArgument("x-dead-letter-routing-key", RK_TIMEOUT_DLX)
                .build();
    }

    /** 超时消费队列：成员4 超时消费者监听。 */
    @Bean
    public Queue timeoutDlxQueue() {
        return QueueBuilder.durable(QUEUE_TIMEOUT_DLX).build();
    }

    /** 重试队列：5s 后回到 .dlx 重投。 */
    @Bean
    public Queue timeoutRetryQueue() {
        return QueueBuilder.durable(QUEUE_TIMEOUT_RETRY)
                .withArgument("x-message-ttl", 5000)
                .withArgument("x-dead-letter-exchange", DLX)
                .withArgument("x-dead-letter-routing-key", RK_TIMEOUT_DLX)
                .build();
    }

    /** 死信队列：超过重试次数的消息落在这里，人工/补偿检查，不无限重试。 */
    @Bean
    public Queue timeoutDeadQueue() {
        return QueueBuilder.durable(QUEUE_TIMEOUT_DEAD).build();
    }

    // ---- 绑定 ----

    @Bean
    public Binding searchOrderBinding() {
        return BindingBuilder.bind(searchIndexQueue()).to(cinemaTopic()).with("order.#");
    }

    @Bean
    public Binding searchTicketBinding() {
        return BindingBuilder.bind(searchIndexQueue()).to(cinemaTopic()).with("ticket.#");
    }

    @Bean
    public Binding timeoutCheckBinding(AppProperties props) {
        return BindingBuilder.bind(timeoutQueue(props)).to(cinemaTopic()).with(RK_TIMEOUT_CHECK);
    }

    @Bean
    public Binding timeoutDlxBinding() {
        return BindingBuilder.bind(timeoutDlxQueue()).to(cinemaDlx()).with(RK_TIMEOUT_DLX);
    }

    @Bean
    public Binding timeoutRetryBinding() {
        return BindingBuilder.bind(timeoutRetryQueue()).to(cinemaDlx()).with(RK_TIMEOUT_RETRY);
    }

    @Bean
    public Binding timeoutDeadBinding() {
        return BindingBuilder.bind(timeoutDeadQueue()).to(cinemaDlx()).with(RK_TIMEOUT_DEAD);
    }

    /** publisher confirm：publish 后等待 broker ack，见 RabbitOrderEventPublisher。 */
    @Bean
    public RabbitTemplate rabbitTemplate(ConnectionFactory factory) {
        RabbitTemplate template = new RabbitTemplate(factory);
        template.setMandatory(true);
        template.setChannelTransacted(false);
        return template;
    }
}
