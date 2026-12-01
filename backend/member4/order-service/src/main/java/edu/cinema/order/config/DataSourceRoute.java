package edu.cinema.order.config;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.util.function.Supplier;

/**
 * 读写路由上下文（P3-05）。
 *
 * <p>默认走主库。只有明确声明“允许短暂延迟”的只读查询通过
 * {@link #replica(Supplier)} 走只读副本；强一致性读取（支付结果、订单终态、
 * 座位可售性、取消/超时判断）一律不切换，直接走主库。</p>
 */
public final class DataSourceRoute {

    private static final Logger log = LoggerFactory.getLogger(DataSourceRoute.class);

    /** 路由键：与 RoutingDataSource 的 targetDataSources 键一致。 */
    public static final String MASTER = "master";
    public static final String REPLICA = "replica";

    private static final ThreadLocal<String> CURRENT = new ThreadLocal<>();

    private DataSourceRoute() {
    }

    public static String get() {
        String route = CURRENT.get();
        return route == null ? MASTER : route;
    }

    /** 在只读副本上执行一次查询（允许短暂延迟的展示/历史类读取）。 */
    public static <T> T replica(Supplier<T> query) {
        CURRENT.set(REPLICA);
        try {
            log.debug("read_route=replica");
            return query.get();
        } finally {
            CURRENT.remove();
        }
    }

    /** 显式主库读取（强一致性），与不调用 replica 等价，但调用点可审计。 */
    public static <T> T master(Supplier<T> query) {
        CURRENT.remove();
        try {
            return query.get();
        } finally {
            CURRENT.remove();
        }
    }
}
