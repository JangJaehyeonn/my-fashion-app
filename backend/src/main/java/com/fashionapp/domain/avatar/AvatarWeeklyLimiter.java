package com.fashionapp.domain.avatar;

import com.fashionapp.domain.wear.WearCalendar;
import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.UUID;

/**
 * FR-46: at most {@code limit} successful candidate requests per user per Korean week (Monday 00:00 to Sunday,
 * Asia/Seoul, from the injected clock). Redis counter {@code avatar:weekly:{userId}:{monday}}, kept eight days.
 * Same policy as the fitting limit (FR-37): only successes count, and a Redis failure allows the request with an
 * unknown (null) remaining count.
 */
@Slf4j
@Component
public class AvatarWeeklyLimiter {

    static final Duration KEY_TTL = Duration.ofDays(8);

    private final RedisTemplate<String, String> redisTemplate;
    private final Clock clock;
    private final int limit;

    public AvatarWeeklyLimiter(RedisTemplate<String, String> redisTemplate, Clock clock,
                               @Value("${wearon.avatar.weekly-limit:3}") int limit) {
        this.redisTemplate = redisTemplate;
        this.clock = clock;
        this.limit = limit;
    }

    /** Requests left this week; null when Redis cannot be read. */
    public Integer remaining(UUID userId) {
        Long used = usedThisWeek(userId);
        return used == null ? null : remainingAfter(used);
    }

    /** Throws 429 AVATAR_WEEKLY_LIMIT when this week's requests are used up. Does not count. */
    public void checkAvailable(UUID userId) {
        Long used = usedThisWeek(userId);
        if (used != null && used >= limit) {
            throw new CustomException(ErrorCode.AVATAR_WEEKLY_LIMIT);
        }
    }

    /** Counts one successful request and returns what is left this week (null when Redis is unavailable). */
    public Integer consume(UUID userId) {
        String key = currentKey(userId);
        try {
            Long count = redisTemplate.opsForValue().increment(key);
            if (count != null && count == 1) {
                redisTemplate.expire(key, KEY_TTL);
            }
            return count == null ? null : remainingAfter(count);
        } catch (RuntimeException e) {
            log.warn("avatar weekly limit unavailable: {}", e.getClass().getSimpleName());
            return null;
        }
    }

    private Long usedThisWeek(UUID userId) {
        try {
            String value = redisTemplate.opsForValue().get(currentKey(userId));
            return value == null ? 0L : Long.parseLong(value);
        } catch (RuntimeException e) {
            log.warn("avatar weekly limit unavailable: {}", e.getClass().getSimpleName());
            return null;
        }
    }

    private int remainingAfter(long used) {
        return (int) Math.max(0, limit - used);
    }

    private String currentKey(UUID userId) {
        return key(userId, WearCalendar.weekStart(WearCalendar.today(clock)));
    }

    static String key(UUID userId, LocalDate monday) {
        return "avatar:weekly:" + userId + ":" + monday;
    }
}
