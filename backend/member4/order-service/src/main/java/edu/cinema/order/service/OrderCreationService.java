package edu.cinema.order.service;

import com.fasterxml.jackson.core.JsonProcessingException;
import com.fasterxml.jackson.databind.ObjectMapper;
import edu.cinema.order.config.AppProperties;
import edu.cinema.order.domain.OrderRow;
import edu.cinema.order.domain.OrderStatus;
import edu.cinema.order.port.CurrentUserPort;
import edu.cinema.order.port.ScheduleGateway;
import edu.cinema.order.port.SeatLockPort;
import edu.cinema.order.repo.OrderRepository;
import edu.cinema.order.repo.OutboxRepository;
import edu.cinema.order.repo.SeatRepository;
import edu.cinema.order.repo.ShowtimeActionRepository;
import edu.cinema.order.web.BizException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.slf4j.MDC;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 创建订单（P5-B，设计方案 5.2 顺序）：
 * 校验场次/票价 → Redis Lua 原子占座 → MySQL 主库事务
 * （座位条件更新 AVAILABLE→HELD + 插入 PENDING 订单 + outbox OrderCreated/OrderTimeoutCheck）→ 返回订单号。
 *
 * <p>不以“消息发送成功”替代订单落库成功；数据库条件更新失败按 token 释放 Redis；
 * Redis 锁过期/丢失时，数据库条件更新与唯一约束仍是最终防线（4.2/8.1）。</p>
 */
@Service
public class OrderCreationService {

    private static final Logger log = LoggerFactory.getLogger(OrderCreationService.class);

    private final CurrentUserPort currentUser;
    private final ScheduleGateway schedule;
    private final SeatLockPort seatLock;
    private final OrderRepository orders;
    private final SeatRepository seats;
    private final OutboxRepository outbox;
    private final ShowtimeActionRepository actionRepo;
    private final AppProperties props;
    private final ObjectMapper mapper;

    public OrderCreationService(CurrentUserPort currentUser, ScheduleGateway schedule,
                                SeatLockPort seatLock, OrderRepository orders, SeatRepository seats,
                                OutboxRepository outbox, ShowtimeActionRepository actionRepo,
                                AppProperties props, ObjectMapper mapper) {
        this.currentUser = currentUser;
        this.schedule = schedule;
        this.seatLock = seatLock;
        this.orders = orders;
        this.seats = seats;
        this.outbox = outbox;
        this.actionRepo = actionRepo;
        this.props = props;
        this.mapper = mapper;
    }

    /**
     * @return 订单结果；同 key 同输入返回原订单（幂等），同 key 不同输入抛 409
     */
    @Transactional
    public OrderRow create(long userId, long showtimeId, long seatId, String idempotencyKey) {
        currentUser.requireUserRole();
        String orderNo = OrderIds.orderNo();
        String token = OrderIds.token();
        LocalDateTime now = LocalDateTime.now();

        if (actionRepo.isFrozen(showtimeId)) {
            throw BizException.conflict("SHOWTIME_FROZEN", "showtime sale frozen");
        }
        // 1. 校验场次与票价（成员3内部快照；价格以创建时快照为准，不信任前端金额）
        ScheduleGateway.ShowtimeSnapshot showtime = validateShowtime(showtimeId, now);

        // 2. 校验物理座位存在并取展示编码
        ScheduleGateway.PhysicalSeat physical = schedule.getHallSeats(showtime.hallId()).stream()
                .filter(s -> s.seatId() == seatId)
                .findFirst()
                .orElseThrow(() -> BizException.badRequest("SEAT_NOT_FOUND",
                        "seat " + seatId + " not in hall " + showtime.hallId()));

        // 3. 幂等快路径（P5-C1）：同 key 同输入直接返回原订单，不重复占座/建单
        Optional<OrderRow> replay = replayExisting(userId, showtimeId, seatId, idempotencyKey);
        if (replay.isPresent()) {
            log.info("order_create idempotent_replay orderNo={}", replay.get().orderNo());
            return replay.get();
        }

        // 4. Redis 原子占座（键 seat_lock:{showtimeId}:{seatId}）
        if (!seatLock.tryLock(showtimeId, seatId, token, props.getTimeout())) {
            // 并发同 key 请求：胜者可能刚建单，再查一次幂等（P5-C4 重试路径）
            Optional<OrderRow> concurrent = replayExisting(userId, showtimeId, seatId, idempotencyKey);
            if (concurrent.isPresent()) {
                log.info("order_create idempotent_replay orderNo={}", concurrent.get().orderNo());
                return concurrent.get();
            }
            log.info("order_create seat_locked userId={} showtimeId={} seatId={}", userId, showtimeId, seatId);
            throw BizException.conflict("SEAT_TAKEN", "seat already occupied");
        }

        try {
            // 5. MySQL 主库事务：座位条件更新是最终防线
            OrderRow created = persistOrder(userId, showtimeId, seatId, physical,
                    showtime.price(), idempotencyKey, orderNo, token, now);
            log.info("order_created userId={} orderNo={} showtimeId={} seatId={} amount={}",
                    userId, created.orderNo(), showtimeId, seatId, created.amount());
            return created;
        } catch (DuplicateKeyException dup) {
            // 唯一约束兜底（P3-08）：idempotency_key/order_no 冲突 → 幂等或拒绝
            seatLock.release(showtimeId, seatId, token);
            Optional<OrderRow> existing = replayExisting(userId, showtimeId, seatId, idempotencyKey);
            if (existing.isPresent()) {
                log.info("order_create idempotent_replay orderNo={}", existing.get().orderNo());
                return existing.get(); // 同 key 同输入：返回原订单，不重复占座建单
            }
            throw dup; // 极端：order_no 撞车（唯一索引兜底）
        } catch (RuntimeException e) {
            // 数据库条件更新失败/事务回滚：按 token 释放本次 Redis 占座，不误删他人锁
            seatLock.release(showtimeId, seatId, token);
            throw e;
        }
    }

