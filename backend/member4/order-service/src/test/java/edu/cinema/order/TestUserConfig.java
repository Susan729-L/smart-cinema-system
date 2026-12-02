package edu.cinema.order;

import edu.cinema.order.port.CurrentUserPort;
import edu.cinema.order.web.BizException;
import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Primary;

/**
 * 测试身份桩：ThreadLocal 模拟当前用户，服务层测试不依赖 HTTP 请求。
 */
@TestConfiguration
public class TestUserConfig {

    public static final ThreadLocal<Long> USER = new ThreadLocal<>();
    public static final ThreadLocal<String> ROLE = new ThreadLocal<>();

    public static void as(long userId) {
        USER.set(userId);
        ROLE.remove();
    }

    public static void asAdmin(long userId) {
        USER.set(userId);
        ROLE.set("ADMIN");
    }

    public static void clear() {
        USER.remove();
        ROLE.remove();
    }

    @Bean
    @Primary
    public CurrentUserPort testCurrentUserPort() {
        return new CurrentUserPort() {
            @Override
            public long id() {
                Long id = USER.get();
                return id == null ? 1L : id;
            }

            @Override
            public boolean isAdmin() {
                return "ADMIN".equals(ROLE.get());
            }

            @Override
            public void requireOwner(long actualOwnerId) {
                if (id() != actualOwnerId) {
                    throw BizException.forbidden("ACCESS_DENIED", "Order access denied");
                }
            }

            @Override
            public void requireOwnerOrAdmin(long actualOwnerId) {
                if (!isAdmin()) {
                    requireOwner(actualOwnerId);
                }
            }

            @Override
            public void requireUserRole() {
                if (isAdmin()) {
                    throw BizException.forbidden("ACCESS_DENIED", "USER role required to create order");
                }
            }
        };
    }
}
