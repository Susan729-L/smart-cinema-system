package edu.cinema.order.port;

import java.time.Duration;
import java.util.Optional;

/**
 * 座位原子占座端口（P2）。
 *
 * <p>键 {@code seat_lock:{showtimeId}:{seatId}}；Redis 实现用 Lua 脚本保证
 * “检查不存在 → 写入 token → 设置 TTL”原子完成；释放必须“比较 token 相等
 * 才删除”，禁止无条件 DEL。local profile 使用等价语义的内存桩。</p>
 */
public interface SeatLockPort {

    /**
     * 原子占座。返回 true 表示本次获得锁；false 表示座位已被他人持有。
     *
     * @param token 本次占座的唯一 token（UUID），后续释放需携带同一 token
     */
    boolean tryLock(long showtimeId, long seatId, String token, Duration ttl);

    /**
     * 按 token 释放：仅当当前锁值等于 token 时才删除（原子比较再删除）。
     * 返回 true 表示确实释放了本次占座。
     */
    boolean release(long showtimeId, long seatId, String token);

    /** 查看当前持有者 token（脱敏日志/调试用）。 */
    Optional<String> peek(long showtimeId, long seatId);
}
