package edu.cinema.order.messaging;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.rabbitmq.client.Channel;
import edu.cinema.order.config.AppProperties;
import edu.cinema.order.config.RabbitConfig;
import edu.cinema.order.service.TimeoutService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.amqp.core.Message;
import org.springframework.amqp.core.MessageDeliveryMode;
import org.springframework.amqp.core.MessageProperties;
import org.springframework.amqp.rabbit.annotation.RabbitListener;
import org.springframework.amqp.rabbit.core.RabbitTemplate;
import org.springframework.amqp.support.AmqpHeaders;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.messaging.handler.annotation.Header;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * OrderTimeoutCheck 消费者（P4-06 / P5-F）：
 * - 收到消息后重新查询主库订单状态（PAID 忽略、CANCELLED 幂等、PENDING 且到期才取消）；
 * - 消费幂等：重复投递不会重复取消/重复释放/重复写事件（事件 ID 由订单号决定 + 条件更新）；
 * - 失败有限重试：未到期或处理异常 → 重试队列（5s 后回到 .dlx），超过 N 次 → 死信队列；
 * - 消息头 traceId → MDC，try/finally 清理（P4-09）。
 */
@Component
@ConditionalOnProperty(name = "cinema.mq.enabled", havingValue = "true", matchIfMissing = true)
public class TimeoutCheckConsumer {

    private static final Logger log = LoggerFactory.getLogger(TimeoutCheckConsumer.class);

    private final TimeoutService timeoutService;
    private final RabbitTemplate rabbit;
    private final ObjectMapper mapper;
    private final AppProperties props;

    public TimeoutCheckConsumer(TimeoutService timeoutService, RabbitTemplate rabbit,
                                ObjectMapper mapper, AppProperties props) {
        this.timeoutService = timeoutService;
        this.rabbit = rabbit;
        this.mapper = mapper;
        this.props = props;
    }

    @RabbitListener(queues = RabbitConfig.QUEUE_TIMEOUT_DLX, ackMode = "MANUAL")
    public void onMessage(Message message, Channel channel,
                          @Header(AmqpHeaders.DELIVERY_TAG) long deliveryTag) throws IOException {
        String body = new String(message.getBody(), StandardCharsets.UTF_8);
        // 注意：getHeader 是泛型方法，直接放进 String.valueOf 会触发 char[] 推断陷阱
        Object traceHeader = message.getMessageProperties().getHeader("traceId");
        String traceId = traceHeader == null ? null : String.valueOf(traceHeader);
        InternalTokenPropertiesShim.putTraceId(traceId);
        String orderNo = null;
        try {
            JsonNode envelope = mapper.readTree(body);
            String eventType = envelope.path("eventType").asText();
            String aggregateId = envelope.path("aggregateId").asText();
            if (!"OrderTimeoutCheck".equals(eventType)) {
                log.warn("timeout_consumer unexpected eventType={} aggregateId={}", eventType, aggregateId);
                channel.basicAck(deliveryTag, false);
                return;
            }
            orderNo = aggregateId;
            int retries = retryCount(message);
            try (var scope = MDC.putCloseable("orderId", orderNo)) {
                TimeoutService.Outcome outcome;
                try {
                    outcome = timeoutService.handleTimeout(orderNo);
                } catch (Exception e) {
                    log.warn("timeout_consumer error orderNo={} err={}", orderNo, e.getMessage());
                    failOrRetry(message, channel, deliveryTag, retries, orderNo);
                    return;
                }
                if (outcome == TimeoutService.Outcome.DONE) {
                    channel.basicAck(deliveryTag, false);
                } else if (retries >= props.getTimeoutRetryMaxAttempts()) {
                    // 消息可能提前投递；达到重试阈值仍须查数据库，到期前继续延迟，禁止提前取消。
                    log.warn("timeout_consumer force_due orderNo={} retries={}", orderNo, retries);
                    var retryOutcome = timeoutService.handleTimeoutForced(orderNo);
                    if (retryOutcome == TimeoutService.Outcome.DONE) channel.basicAck(deliveryTag, false);
                    else requeueLater(message, 0, orderNo);
                } else {
                    // 未到期：回重试队列稍后再来
                    requeueLater(message, retries + 1, orderNo);
                    channel.basicAck(deliveryTag, false);
                }
            }
        } catch (Exception e) {
            log.error("timeout_consumer parse failed orderNo={} err={}", orderNo, e.getMessage());
            channel.basicNack(deliveryTag, false, false); // 坏消息直接丢弃并记日志（可改为死信）
        } finally {
            MDC.remove("traceId");
            MDC.remove("orderId");
        }
    }

    /** 失败有限重试：未超过上限回重试队列；超过进死信队列（不无限重试）。 */
    private void failOrRetry(Message message, Channel channel, long deliveryTag,
                             int retries, String orderNo) throws IOException {
        if (retries >= props.getTimeoutRetryMaxAttempts()) {
            log.warn("timeout_consumer exhausted retries orderNo={} retries={} -> dead letter",
                    orderNo, retries);
            publishToDlx(RabbitConfig.RK_TIMEOUT_DEAD, message, retries + 1);
            channel.basicAck(deliveryTag, false);
        } else {
            requeueLater(message, retries + 1, orderNo);
            channel.basicAck(deliveryTag, false);
        }
    }

    private void requeueLater(Message message, int retries, String orderNo) {
        log.info("timeout_consumer requeue orderNo={} retries={}", orderNo, retries);
        publishToDlx(RabbitConfig.RK_TIMEOUT_RETRY, message, retries);
    }

    /** 经 cinema.dlx 按路由键转发（重试/死信），保留原消息体与 traceId，retry-count+1。 */
    private void publishToDlx(String routingKey, Message message, int retries) {
        MessageProperties props = new MessageProperties();
        props.setContentType("application/json");
        props.setContentEncoding(StandardCharsets.UTF_8.name());
        props.setDeliveryMode(MessageDeliveryMode.PERSISTENT);
        props.setMessageId(message.getMessageProperties().getMessageId());
        props.setHeader("eventType", message.getMessageProperties().getHeader("eventType"));
        props.setHeader("traceId", message.getMessageProperties().getHeader("traceId"));
        props.setHeader("retry-count", retries);
        rabbit.convertAndSend(RabbitConfig.DLX, routingKey, message.getBody(),
                msg -> {
                    msg.getMessageProperties().setContentType(props.getContentType());
                    msg.getMessageProperties().setContentEncoding(props.getContentEncoding());
                    msg.getMessageProperties().setDeliveryMode(props.getDeliveryMode());
                    msg.getMessageProperties().setMessageId(props.getMessageId());
                    msg.getMessageProperties().setHeader("eventType", props.getHeader("eventType"));
                    msg.getMessageProperties().setHeader("traceId", props.getHeader("traceId"));
                    msg.getMessageProperties().setHeader("retry-count", retries);
                    return msg;
                });
    }

    private static int retryCount(Message message) {
        Object count = message.getMessageProperties().getHeader("retry-count");
        return count instanceof Number n ? n.intValue() : 0;
    }

    /** 避免直接依赖 InternalTokenProperties 的静态方法（消费者线程无请求上下文）。 */
    private static final class InternalTokenPropertiesShim {
        static void putTraceId(String traceId) {
            String id = (traceId == null || traceId.isBlank())
                    ? java.util.UUID.randomUUID().toString().substring(0, 8) : traceId;
            MDC.put("traceId", id);
        }
    }
}
