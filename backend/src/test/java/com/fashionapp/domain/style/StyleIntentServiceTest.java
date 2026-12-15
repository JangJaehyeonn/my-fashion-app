package com.fashionapp.domain.style;

import com.fashionapp.domain.event.EventRecorder;
import com.fashionapp.domain.event.EventType;
import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
import com.fashionapp.infra.AiServerClient;
import com.fashionapp.infra.AiStyleIntentRequest;
import com.fashionapp.infra.AiStyleIntentResponse;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.UUID;

import static com.fashionapp.domain.vton.VtonStyleOption.PANTS_CUFFED;
import static com.fashionapp.domain.vton.VtonStyleOption.SLEEVES_ROLLED;
import static com.fashionapp.domain.vton.VtonStyleOption.TOP_TUCKED_IN;
import static com.fashionapp.domain.vton.VtonStyleOption.TOP_UNTUCKED;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyMap;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.BDDMockito.willThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;

@ExtendWith({MockitoExtension.class, OutputCaptureExtension.class})
class StyleIntentServiceTest {

    @Mock private StyleIntentDailyLimiter limiter;
    @Mock private AiServerClient aiServerClient;
    @Mock private EventRecorder eventRecorder;

    private final UUID userId = UUID.randomUUID();
    private StyleIntentService service;

    @BeforeEach
    void setUp() {
        service = new StyleIntentService(limiter, aiServerClient, eventRecorder);
    }

    private StyleIntentResponse resolve(String text) {
        return service.resolve(userId, new StyleIntentRequest(text));
    }

    @Test
    @DisplayName("규칙으로 고르면 AI 서버를 부르지 않고 matched=true")
    void rulesFirst() {
        StyleIntentResponse response = resolve("셔츠는 바지에 넣고 소매는 걷어줘");

        assertThat(response.options()).containsExactly(TOP_TUCKED_IN, SLEEVES_ROLLED);
        assertThat(response.matched()).isTrue();
        verifyNoInteractions(aiServerClient);
        verify(limiter).acquire(userId);
    }

    @Test
    @DisplayName("충돌하는 말('넣었다가 빼줘')은 뒤에 나온 TOP_UNTUCKED")
    void conflictLaterWins() {
        assertThat(resolve("넣었다가 빼줘").options()).containsExactly(TOP_UNTUCKED);
    }

    @Test
    @DisplayName("규칙으로 못 고르면 AI 선택값 중 허용 목록 안의 값만, 같은 묶음은 하나만 받는다")
    void aiPicksFilteredToAllowed() {
        given(aiServerClient.selectStyleIntent(any()))
                .willReturn(new AiStyleIntentResponse(Arrays.asList("SLEEVES_ROLLED", "MAKE_IT_COOL", null,
                        "TOP_UNTUCKED", "TOP_TUCKED_IN")));

        StyleIntentResponse response = resolve("멋있게 해줘");

        assertThat(response.options()).containsExactly(TOP_TUCKED_IN, SLEEVES_ROLLED);
        assertThat(response.matched()).isTrue();
        ArgumentCaptor<AiStyleIntentRequest> sent = ArgumentCaptor.forClass(AiStyleIntentRequest.class);
        verify(aiServerClient).selectStyleIntent(sent.capture());
        assertThat(sent.getValue().allowed()).containsExactly("TOP_TUCKED_IN", "TOP_UNTUCKED", "SLEEVES_ROLLED",
                "SLEEVES_LONG", "PANTS_CUFFED", "PANTS_LONG");
    }

    @Test
    @DisplayName("AI 서버가 실패·시간 초과면 matched=false와 빈 options")
    void aiFailureFallsBack() {
        given(aiServerClient.selectStyleIntent(any())).willThrow(new CustomException(ErrorCode.AI_SERVER_TIMEOUT));

        StyleIntentResponse response = resolve("멋있게 해줘");

        assertThat(response.options()).isEmpty();
        assertThat(response.matched()).isFalse();
        verify(eventRecorder).record(userId, EventType.STYLE_INTENT_USED, Map.of("matched", false));
    }

    @Test
    @DisplayName("AI가 목록 밖 값만 주면 matched=false")
    void aiOnlyUnknown() {
        given(aiServerClient.selectStyleIntent(any())).willReturn(new AiStyleIntentResponse(List.of("HAT_ON")));
        assertThat(resolve("모자 씌워줘").matched()).isFalse();
    }

    @Test
    @DisplayName("빈 문장·공백·61자 이상은 400 STYLE_INTENT_INVALID, 한도를 세지 않는다")
    void invalidText() {
        for (String text : new String[]{null, "", "   ", "가".repeat(61)}) {
            assertThatThrownBy(() -> resolve(text)).isInstanceOfSatisfying(CustomException.class,
                    e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.STYLE_INTENT_INVALID));
        }
        assertThat(ErrorCode.STYLE_INTENT_INVALID.getStatus().value()).isEqualTo(400);
        verifyNoInteractions(limiter, aiServerClient, eventRecorder);
        assertThat(resolve("단" + "가".repeat(59)).matched()).isTrue();
    }

    @Test
    @DisplayName("하루 한도를 넘으면 429 STYLE_INTENT_LIMIT, AI도 이벤트도 없다")
    void dailyLimit() {
        willThrow(new CustomException(ErrorCode.STYLE_INTENT_LIMIT)).given(limiter).acquire(userId);

        assertThatThrownBy(() -> resolve("멋있게 해줘")).isInstanceOfSatisfying(CustomException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.STYLE_INTENT_LIMIT));
        assertThat(ErrorCode.STYLE_INTENT_LIMIT.getStatus().value()).isEqualTo(429);
        verifyNoInteractions(aiServerClient);
        verify(eventRecorder, never()).record(any(), any(), anyMap());
    }

    @Test
    @DisplayName("문장은 이벤트 props·로그에 남지 않는다 (이벤트 props는 matched 하나뿐)")
    void sentenceNotRecorded(CapturedOutput output) {
        String secret = "비밀문장 셔츠는 넣고 단 접어줘";
        given(aiServerClient.selectStyleIntent(any())).willThrow(new CustomException(ErrorCode.AI_SERVER_ERROR));

        resolve(secret);
        resolve("비밀문장 아무거나");

        ArgumentCaptor<Map<String, ?>> props = ArgumentCaptor.forClass(Map.class);
        verify(eventRecorder, org.mockito.Mockito.times(2))
                .record(eq(userId), eq(EventType.STYLE_INTENT_USED), props.capture());
        assertThat(props.getAllValues()).allSatisfy(p -> assertThat(p).containsOnlyKeys("matched"));
        assertThat(output.getAll()).doesNotContain("비밀문장");
        assertThat(new StyleIntentRequest(secret).toString()).doesNotContain("비밀문장");
        assertThat(new AiStyleIntentRequest(secret, List.of()).toString()).doesNotContain("비밀문장");
        assertThat(resolve(secret).options()).containsExactly(TOP_TUCKED_IN, PANTS_CUFFED);
    }

    @Test
    @DisplayName("서비스는 저장소를 쓰지 않는다 — 문장을 DB에 남길 길이 없다")
    void noRepositoryDependency() {
        assertThat(Arrays.stream(StyleIntentService.class.getDeclaredFields()).map(f -> f.getType().getSimpleName()))
                .noneMatch(name -> name.endsWith("Repository"));
    }
}
