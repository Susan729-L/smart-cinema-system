package edu.cinema.order.infra.user;

import edu.cinema.order.port.CurrentUserPort;
import edu.cinema.order.web.BizException;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 本地用户桩：从 {@code X-Debug-User-Id}（默认 1）与 {@code X-Debug-User-Role}
 * （默认 USER）读取身份。仅 local profile 使用；member2 profile 换成
 * cinema-security 的 CurrentUser 适配器，绝不把客户端 userId 当真实身份来源。
 */
public class StubCurrentUserPort implements CurrentUserPort {

    @Override
    public long id() {
        HttpServletRequest request = request();
        String header = request.getHeader("X-Debug-User-Id");
        if (header == null || header.isBlank()) {
            return 1L;
        }
        try {
            return Long.parseLong(header.trim());
        } catch (NumberFormatException e) {
            throw BizException.forbidden("ACCESS_DENIED", "invalid debug user id");
        }
    }

    private boolean isUserRole() {
        String role = request().getHeader("X-Debug-User-Role");
        return role == null || role.isBlank() || "USER".equalsIgnoreCase(role.trim());
    }

    @Override
    public boolean isAdmin() {
        String role = request().getHeader("X-Debug-User-Role");
        return role != null && "ADMIN".equalsIgnoreCase(role.trim());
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
        if (!isUserRole()) {
            throw BizException.forbidden("ACCESS_DENIED", "USER role required to create order");
        }
    }

    private static HttpServletRequest request() {
        var attrs = RequestContextHolder.getRequestAttributes();
        if (!(attrs instanceof ServletRequestAttributes servlet)) {
            throw new IllegalStateException("no servlet request in context");
        }
        return servlet.getRequest();
    }
}
