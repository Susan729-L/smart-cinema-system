package edu.cinema.order.config;

import edu.cinema.order.infra.user.SecurityCurrentUserPort;
import edu.cinema.order.port.CurrentUserPort;
import edu.cinema.order.web.InternalTokenFilter;
import edu.cinema.security.InternalServiceAccess;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;

/**
 * member2 集成装配（src/member2 源码目录，随 -Pmember2 编译）：
 * 用 cinema-security 的 CurrentUser 替代本地调试桩，从 JWT 凭证取 userId/角色。
 * 安全过滤链由 cinema-security 自动装配提供（allowlist 与成员2一致）。
 */
@Configuration
@Profile("member2")
public class Member2ProfileConfig {

    @Bean
    @ConditionalOnMissingBean(CurrentUserPort.class)
    public CurrentUserPort securityCurrentUserPort() {
        return new SecurityCurrentUserPort();
    }

    /**
     * 成员2 1.2.0 内部服务身份桥：/internal/** 的安全链不解析 JWT，
     * 由本服务的 InternalTokenFilter（先于安全链运行）完成 ORDER_SERVICE_BEARER_TOKEN /
     * ORDER_RECONCILE_BEARER_TOKEN 校验并打标；桥接只信任该标记，绝不信任客户端头或用户 JWT 角色。
     */
    @Bean
    public InternalServiceAccess internalServiceAccess() {
        return request -> Boolean.TRUE.equals(request.getAttribute(InternalTokenFilter.ATTR_VALIDATED));
    }
}