    /** 幂等查询：同 key 同输入返回原订单；同 key 不同输入 409。 */
    private Optional<OrderRow> replayExisting(long userId, long showtimeId, long seatId, String key) {
        Optional<OrderRow> existing = orders.findByIdempotencyKey(key);
        if (existing.isEmpty()) {
            return Optional.empty();
        }
        OrderRow old = existing.get();
        boolean sameSeat = seats.findSeatIdByRowId(old.showtimeSeatId())
                .map(s -> s == seatId).orElse(false);
        if (old.userId() == userId && old.showtimeId() == showtimeId && sameSeat) {
            return Optional.of(old);
        }
        throw BizException.conflict("IDEMPOTENCY_CONFLICT",
                "same Idempotency-Key with different input");
    }

    /** 场次校验：SCHEDULED/OPEN、已初始化、未过停售时间、未被冻结。 */
    private ScheduleGateway.ShowtimeSnapshot validateShowtime(long showtimeId, LocalDateTime now) {
        ScheduleGateway.ShowtimeSnapshot showtime = schedule.getPublicShowtime(showtimeId);
        if (!"SCHEDULED".equals(showtime.status())) {
            throw BizException.conflict("SHOWTIME_NOT_SELLING", "showtime not in selling status");
        }
        if (!"OPEN".equals(showtime.saleStatus())) {
            throw BizException.conflict("SHOWTIME_NOT_OPEN", "showtime sale not open");
        }
        if (showtime.initializedVersion() != showtime.version()) {
            throw BizException.conflict("SHOWTIME_NOT_INITIALIZED", "showtime seats not initialized");
        }
        if (showtime.saleCutoff() != null && !now.isBefore(showtime.saleCutoff())) {
            throw BizException.conflict("SALE_CUTOFF_PASSED", "sale cutoff passed");
        }
        return showtime;
    }

    /** 与 create 同事务执行：写路径在主库。 */
    private OrderRow persistOrder(long userId, long showtimeId, long seatId,
                                    ScheduleGateway.PhysicalSeat physical, BigDecimal price,
                                    String idempotencyKey, String orderNo, String token,
                                    LocalDateTime now) {
        // 冻结销售门：新订单必须经过（成员3 独立数据库方案约定）
        if (actionRepo.isFrozen(showtimeId)) {
            throw BizException.conflict("SHOWTIME_FROZEN", "showtime sale frozen");
        }

        var seat = seats.findByShowtimeAndSeatId(showtimeId, seatId) // 强一致读主库
                .orElseThrow(() -> BizException.conflict("SEAT_NOT_INITIALIZED",
                        "seat " + seatId + " not initialized for showtime " + showtimeId));

        long orderId = orders.insert(new OrderRow(0, orderNo, userId, showtimeId, seatId, seat.id(),
                physical.seatCode(), OrderStatus.PENDING, price, idempotencyKey,
                now.plus(props.getTimeout()), token, now, null, null));

        int held = seats.tryHold(showtimeId, seatId, orderId, token);
        if (held != 1) {
            // 座位已被他人占用：回滚本事务（订单一并回滚），Redis 锁按 token 释放
            throw BizException.conflict("SEAT_TAKEN", "seat already occupied");
        }

        writeEvents(orderNo, userId, showtimeId, seatId, price, now);
        return orders.findById(orderId).orElseThrow();
    }

    private void writeEvents(String orderNo, long userId, long showtimeId, long seatId,
                             BigDecimal price, LocalDateTime now) {
        Map<String, Object> payload = new LinkedHashMap<>();
        payload.put("orderNo", orderNo);
        payload.put("status","PENDING");payload.put("stateVersion",1);
        payload.put("userId", userId);
        payload.put("showtimeId", showtimeId);
        payload.put("seatId", seatId);
        payload.put("amount", price);
        payload.put("occurredAt", now.toString());
        payload.put("traceId", MDC.get("traceId"));
        String createdJson = json(payload);

        outbox.insert(OrderIds.eventId("OrderCreated", orderNo), orderNo, "OrderCreated", createdJson);
        outbox.insert(OrderIds.timeoutEventId(orderNo), orderNo, "OrderTimeoutCheck", createdJson);
    }

    private String json(Map<String, Object> payload) {
        try {
            return mapper.writeValueAsString(payload);
        } catch (JsonProcessingException e) {
            throw new IllegalStateException("event payload serialize failed", e);
        }
    }
}
