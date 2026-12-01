package edu.cinema.order.port;

/**
 * 当前登录用户端口（成员2契约）。
 *
 * <p>local 桩从 {@code X-Debug-User-Id} 读取；member2 profile 委托
 * {@code edu.cinema.security.CurrentUser}。业务代码不信任客户端传入 userId。</p>
 */
public interface CurrentUserPort {

    long id();

    boolean isAdmin();

    /** 仅本人：支付/取消。 */
    void requireOwner(long actualOwnerId);

    /** 本人或 ADMIN：订单查询。 */
    void requireOwnerOrAdmin(long actualOwnerId);

    /** 下单要求 USER 角色；CHECKER 不能下单。 */
    void requireUserRole();
}
