package com.fashionapp.domain.style;

import com.fashionapp.domain.event.EventRecorder;
import com.fashionapp.domain.event.EventType;
import com.fashionapp.domain.vton.VtonStyleOption;
import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
import com.fashionapp.infra.AiServerClient;
import com.fashionapp.infra.AiStyleIntentRequest;
import com.fashionapp.infra.AiStyleIntentResponse;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;

import java.util.Arrays;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.UUID;

/**
 * FR-51: sentence → FR-50 wearing options. Rules first ({@link StyleIntentRules}); only when they pick nothing the AI
 * server chooses among the six names, and anything outside them is dropped. An AI failure answers with the rule
 * result (matched=false). The sentence is never stored, logged or put in event props, and this does not use the
 * weekly fitting counts — only its own daily limit.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class StyleIntentService {

    static final int MAX_LENGTH = 60;
    static final List<String> ALLOWED = Arrays.stream(VtonStyleOption.values()).map(Enum::name).toList();

    private final StyleIntentDailyLimiter limiter;
    private final AiServerClient aiServerClient;
    private final EventRecorder eventRecorder;

    public StyleIntentResponse resolve(UUID userId, StyleIntentRequest request) {
        String text = validText(request);
        limiter.acquire(userId);
        List<VtonStyleOption> options = StyleIntentRules.pick(text);
        if (options.isEmpty()) {
            options = askAi(text);
        }
        StyleIntentResponse response = StyleIntentResponse.of(options);
        eventRecorder.record(userId, EventType.STYLE_INTENT_USED, Map.of("matched", response.matched()));
        return response;
    }

    private static String validText(StyleIntentRequest request) {
        String text = request == null || request.text() == null ? "" : request.text().strip();
        if (text.isEmpty() || text.codePointCount(0, text.length()) > MAX_LENGTH) {
            throw new CustomException(ErrorCode.STYLE_INTENT_INVALID);
        }
        return text;
    }

    private List<VtonStyleOption> askAi(String text) {
        try {
            AiStyleIntentResponse response = aiServerClient.selectStyleIntent(new AiStyleIntentRequest(text, ALLOWED));
            return allowedOnly(response == null ? null : response.options());
        } catch (RuntimeException e) {
            // Already logged by type in AiServerClient; fall back to the (empty) rule result
            log.debug("style intent AI fallback: {}", e.getClass().getSimpleName());
            return List.of();
        }
    }

    /** Keeps known option names only, then one per group (a later pick beats an earlier one of the same group). */
    static List<VtonStyleOption> allowedOnly(Collection<String> names) {
        if (names == null) {
            return List.of();
        }
        List<VtonStyleOption> known = names.stream()
                .filter(Objects::nonNull)
                .filter(ALLOWED::contains)
                .map(VtonStyleOption::valueOf)
                .toList();
        return StyleIntentRules.onePerGroup(known);
    }
}
