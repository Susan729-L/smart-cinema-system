package edu.cinema.order.web;

import edu.cinema.order.config.InternalTokenProperties;
import jakarta.servlet.FilterChain;
import jakarta.servlet.ServletException;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;
import org.springframework.web.filter.OncePerRequestFilter;

import java.io.IOException;

/**
 * 内部身份校验过滤器（附录A.2）：
 * 动作类接口校验 ORDER_SERVICE_BEARER_TOKEN，对账接口校验
 * ORDER_RECONCILE_BEARER_TOKEN；用户 JWT 不能执行内部任务。
 * 非 /internal/ 路径直接放行。
 *
 * <p>注册顺序早于成员2安全链（-100）：校验通过后设置
 * {@link #ATTR_VALIDATED} 标记，由成员2 1.2.0 的 InternalServiceAccess
 * 桥接 bean（member2 profile）据此放行 /internal/**；未通过直接回 401。</p>
 */
@Component
@Order(-150)
public class InternalTokenFilter extends OncePerRequestFilter {

    /** 校验通过标记：只允许本过滤器在完成 token 校验后设置。 */
    public static final String ATTR_VALIDATED = "edu.cinema.order.internal.validated";

    private static final Logger log = LoggerFactory.getLogger(InternalTokenFilter.class);

    private final InternalTokenProperties tokens;

    public InternalTokenFilter(InternalTokenProperties tokens) {
        this.tokens = tokens;
    }

    @Override
    protected void doFilterInternal(HttpServletRequest request, HttpServletResponse response,
                                    FilterChain chain) throws ServletException, IOException {
        String path = request.getRequestURI();
        if (!path.startsWith("/internal/")) {
            chain.doFilter(request, response);
            return;
        }
        String bearer = request.getHeader("Authorization");
        if (bearer != null && bearer.startsWith("Bearer ")) {
            bearer = bearer.substring(7);
        } else {
            bearer = null;
        }
        String expected = path.endsWith("/reconcile")
                ? tokens.getOrderReconcileBearerToken()
                : tokens.getOrderServiceBearerToken();
        String error = tokens.validateInternal(bearer, expected);
        if (error != null) {
            log.warn("internal_auth reject path={} reason={}", path, error);
            response.setStatus(HttpServletResponse.SC_UNAUTHORIZED);
            response.setContentType("application/json;charset=UTF-8");
            response.getWriter().write(
                    "{\"code\":\"INTERNAL_AUTH_FAILED\",\"message\":\"" + error + "\",\"traceId\":\""
                            + java.util.UUID.randomUUID().toString().substring(0, 8) + "\"}");
            return;
        }
        // 本过滤器已完成服务凭据校验：标记后交给成员2内部安全链的 InternalServiceAccess 桥接
        request.setAttribute(ATTR_VALIDATED, Boolean.TRUE);
        chain.doFilter(request, response);
    }

    /** 显式注册并固定顺序：必须先于成员2安全链（-100）执行，否则桥接标记无效。 */
    @org.springframework.context.annotation.Configuration
    public static class Registration {
        @org.springframework.context.annotation.Bean
        public org.springframework.boot.web.servlet.FilterRegistrationBean<InternalTokenFilter> internalTokenFilterRegistration(
                InternalTokenFilter filter) {
            var reg = new org.springframework.boot.web.servlet.FilterRegistrationBean<>(filter);
            reg.setOrder(-150);
            return reg;
        }
    }
}
