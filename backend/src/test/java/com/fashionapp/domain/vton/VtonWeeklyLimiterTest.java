package com.fashionapp.domain.vton;

import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.mockito.junit.jupiter.MockitoSettings;
import org.mockito.quality.Strictness;
import org.springframework.data.redis.RedisConnectionFailureException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.data.redis.core.ValueOperations;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatCode;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
@MockitoSettings(strictness = Strictness.LENIENT)
class VtonWeeklyLimiterTest {

    // 2026-12-13 14:59:59 UTC = 2026-12-13 (Sun) 23:59:59 KST, the last second of the week starting Mon 12-07
    private static final Clock SUNDAY_NIGHT = Clock.fixed(Instant.parse("2026-12-13T14:59:59Z"), ZoneOffset.UTC);
    // 2026-12-13 15:00 UTC = 2026-12-14 (Mon) 00:00 KST
    private static final Clock MONDAY_MIDNIGHT = Clock.fixed(Instant.parse("2026-12-13T15:00:00Z"), ZoneOffset.UTC);

    @Mock private RedisTemplate<String, String> redisTemplate;
    @Mock private ValueOperations<String, String> ops;

    private final Map<String, Long> counters = new HashMap<>();
    private final UUID userId = UUID.randomUUID();

    @BeforeEach
    void setUp() {
        given(redisTemplate.opsForValue()).willReturn(ops);
        given(ops.increment(anyString())).willAnswer(inv -> counters.merge(inv.getArgument(0), 1L, Long::sum));
        given(ops.get(anyString())).willAnswer(inv -> {
            Long count = counters.get(inv.<String>getArgument(0));
            return count == null ? null : String.valueOf(count);
        });
    }

    @Test
    @DisplayName("한 주에 3번 성공하면 남은 횟수 0이고 다음 확인은 429 VTON_WEEKLY_LIMIT")
    void fourthIsRejectedWithinTheWeek() {
        VtonWeeklyLimiter limiter = new VtonWeeklyLimiter(redisTemplate, SUNDAY_NIGHT, 3);
        assertThat(limiter.remaining(userId)).isEqualTo(3);

        assertThat(limiter.consume(userId)).isEqualTo(2);
        assertThat(limiter.consume(userId)).isEqualTo(1);
        limiter.checkAvailable(userId);
        assertThat(limiter.consume(userId)).isEqualTo(0);

        assertThatThrownBy(() -> limiter.checkAvailable(userId)).isInstanceOfSatisfying(CustomException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VTON_WEEKLY_LIMIT));
        assertThat(ErrorCode.VTON_WEEKLY_LIMIT.getStatus().value()).isEqualTo(429);
        assertThat(ErrorCode.VTON_WEEKLY_LIMIT.getMessage())
                .isEqualTo("이번 주 가상 피팅을 다 썼어요. 다음 주 월요일에 다시 쓸 수 있어요.");
    }

    @Test
    @DisplayName("일요일 밤에 한도를 다 써도 월요일 0시(한국 시간)에는 다시 3회가 열린다")
    void resetsOnMondayMidnightSeoul() {
        VtonWeeklyLimiter sunday = new VtonWeeklyLimiter(redisTemplate, SUNDAY_NIGHT, 3);
        for (int i = 0; i < 3; i++) {
            sunday.consume(userId);
        }
        assertThatThrownBy(() -> sunday.checkAvailable(userId)).isInstanceOf(CustomException.class);

        VtonWeeklyLimiter monday = new VtonWeeklyLimiter(redisTemplate, MONDAY_MIDNIGHT, 3);
        assertThatCode(() -> monday.checkAvailable(userId)).doesNotThrowAnyException();
        assertThat(monday.remaining(userId)).isEqualTo(3);
        assertThat(counters).containsOnlyKeys("vton:weekly:" + userId + ":2026-12-07");
    }

    @Test
    @DisplayName("키는 사용자와 그 주 월요일로 나뉘고, 첫 성공 때만 만료(8일)를 건다")
    void keyIsPerUserAndWeek() {
        VtonWeeklyLimiter limiter = new VtonWeeklyLimiter(redisTemplate, MONDAY_MIDNIGHT, 3);
        limiter.consume(userId);
        limiter.consume(userId);
        new VtonWeeklyLimiter(redisTemplate, MONDAY_MIDNIGHT, 3).consume(UUID.randomUUID());

        String key = "vton:weekly:" + userId + ":2026-12-14";
        assertThat(counters.get(key)).isEqualTo(2L);
        assertThat(counters).hasSize(2);
        verify(redisTemplate, times(1)).expire(key, VtonWeeklyLimiter.KEY_TTL);
    }

    @Test
    @DisplayName("확인만으로는 횟수를 쓰지 않는다")
    void checkDoesNotCount() {
        VtonWeeklyLimiter limiter = new VtonWeeklyLimiter(redisTemplate, MONDAY_MIDNIGHT, 3);
        for (int i = 0; i < 5; i++) {
            limiter.checkAvailable(userId);
        }
        assertThat(limiter.remaining(userId)).isEqualTo(3);
    }

    @Test
    @DisplayName("Redis가 죽어 있으면 막지 않고 남은 횟수는 모름(null)")
    void redisDownAllows() {
        given(ops.get(anyString())).willThrow(new RedisConnectionFailureException("down"));
        given(ops.increment(anyString())).willThrow(new RedisConnectionFailureException("down"));
        VtonWeeklyLimiter limiter = new VtonWeeklyLimiter(redisTemplate, MONDAY_MIDNIGHT, 3);

        assertThatCode(() -> limiter.checkAvailable(userId)).doesNotThrowAnyException();
        assertThat(limiter.remaining(userId)).isNull();
        assertThat(limiter.consume(userId)).isNull();
    }
}
