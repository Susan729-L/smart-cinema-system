package edu.cinema.order.config;

import org.slf4j.MDC;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.util.UUID;

/** 内部服务身份 token 配置（成员3契约），与成员2用户 JWT 无关。 */
@ConfigurationProperties(prefix = "cinema.internal")
public class InternalTokenProperties {

    /** 排期服务调用订单内部动作时携带的 Bearer token。 */
    private String orderServiceBearerToken = "";

    /** 协调器调用订单对账接口时携带的 Bearer token。 */
    private String orderReconcileBearerToken = "";

    /** 订单服务调用排期内部接口时携带的 Bearer token。 */
    private String scheduleOrderBearerToken = "";

    /** 本地开发：token 未配置时是否放行内部接口（仅 local profile 可开）。 */
    private boolean devAllowAnonymousInternal = false;

    public String getOrderServiceBearerToken() {
        return orderServiceBearerToken;
    }

    public void setOrderServiceBearerToken(String orderServiceBearerToken) {
        this.orderServiceBearerToken = orderServiceBearerToken;
    }

    public String getOrderReconcileBearerToken() {
        return orderReconcileBearerToken;
    }

    public void setOrderReconcileBearerToken(String orderReconcileBearerToken) {
        this.orderReconcileBearerToken = orderReconcileBearerToken;
    }

    public String getScheduleOrderBearerToken() {
        return scheduleOrderBearerToken;
    }

    public void setScheduleOrderBearerToken(String scheduleOrderBearerToken) {
        this.scheduleOrderBearerToken = scheduleOrderBearerToken;
    }

    public boolean isDevAllowAnonymousInternal() {
        return devAllowAnonymousInternal;
    }

    public void setDevAllowAnonymousInternal(boolean devAllowAnonymousInternal) {
        this.devAllowAnonymousInternal = devAllowAnonymousInternal;
    }

    /**
     * 校验内部动作 token。返回 {@code null} 表示通过；否则返回应回给调用方的错误信息。
     * token 未配置且未开 dev 放行时一律拒绝（fail-closed）。
     */
    public String validateInternal(String bearer, String configured) {
        if (configured != null && !configured.isBlank()) {
            if (bearer != null && bearer.equals(configured)) {
                return null;
            }
            return "invalid internal bearer token";
        }
        if (isDevAllowAnonymousInternal()) {
            return null;
        }
        return "internal token not configured on server";
    }

    /** 生成 traceId：优先透传调用方 X-Trace-Id，否则生成短 UUID。 */
    public static String newTraceId() {
        return UUID.randomUUID().toString().substring(0, 8);
    }

    /** 在 MDC 中设置 traceId 并返回该值。 */
    public static String putTraceId(String traceId) {
        String id = (traceId == null || traceId.isBlank()) ? newTraceId() : traceId;
        MDC.put("traceId", id);
        return id;
    }
}
