package edu.cinema.order.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

import java.time.Duration;

/** 订单服务业务配置，统一从 {@code cinema.order.*} 读取。 */
@ConfigurationProperties(prefix = "cinema.order")
public class AppProperties {

    /** 订单超时（占座 TTL 与超时消息延迟保持一致），默认 15 分钟。 */
    private Duration timeout = Duration.ofMinutes(15);

    /** 超时宽限期：超时消费者/对账在 expire_at 后再等待多久才开始处理，默认 0。 */
    private Duration timeoutGrace = Duration.ofSeconds(5);

    /** 本地/独立实验模式是否允许 MOCK 结果当正式完成（默认拒绝）。 */
    private boolean allowMock = false;

    /** outbox 发布器扫描间隔，默认 500ms。 */
    private Duration outboxPollInterval = Duration.ofMillis(500);

    /** outbox 每次扫描最多取出的待发布事件数。 */
    private int outboxBatchSize = 50;

    /** outbox 事件发布最大重试次数（重试失败保留 PENDING 等待下次扫描）。 */
    private int outboxMaxAttempts = 5;

    /** 超时消费者失败重试次数，超过后进入死信队列。 */
    private int timeoutRetryMaxAttempts = 3;

    public Duration getTimeout() {
        return timeout;
    }

    public void setTimeout(Duration timeout) {
        this.timeout = timeout;
    }

    public Duration getTimeoutGrace() {
        return timeoutGrace;
    }

    public void setTimeoutGrace(Duration timeoutGrace) {
        this.timeoutGrace = timeoutGrace;
    }

    public boolean isAllowMock() {
        return allowMock;
    }

    public void setAllowMock(boolean allowMock) {
        this.allowMock = allowMock;
    }

    public Duration getOutboxPollInterval() {
        return outboxPollInterval;
    }

    public void setOutboxPollInterval(Duration outboxPollInterval) {
        this.outboxPollInterval = outboxPollInterval;
    }

    public int getOutboxBatchSize() {
        return outboxBatchSize;
    }

    public void setOutboxBatchSize(int outboxBatchSize) {
        this.outboxBatchSize = outboxBatchSize;
    }

    public int getOutboxMaxAttempts() {
        return outboxMaxAttempts;
    }

    public void setOutboxMaxAttempts(int outboxMaxAttempts) {
        this.outboxMaxAttempts = outboxMaxAttempts;
    }

    public int getTimeoutRetryMaxAttempts() {
        return timeoutRetryMaxAttempts;
    }

    public void setTimeoutRetryMaxAttempts(int timeoutRetryMaxAttempts) {
        this.timeoutRetryMaxAttempts = timeoutRetryMaxAttempts;
    }
}
