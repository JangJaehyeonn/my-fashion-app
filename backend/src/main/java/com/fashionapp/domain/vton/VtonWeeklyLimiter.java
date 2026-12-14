package com.fashionapp.domain.vton;

import com.fashionapp.domain.wear.WearCalendar;
import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.UUID;

/**
 * FR-37: at most {@code limit} successful virtual fittings per user per Korean week (Monday 00:00 to Sunday,
 * Asia/Seoul, from the injected clock). Redis counter {@code vton:weekly:{userId}:{monday}}, kept eight days.
 *
 * <p>Only a successful synthesis is counted ({@link #consume}); {@link #checkAvailable} runs before the external
 * call and does not count. Like {@code PurchaseDailyLimiter}, a Redis failure allows the request (logged):
 * the limit protects AI cost, it is not a security boundary. Remaining counts are then unknown (null).
 */
@Slf4j
@Component
public class VtonWeeklyLimiter {

    static final Duration KEY_TTL = Duration.ofDays(8);
    static final String PHOTO_PREFIX = "vton:weekly:";
    // FR-47: avatar fittings are counted apart from own-photo fittings
    static final String AVATAR_PREFIX = "vton:avatar-weekly:";

    private final RedisTemplate<String, String> redisTemplate;
    private final Clock clock;
    private final int limit;
    private final String prefix;

    @Autowired
    public VtonWeeklyLimiter(RedisTemplate<String, String> redisTemplate, Clock clock,
                             @Value("${wearon.vton.weekly-limit:3}") int limit) {
        this(redisTemplate, clock, limit, PHOTO_PREFIX);
    }

    VtonWeeklyLimiter(RedisTemplate<String, String> redisTemplate, Clock clock, int limit, String prefix) {
        this.redisTemplate = redisTemplate;
        this.clock = clock;
        this.limit = limit;
        this.prefix = prefix;
    }

    /** FR-47: the avatar fitting counter (own key prefix and limit, same week and 429 rules). */
    public static VtonWeeklyLimiter forAvatar(RedisTemplate<String, String> redisTemplate, Clock clock, int limit) {
        return new VtonWeeklyLimiter(redisTemplate, clock, limit, AVATAR_PREFIX);
    }

    /** Fittings left this week; null when Redis cannot be read. */
    public Integer remaining(UUID userId) {
        Long used = usedThisWeek(userId);
        return used == null ? null : remainingAfter(used);
    }

    /** Throws 429 VTON_WEEKLY_LIMIT when this week's fittings are used up. Does not count. */
    public void checkAvailable(UUID userId) {
        Long used = usedThisWeek(userId);
        if (used != null && used >= limit) {
            throw new CustomException(ErrorCode.VTON_WEEKLY_LIMIT);
        }
    }

    /** Counts one successful fitting and returns what is left this week (null when Redis is unavailable). */
    public Integer consume(UUID userId) {
        String key = currentKey(userId);
        try {
            Long count = redisTemplate.opsForValue().increment(key);
            if (count != null && count == 1) {
                redisTemplate.expire(key, KEY_TTL);
            }
            return count == null ? null : remainingAfter(count);
        } catch (RuntimeException e) {
            log.warn("vton weekly limit unavailable: {}", e.getClass().getSimpleName());
            return null;
        }
    }

    private Long usedThisWeek(UUID userId) {
        try {
            String value = redisTemplate.opsForValue().get(currentKey(userId));
            return value == null ? 0L : Long.parseLong(value);
        } catch (RuntimeException e) {
            log.warn("vton weekly limit unavailable: {}", e.getClass().getSimpleName());
            return null;
        }
    }

    private int remainingAfter(long used) {
        return (int) Math.max(0, limit - used);
    }

    private String currentKey(UUID userId) {
        return prefix + userId + ":" + WearCalendar.weekStart(WearCalendar.today(clock));
    }

    static String key(UUID userId, LocalDate monday) {
        return PHOTO_PREFIX + userId + ":" + monday;
    }
}
