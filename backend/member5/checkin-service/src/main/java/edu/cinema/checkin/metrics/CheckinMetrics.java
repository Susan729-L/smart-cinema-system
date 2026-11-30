package edu.cinema.checkin.metrics;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.Gauge;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Timer;
import org.springframework.stereotype.Component;

import java.time.Duration;
import java.util.Map;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * 检票接口 Prometheus 埋点（Micrometer -> /actuator/prometheus）。
 * 指标命名：cinema_checkin_total{result=...}, cinema_checkin_duration_seconds,
 *          cinema_checkin_inflight
 * 日志侧由 Logback 记录 traceId / 操作员 / 票券号，两者互补不互相替代。
 */
@Component
public class CheckinMetrics {

    private final Map<String, Counter> counters;
    private final Timer timer;
    private final AtomicInteger inFlight = new AtomicInteger();

    public CheckinMetrics(MeterRegistry registry) {
        this.counters = Map.of(
                "SUCCESS", Counter.builder("cinema.checkin.total").tag("result", "SUCCESS")
                        .description("检票成功次数").register(registry),
                "ALREADY_CHECKED_IN", Counter.builder("cinema.checkin.total")
                        .tag("result", "ALREADY_CHECKED_IN").description("重复检票次数").register(registry),
                "ORDER_NOT_PAID", Counter.builder("cinema.checkin.total")
                        .tag("result", "ORDER_NOT_PAID").description("订单未支付拦截次数").register(registry),
                "INVALID_TICKET", Counter.builder("cinema.checkin.total")
                        .tag("result", "INVALID_TICKET").description("无效票券次数").register(registry),
                "WRONG_SHOWTIME", Counter.builder("cinema.checkin.total")
                        .tag("result", "WRONG_SHOWTIME").description("场次不匹配次数").register(registry),
                "ERROR", Counter.builder("cinema.checkin.total").tag("result", "ERROR")
                        .description("检票异常次数").register(registry)
        );
        this.timer = Timer.builder("cinema.checkin.duration")
                .description("检票接口处理耗时")
                .publishPercentileHistogram(true)
                .register(registry);
        Gauge.builder("cinema.checkin.inflight", inFlight, AtomicInteger::get)
                .description("检票接口在途请求数")
                .register(registry);
    }

    /** 进入接口时调用，返回结束时需要的时间戳。 */
    public long start() {
        inFlight.incrementAndGet();
        return System.nanoTime();
    }

    /** 在 finally 中调用，保证异常路径也有指标。 */
    public void record(String result, long startedAtNanos) {
        inFlight.decrementAndGet();
        counters.getOrDefault(result, counters.get("ERROR")).increment();
        timer.record(Duration.ofNanos(Math.max(0, System.nanoTime() - startedAtNanos)));
    }
}
