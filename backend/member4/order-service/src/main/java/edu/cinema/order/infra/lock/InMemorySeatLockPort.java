package edu.cinema.order.infra.lock;

import edu.cinema.order.port.SeatLockPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.time.Duration;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 本地内存占座桩：与 Redis Lua 实现等价语义
 * （检查不存在→写入 token→设 TTL；比较 token 相等才释放）。
 * 仅 local profile 使用，不用于防超卖验收。
 */
public class InMemorySeatLockPort implements SeatLockPort {

    private static final Logger log = LoggerFactory.getLogger(InMemorySeatLockPort.class);

    private record Entry(String token, long expiresAtNanos) {
    }

    private final ConcurrentHashMap<String, Entry> locks = new ConcurrentHashMap<>();

    @Override
    public boolean tryLock(long showtimeId, long seatId, String token, Duration ttl) {
        String key = key(showtimeId, seatId);
        long expiresAt = System.nanoTime() + ttl.toNanos();
        Entry prev = locks.putIfAbsent(key, new Entry(token, expiresAt));
        if (prev != null && prev.expiresAtNanos() > System.nanoTime()) {
            log.info("seat_lock fail showtimeId={} seatId={}", showtimeId, seatId);
            return false;
        }
        // 前任锁已过期：替换为本 token（等价于 Redis TTL 到期后键消失）
        locks.put(key, new Entry(token, expiresAt));
        log.info("seat_lock ok showtimeId={} seatId={} token={}", showtimeId, seatId, shortToken(token));
        return true;
    }

    @Override
    public boolean release(long showtimeId, long seatId, String token) {
        String key = key(showtimeId, seatId);
        Entry current = locks.get(key);
        if (current != null && current.token().equals(token)) {
            locks.remove(key, current);
            log.info("seat_lock released showtimeId={} seatId={} token={}",
                    showtimeId, seatId, shortToken(token));
            return true;
        }
        log.info("seat_lock release skipped showtimeId={} seatId={} (token mismatch or absent)",
                showtimeId, seatId);
        return false;
    }

    @Override
    public Optional<String> peek(long showtimeId, long seatId) {
        Entry entry = locks.get(key(showtimeId, seatId));
        if (entry == null || entry.expiresAtNanos() <= System.nanoTime()) {
            return Optional.empty();
        }
        return Optional.of(entry.token());
    }

    /** 测试/演示辅助：清空全部锁（仅 local 桩）。 */
    public void clear() {
        locks.clear();
    }

    private static String key(long showtimeId, long seatId) {
        return "seat_lock:" + showtimeId + ":" + seatId;
    }

    private static String shortToken(String token) {
        return token == null || token.length() <= 8 ? token : token.substring(0, 8) + "…";
    }
}
