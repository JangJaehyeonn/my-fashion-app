package com.fashionapp.domain.auth;

import org.springframework.data.redis.core.HashOperations;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Component;

import java.security.MessageDigest;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Duration;
import java.util.Map;

/**
 * FR-38: issued verification codes in Redis, hash {@code email:code:{purpose}:{sha256(subject)}} with
 * {@code hash} (SHA-256 of salt + code — never the code itself), {@code salt}, {@code at} (issue time, epoch ms
 * from the injected clock) and {@code wrong} (wrong tries). The subject is the email or the user id; it is hashed
 * so Redis keys hold no address.
 *
 * <p>Validity is judged from {@code at} and the clock (10 minutes), not from the Redis TTL, so a fixed clock decides it
 * in tests; the TTL only cleans up. A new code replaces the previous one.
 */
@Component
public class EmailCodeStore {

    public enum Purpose { SIGNUP, REGISTER, RESET }

    public enum Result { OK, WRONG, EXPIRED }

    // Extra minute so a code is still readable (and reported as expired) right at the 10-minute edge
    static final Duration KEY_TTL = EmailCodeRules.CODE_TTL.plusMinutes(1);

    private final RedisTemplate<String, String> redisTemplate;
    private final EmailCodeGenerator generator;
    private final Clock clock;

    public EmailCodeStore(RedisTemplate<String, String> redisTemplate, EmailCodeGenerator generator, Clock clock) {
        this.redisTemplate = redisTemplate;
        this.generator = generator;
        this.clock = clock;
    }

    /** Creates a new code for the subject (replacing any previous one) and returns it for the mail body. */
    public String issue(Purpose purpose, String subject) {
        String code = generator.next();
        String salt = generator.salt();
        String key = key(purpose, subject);
        redisTemplate.delete(key);
        hash().putAll(key, Map.of(
                "hash", digest(salt, code),
                "salt", salt,
                "at", Long.toString(clock.millis()),
                "wrong", "0"));
        redisTemplate.expire(key, KEY_TTL);
        return code;
    }

    /** Checks a code. A correct code is used up; the 5th wrong try or an expired code deletes it. */
    public Result verify(Purpose purpose, String subject, String code) {
        String key = key(purpose, subject);
        Map<String, String> entry = hash().entries(key);
        if (entry == null || entry.get("hash") == null) {
            return Result.EXPIRED;
        }
        long issuedAt = Long.parseLong(entry.get("at"));
        if (clock.millis() - issuedAt >= EmailCodeRules.CODE_TTL.toMillis()) {
            redisTemplate.delete(key);
            return Result.EXPIRED;
        }
        boolean matches = EmailCodeRules.isCodeFormat(code) && MessageDigest.isEqual(
                digest(entry.get("salt"), code).getBytes(StandardCharsets.UTF_8),
                entry.get("hash").getBytes(StandardCharsets.UTF_8));
        if (matches) {
            redisTemplate.delete(key);
            return Result.OK;
        }
        Long wrong = hash().increment(key, "wrong", 1);
        if (wrong != null && wrong >= EmailCodeRules.MAX_WRONG_ATTEMPTS) {
            redisTemplate.delete(key);
        }
        return Result.WRONG;
    }

    public void discard(Purpose purpose, String subject) {
        redisTemplate.delete(key(purpose, subject));
    }

    static String key(Purpose purpose, String subject) {
        return "email:code:" + purpose.name() + ":" + EmailCodeRules.sha256(subject);
    }

    private static String digest(String salt, String code) {
        return EmailCodeRules.sha256(salt + ":" + code);
    }

    private HashOperations<String, String, String> hash() {
        return redisTemplate.opsForHash();
    }
}
