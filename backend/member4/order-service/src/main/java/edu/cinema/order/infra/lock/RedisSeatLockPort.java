package edu.cinema.order.infra.lock;

import edu.cinema.order.port.SeatLockPort;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.data.redis.core.script.DefaultRedisScript;

import java.time.Duration;
import java.util.List;
import java.util.Optional;

/**
 * Redis 原子占座实现（P2，设计方案原文：Lua 脚本按“场次ID+座位ID”原子占座，
 * 保存占座 token 和过期时间）。
 *
 * <p>键 {@code seat_lock:{showtimeId}:{seatId}}；脚本保证
 * “检查锁不存在 → SET token PX ttl”在单次 Lua 内原子完成；
 * 释放用“比较值相等再 DEL”的原子写法，绝不无条件删除他人新锁。</p>
 */
public class RedisSeatLockPort implements SeatLockPort {

    private static final Logger log = LoggerFactory.getLogger(RedisSeatLockPort.class);

    /** 原子占座：KEYS[1]=锁键 ARGV[1]=token ARGV[2]=TTL毫秒。锁已存在返回 0，占座成功返回 1。 */
    private static final DefaultRedisScript<Long> TRY_LOCK = new DefaultRedisScript<>(
            "if redis.call('EXISTS', KEYS[1]) == 1 then return 0 end " +
                    "redis.call('SET', KEYS[1], ARGV[1], 'PX', ARGV[2]) " +
                    "return 1", Long.class);

    /** 按 token 释放：仅当当前值等于本 token 才 DEL。返回删除键数。 */
    private static final DefaultRedisScript<Long> RELEASE = new DefaultRedisScript<>(
            "if redis.call('GET', KEYS[1]) == ARGV[1] then " +
                    "return redis.call('DEL', KEYS[1]) " +
                    "else return 0 end", Long.class);

    private final StringRedisTemplate redis;

    public RedisSeatLockPort(StringRedisTemplate redis) {
        this.redis = redis;
    }

    @Override
    public boolean tryLock(long showtimeId, long seatId, String token, Duration ttl) {
        String key = key(showtimeId, seatId);
        Long result = redis.execute(TRY_LOCK, List.of(key), token, String.valueOf(ttl.toMillis()));
        boolean ok = result != null && result == 1L;
        log.info("seat_lock {} showtimeId={} seatId={} token={}",
                ok ? "ok" : "fail", showtimeId, seatId, shortToken(token));
        return ok;
    }

    @Override
    public boolean release(long showtimeId, long seatId, String token) {
        Long deleted = redis.execute(RELEASE, List.of(key(showtimeId, seatId)), token);
        boolean ok = deleted != null && deleted == 1L;
        log.info("seat_lock {} showtimeId={} seatId={} token={}",
                ok ? "released" : "release skipped", showtimeId, seatId, shortToken(token));
        return ok;
    }

    @Override
    public Optional<String> peek(long showtimeId, long seatId) {
        return Optional.ofNullable(redis.opsForValue().get(key(showtimeId, seatId)));
    }

    private static String key(long showtimeId, long seatId) {
        return "seat_lock:" + showtimeId + ":" + seatId;
    }

    private static String shortToken(String token) {
        return token == null || token.length() <= 8 ? token : token.substring(0, 8) + "…";
    }
}
