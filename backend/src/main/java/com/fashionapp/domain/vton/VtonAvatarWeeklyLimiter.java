package com.fashionapp.domain.vton;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.util.UUID;

/**
 * FR-47: avatar outfit fittings are counted apart from own-photo fittings — {@code limit} successes per user per
 * Korean week ({@code WEARON_VTON_AVATAR_WEEKLY_LIMIT}, default 20), Redis {@code vton:avatar-weekly:{userId}:{monday}}.
 * Same rules as {@link VtonWeeklyLimiter}: only successes count, over the limit is 429 VTON_WEEKLY_LIMIT, and a Redis
 * failure allows the request with an unknown (null) remaining count.
 */
@Component
public class VtonAvatarWeeklyLimiter {

    private final VtonWeeklyLimiter counter;

    public VtonAvatarWeeklyLimiter(RedisTemplate<String, String> redisTemplate, Clock clock,
                                   @Value("${wearon.vton.avatar-weekly-limit:20}") int limit) {
        this.counter = VtonWeeklyLimiter.forAvatar(redisTemplate, clock, limit);
    }

    public Integer remaining(UUID userId) {
        return counter.remaining(userId);
    }

    public void checkAvailable(UUID userId) {
        counter.checkAvailable(userId);
    }

    public Integer consume(UUID userId) {
        return counter.consume(userId);
    }
}
