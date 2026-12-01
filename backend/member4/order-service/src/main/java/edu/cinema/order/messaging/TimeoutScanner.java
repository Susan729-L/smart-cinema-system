package edu.cinema.order.messaging;

import edu.cinema.order.service.TimeoutService;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.stereotype.Component;

/**
 * 无 MQ 模式的超时兜底扫描：语义与 OrderTimeoutCheck 消息一致
 * （重查主库、PAID 忽略、PENDING 且到期才条件取消），仅 local 关闭 MQ 时启用。
 */
@Component
@ConditionalOnProperty(name = "cinema.mq.enabled", havingValue = "false")
public class TimeoutScanner {

    private static final Logger log = LoggerFactory.getLogger(TimeoutScanner.class);

    private final TimeoutService timeoutService;

    public TimeoutScanner(TimeoutService timeoutService) {
        this.timeoutService = timeoutService;
    }

    @Scheduled(fixedDelayString = "${cinema.order.timeout-scan-interval:PT2S}")
    public void scan() {
        int cancelled = timeoutService.scanExpired(100);
        if (cancelled > 0) {
            log.info("timeout_scan cancelled={}", cancelled);
        }
    }
}
