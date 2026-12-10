package com.fashionapp.domain.auth;

import com.fashionapp.domain.auth.EmailCodeStore.Purpose;
import com.fashionapp.domain.auth.EmailCodeStore.Result;
import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
import com.fashionapp.support.IntegrationTest;
import com.fashionapp.support.MutableClock;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.data.redis.core.RedisTemplate;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** FR-38 인증번호 유효 시간·오답 횟수와 메일 발송 제한 (실제 Redis, 고정 시계를 앞으로 돌려 가며 확인) */
class EmailCodePolicyIntegrationTest extends IntegrationTest {

    private static final String CODE = "482913";

    @Autowired RedisTemplate<String, String> redisTemplate;

    // 2026-12-10 14:00 UTC = 23:00 KST (1시간 뒤 한국 날짜가 바뀜)
    private final MutableClock clock = new MutableClock(Instant.parse("2026-12-10T14:00:00Z"), ZoneOffset.UTC);
    private final EmailCodeGenerator fixedGenerator = new EmailCodeGenerator() {
        @Override
        public String next() {
            return CODE;
        }
    };
    private final List<String> subjects = new ArrayList<>();

    @AfterEach
    void cleanUp() {
        for (String subject : subjects) {
            for (Purpose purpose : Purpose.values()) {
                redisTemplate.delete(EmailCodeStore.key(purpose, subject));
            }
            redisTemplate.delete(redisTemplate.keys("email:*" + EmailCodeRules.sha256(subject) + "*"));
        }
    }

    private String newSubject() {
        String subject = "p" + UUID.randomUUID() + "@example.com";
        subjects.add(subject);
        return subject;
    }

    private EmailCodeStore store() {
        return new EmailCodeStore(redisTemplate, fixedGenerator, clock);
    }

    @Test
    @DisplayName("맞는 인증번호는 한 번만 쓸 수 있다")
    void correctCodeIsSingleUse() {
        String email = newSubject();
        EmailCodeStore store = store();
        assertThat(store.issue(Purpose.SIGNUP, email)).isEqualTo(CODE);

        assertThat(store.verify(Purpose.SIGNUP, email, CODE)).isEqualTo(Result.OK);
        assertThat(store.verify(Purpose.SIGNUP, email, CODE)).isEqualTo(Result.EXPIRED);
    }

    @Test
    @DisplayName("Redis에는 인증번호 원문이 아니라 해시만 저장된다")
    void storesOnlyHash() {
        String email = newSubject();
        store().issue(Purpose.SIGNUP, email);

        Map<Object, Object> entry = redisTemplate.opsForHash().entries(EmailCodeStore.key(Purpose.SIGNUP, email));
        assertThat(entry).containsKey("hash");
        assertThat(entry.values()).allSatisfy(v -> assertThat(v.toString()).doesNotContain(CODE));
        assertThat(EmailCodeStore.key(Purpose.SIGNUP, email)).doesNotContain(email);
    }

    @Test
    @DisplayName("10분이 지나면 맞는 인증번호도 쓸 수 없다 (9분 59초까지는 된다)")
    void expiresAfterTenMinutes() {
        String a = newSubject();
        String b = newSubject();
        EmailCodeStore store = store();
        store.issue(Purpose.SIGNUP, a);
        store.issue(Purpose.SIGNUP, b);

        clock.advance(Duration.ofMinutes(9).plusSeconds(59));
        assertThat(store.verify(Purpose.SIGNUP, a, CODE)).isEqualTo(Result.OK);

        clock.advance(Duration.ofSeconds(1));
        assertThat(store.verify(Purpose.SIGNUP, b, CODE)).isEqualTo(Result.EXPIRED);
    }

    @Test
    @DisplayName("5번 틀리면 맞는 인증번호도 쓸 수 없다 (4번 틀린 뒤에는 된다)")
    void invalidAfterFiveWrongTries() {
        String a = newSubject();
        String b = newSubject();
        EmailCodeStore store = store();
        store.issue(Purpose.SIGNUP, a);
        store.issue(Purpose.SIGNUP, b);

        for (int i = 0; i < 4; i++) {
            assertThat(store.verify(Purpose.SIGNUP, a, "000000")).isEqualTo(Result.WRONG);
        }
        assertThat(store.verify(Purpose.SIGNUP, a, CODE)).isEqualTo(Result.OK);

        for (int i = 0; i < 5; i++) {
            assertThat(store.verify(Purpose.SIGNUP, b, "000000")).isEqualTo(Result.WRONG);
        }
        assertThat(store.verify(Purpose.SIGNUP, b, CODE)).isEqualTo(Result.EXPIRED);
    }

    @Test
    @DisplayName("목적이 다르면 같은 대상이어도 인증번호를 쓸 수 없다")
    void purposeIsSeparate() {
        String email = newSubject();
        store().issue(Purpose.SIGNUP, email);
        assertThat(store().verify(Purpose.RESET, email, CODE)).isEqualTo(Result.EXPIRED);
    }

    @Test
    @DisplayName("같은 이메일은 1분에 한 번만 보낼 수 있다")
    void oncePerMinute() {
        String email = newSubject();
        EmailSendLimiter limiter = new EmailSendLimiter(redisTemplate, clock);
        String ip = randomIp();

        limiter.acquire(email, ip);
        clock.advance(Duration.ofSeconds(59));
        assertLimited(() -> limiter.acquire(email, ip), ErrorCode.EMAIL_SEND_TOO_SOON);

        clock.advance(Duration.ofSeconds(1));
        assertThatCode(() -> limiter.acquire(email, ip)).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("같은 이메일은 하루(한국 날짜) 10번까지, 다음 날 다시 된다")
    void tenPerDayPerEmail() {
        // 한국 날짜 2026-12-11 00:00이 되기 전에 10번을 다 쓰도록 하루 시작에 가깝게 맞춘다
        MutableClock morning = new MutableClock(Instant.parse("2026-12-09T15:00:00Z"), ZoneOffset.UTC);
        String email = newSubject();
        EmailSendLimiter limiter = new EmailSendLimiter(redisTemplate, morning);

        for (int i = 0; i < 10; i++) {
            limiter.acquire(email, randomIp());
            morning.advance(Duration.ofMinutes(1));
        }
        assertLimited(() -> limiter.acquire(email, randomIp()), ErrorCode.EMAIL_SEND_LIMIT);

        morning.advance(Duration.ofDays(1));
        assertThatCode(() -> limiter.acquire(email, randomIp())).doesNotThrowAnyException();
    }

    @Test
    @DisplayName("같은 IP는 하루 30번까지")
    void thirtyPerDayPerIp() {
        EmailSendLimiter limiter = new EmailSendLimiter(redisTemplate, clock);
        String ip = randomIp();
        subjects.add(ip);
        for (int i = 0; i < 30; i++) {
            limiter.acquire(newSubject(), ip);
        }
        assertLimited(() -> limiter.acquire(newSubject(), ip), ErrorCode.EMAIL_SEND_LIMIT);
        assertThat(ErrorCode.EMAIL_SEND_LIMIT.getStatus().value()).isEqualTo(429);
    }

    private static void assertLimited(Runnable call, ErrorCode expected) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(CustomException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(expected));
    }

    private static String randomIp() {
        return "10." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250);
    }
}
