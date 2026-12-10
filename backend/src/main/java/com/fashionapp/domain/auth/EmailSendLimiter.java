package com.fashionapp.domain.auth;

import com.fashionapp.domain.wear.WearCalendar;
import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;

/**
 * FR-38: limits mail sending — one email at most once a minute and {@value EmailCodeRules#DAILY_PER_EMAIL} times a Korean
 * day, one client IP {@value EmailCodeRules#DAILY_PER_IP} times a day. Every mail request counts, whether or not an account
 * exists, so the limit itself does not tell who has signed up. Keys hold SHA-256 of the email / IP, never the raw value:
 * <ul>
 *   <li>{@code email:last:{hash}} — epoch ms of the last send (compared with the injected clock)</li>
 *   <li>{@code email:day:{hash}:{yyyy-MM-dd}}, {@code email:ip:{hash}:{yyyy-MM-dd}} — daily counters</li>
 * </ul>
 * Unlike the purchase limit this one is a security boundary, so a Redis failure fails the request (500).
 */
@Component
public class EmailSendLimiter {

    static final Duration DAY_KEY_TTL = Duration.ofDays(2);

    private final RedisTemplate<String, String> redisTemplate;
    private final Clock clock;

    public EmailSendLimiter(RedisTemplate<String, String> redisTemplate, Clock clock) {
        this.redisTemplate = redisTemplate;
        this.clock = clock;
    }

    /** Counts one send for the email and IP; throws 429 when a limit is reached (nothing is counted then). */
    public void acquire(String normalizedEmail, String clientIp) {
        String emailHash = EmailCodeRules.sha256(normalizedEmail);
        String ipHash = EmailCodeRules.sha256(clientIp == null ? "" : clientIp);
        LocalDate today = WearCalendar.today(clock);
        long now = clock.millis();

        String last = redisTemplate.opsForValue().get(lastKey(emailHash));
        if (last != null && now - Long.parseLong(last) < EmailCodeRules.RESEND_INTERVAL.toMillis()) {
            throw new CustomException(ErrorCode.EMAIL_SEND_TOO_SOON);
        }
        String emailDay = dayKey(emailHash, today);
        String ipDay = ipKey(ipHash, today);
        if (count(emailDay) >= EmailCodeRules.DAILY_PER_EMAIL || count(ipDay) >= EmailCodeRules.DAILY_PER_IP) {
            throw new CustomException(ErrorCode.EMAIL_SEND_LIMIT);
        }
        redisTemplate.opsForValue().set(lastKey(emailHash), Long.toString(now), EmailCodeRules.RESEND_INTERVAL);
        increment(emailDay);
        increment(ipDay);
    }

    private long count(String key) {
        String value = redisTemplate.opsForValue().get(key);
        return value == null ? 0 : Long.parseLong(value);
    }

    private void increment(String key) {
        Long count = redisTemplate.opsForValue().increment(key);
        if (count != null && count == 1) {
            redisTemplate.expire(key, DAY_KEY_TTL);
        }
    }

    static String lastKey(String emailHash) {
        return "email:last:" + emailHash;
    }

    static String dayKey(String emailHash, LocalDate day) {
        return "email:day:" + emailHash + ":" + day;
    }

    static String ipKey(String ipHash, LocalDate day) {
        return "email:ip:" + ipHash + ":" + day;
    }
}
