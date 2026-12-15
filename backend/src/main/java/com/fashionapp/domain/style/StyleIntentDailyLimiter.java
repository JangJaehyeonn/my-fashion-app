package com.fashionapp.domain.style;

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
 * FR-51: at most {@code limit} sentence → option requests per user per Korean calendar day (Redis counter
 * {@code style-intent:daily:{userId}:{yyyy-MM-dd}}, kept two days). Separate from the weekly fitting counters.
 * If Redis is down the request is allowed (logged), like {@code PurchaseDailyLimiter}.
 */
@Slf4j
@Component
public class StyleIntentDailyLimiter {

    static final Duration KEY_TTL = Duration.ofDays(2);

    private final RedisTemplate<String, String> redisTemplate;
    private final Clock clock;
    private final int limit;

    public StyleIntentDailyLimiter(RedisTemplate<String, String> redisTemplate, Clock clock,
                                   @Value("${wearon.style-intent.daily-limit:30}") int limit) {
        this.redisTemplate = redisTemplate;
        this.clock = clock;
        this.limit = limit;
    }

    /** Counts this request; throws 429 STYLE_INTENT_LIMIT when it is over the daily limit. */
    public void acquire(UUID userId) {
        String key = key(userId, WearCalendar.today(clock));
        Long count;
        try {
            count = redisTemplate.opsForValue().increment(key);
            if (count != null && count == 1) {
                redisTemplate.expire(key, KEY_TTL);
            }
        } catch (RuntimeException e) {
            log.warn("style intent daily limit unavailable: {}", e.getClass().getSimpleName());
            return;
        }
        if (count != null && count > limit) {
            throw new CustomException(ErrorCode.STYLE_INTENT_LIMIT);
        }
    }

    static String key(UUID userId, LocalDate day) {
        return "style-intent:daily:" + userId + ":" + day;
    }
}
