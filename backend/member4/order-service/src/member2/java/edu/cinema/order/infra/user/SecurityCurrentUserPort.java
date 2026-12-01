package edu.cinema.order.infra.user;

import edu.cinema.order.port.CurrentUserPort;
import edu.cinema.order.web.BizException;
import edu.cinema.security.CurrentUser;
import org.springframework.security.access.AccessDeniedException;

/**
 * 成员2 cinema-security 适配器（member2 profile）：
 * 从 JWT 凭证取 userId/角色，不信任客户端传入身份。
 * 成员2抛出的 AccessDeniedException 统一包装为 BizException(403)，
 * 走订单服务统一错误体 {code, message, traceId}；查询场景再由 OrderQueryService 隐藏为 404。
 */
public class SecurityCurrentUserPort implements CurrentUserPort {

    @Override
    public long id() {
        try {
            return CurrentUser.id();
        } catch (AccessDeniedException e) {
            throw BizException.forbidden("ACCESS_DENIED", "Authentication required");
        }
    }

    @Override
    public boolean isAdmin() {
        return CurrentUser.isAdmin();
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
            // ADMIN 不默认继承 USER（成员2契约）：管理角色不能下单
            throw BizException.forbidden("ACCESS_DENIED", "ADMIN cannot create orders as USER");
        }
    }
}
