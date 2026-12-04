package edu.cinema.order.service;

import edu.cinema.order.config.AppProperties;
import edu.cinema.order.domain.OrderRow;
import edu.cinema.order.domain.OrderStatus;
import edu.cinema.order.repo.OrderRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * 超时处理（P5-F）。
 *
 * <p>MQ 路径：OrderTimeoutCheck 消息经 TTL+死信队列延迟投递，消费者
 * 重新查主库订单状态：PAID 直接忽略、CANCELLED 幂等结束、PENDING 且已到期
 * 才条件取消（PENDING→CANCELLED），受影响行数为 0 说明支付方已胜出（T05）。</p>
 *
 * <p>无 MQ 本地模式：定时扫描过期 PENDING 订单走同一 cancelCore，语义一致。</p>
 */
@Service
public class TimeoutService {

    private static final Logger log = LoggerFactory.getLogger(TimeoutService.class);

    public enum Outcome {
        /** 已完成（取消成功 / 已取消 / 已支付忽略 / 订单不存在）。 */
        DONE,
        /** 尚未到期，需要稍后重试。 */
        NOT_DUE
    }

    private final OrderRepository orders;
    private final OrderCancelService cancelService;
    private final AppProperties props;

    public TimeoutService(OrderRepository orders, OrderCancelService cancelService,
                          AppProperties props) {
        this.orders = orders;
        this.cancelService = cancelService;
        this.props = props;
    }

    /** 消费超时消息：重新查询主库，绝不以消息内容为准（P4-06）。 */
    public Outcome handleTimeout(String orderNo) {
        var order = orders.findByOrderNo(orderNo);
        if (order.isEmpty()) {
            log.warn("order_timeout unknown orderNo={}", orderNo);
            return Outcome.DONE;
        }
        OrderRow row = order.get();
        if (row.status() == OrderStatus.PAID) {
            log.info("order_timeout ignore paid orderNo={}", orderNo);
            return Outcome.DONE;
        }
        if (row.status() == OrderStatus.CANCELLED) {
            log.info("order_timeout already cancelled orderNo={}", orderNo);
            return Outcome.DONE;
        }
        LocalDateTime now = LocalDateTime.now();
        if (row.expireAt().isAfter(now)) {
            log.info("order_timeout not due yet orderNo={} expireAt={}", orderNo, row.expireAt());
            return Outcome.NOT_DUE;
        }
        cancelService.cancelCore(row, "timeout");
        return Outcome.DONE;
    }

    /**
     * 延迟设施欠投递兜底：重试多次后消息仍未到期（如队列 TTL 与订单超时配置不一致），
     * 此时已明显超过宽限期，强制按到期处理（PAID 忽略 / CANCELLED 幂等逻辑不变）。
     */
    public Outcome handleTimeoutForced(String orderNo) {
        var order = orders.findByOrderNo(orderNo);
        if (order.isEmpty()) {
            log.warn("order_timeout unknown orderNo={}", orderNo);
            return Outcome.DONE;
        }
        OrderRow row = order.get();
        if (row.status() == OrderStatus.PAID) {
            log.info("order_timeout ignore paid orderNo={}", orderNo);
            return Outcome.DONE;
        }
        if (row.status() == OrderStatus.CANCELLED) {
            log.info("order_timeout already cancelled orderNo={}", orderNo);
            return Outcome.DONE;
        }
        log.info("order_timeout forced_due orderNo={} expireAt={}", orderNo, row.expireAt());
        cancelService.cancelCore(row, "timeout");
        return Outcome.DONE;
    }

    /** 无 MQ 模式的兜底扫描：等价于超时消息到达。 */
    public int scanExpired(int limit) {
        LocalDateTime due = LocalDateTime.now().minus(props.getTimeoutGrace());
        List<OrderRow> expired = orders.findExpiredPending(due, limit);
        int cancelled = 0;
        for (OrderRow order : expired) {
            if (cancelService.cancelCore(order, "timeout-scan")) {
                cancelled++;
            }
        }
        return cancelled;
    }
}
