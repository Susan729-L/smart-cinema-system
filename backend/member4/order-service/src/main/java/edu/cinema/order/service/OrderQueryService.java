package edu.cinema.order.service;

import edu.cinema.order.domain.OrderRow;

import java.util.List;
import edu.cinema.order.port.CurrentUserPort;
import edu.cinema.order.repo.OrderRepository;
import edu.cinema.order.web.BizException;
import org.springframework.stereotype.Service;

/**
 * 订单查询（P5-G）：按 orderNo 从主库加载真实订单（强一致），
 * 再执行归属检查（本人或 ADMIN）；跨用户 403 或隐藏资源 404。
 */
@Service
public class OrderQueryService {

    private final CurrentUserPort currentUser;
    private final OrderRepository orders;

    public OrderQueryService(CurrentUserPort currentUser, OrderRepository orders) {
        this.currentUser = currentUser;
        this.orders = orders;
    }

    /**
     * 当前用户订单列表（P5-G 扩展，前端对接）：USER 强制本人过滤；ADMIN 可看全部
     * （成员2契约：ADMIN 不默认继承 USER，管理范围由全组策略限定，此处 ADMIN=全量）。
     * 历史列表允许短暂延迟，走只读副本（P3-02）。
     */
    public List<OrderRow> listOrders(int limit, int offset) {
        int safeLimit = Math.min(Math.max(limit, 1), 200);
        int safeOffset = Math.max(offset, 0);
        if (currentUser.isAdmin()) {
            return orders.findAll(safeLimit, safeOffset);
        }
        return orders.findByUserId(currentUser.id(), safeLimit, safeOffset);
    }

    public OrderRow getByOrderNo(String orderNo, boolean hideNotFound) {
        OrderRow order = orders.findByOrderNo(orderNo)
                .orElseThrow(() -> BizException.notFound("ORDER_NOT_FOUND", "order not found: " + orderNo));
        try {
            currentUser.requireOwnerOrAdmin(order.userId());
        } catch (BizException e) {
            if (hideNotFound && e.status() == org.springframework.http.HttpStatus.FORBIDDEN) {
                throw BizException.notFound("ORDER_NOT_FOUND", "order not found: " + orderNo); // 隐藏资源
            }
            throw e;
        }
        return order;
    }
}
