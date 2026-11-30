package edu.cinema.checkin.config;

import org.apache.shiro.mgt.SecurityManager;
import org.apache.shiro.spring.web.ShiroFilterFactoryBean;
import org.apache.shiro.web.mgt.DefaultWebSecurityManager;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 独立检票管理端 Shiro 配置。
 * 部署约定：本模块作为独立服务/独立 Servlet Context 运行，Shiro 过滤器不挂到主业务 API 上，
 * 避免与成员2的 Spring Security 在同一请求链重复鉴权（设计方案 4.2 节）。
 */
@Configuration
public class ShiroConfig {

    @Bean
    public CheckinRealm checkinRealm(CheckinUserProvider userProvider) {
        return new CheckinRealm(userProvider);
    }

    @Bean
    public SecurityManager securityManager(CheckinRealm realm) {
        DefaultWebSecurityManager manager = new DefaultWebSecurityManager();
        manager.setRealm(realm);
        return manager;
    }

    @Bean
    public ShiroFilterFactoryBean shiroFilterFactoryBean(SecurityManager securityManager) {
        ShiroFilterFactoryBean bean = new ShiroFilterFactoryBean();
        bean.setSecurityManager(securityManager);
        bean.setLoginUrl("/ticket-admin/api/login");
        bean.setUnauthorizedUrl("/ticket-admin/api/denied");

        Map<String, String> chains = new LinkedHashMap<>();
        chains.put("/ticket-admin/api/login", "anon");
        chains.put("/ticket-admin/api/denied", "anon");
        chains.put("/ticket-admin/api/checkin", "perms[checkin:verify]");
        chains.put("/ticket-admin/api/search", "perms[search:history]");
        // 管理端点（health/prometheus 等）由独立管理端口 + 网络策略保护，Shiro 不拦截；
        // 生产环境请确保管理端口仅内网/Nginx 白名单可达，不要对公网暴露
        chains.put("/actuator/**", "anon");
        // 内部服务调用端点：鉴权由网络策略/Nginx 白名单负责，不对公网暴露
        chains.put("/internal/**", "anon");
        chains.put("/ticket-admin/**", "authc");
        chains.put("/**", "authc");
        bean.setFilterChainDefinitionMap(chains);
        return bean;
    }
}
