package com.fashionapp.domain.style;

import com.fashionapp.domain.vton.VtonStyleOption;

import java.util.Collection;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * FR-51: picks wearing options (FR-50) from a sentence with a fixed word table. Deterministic: no clock, no random.
 * Whitespace is ignored on both sides, so "롤 업" matches "롤업" and "밖으로빼" matches "밖으로 빼".
 * When both options of one group are named, the one mentioned last wins ("넣었다가 빼줘" → TOP_UNTUCKED).
 */
public final class StyleIntentRules {

    // "빼" covers "빼줘"/"빼 입어" (the requirement's conflict example); "밖으로 빼" is kept for readability.
    static final Map<VtonStyleOption, List<String>> WORDS = Map.of(
            VtonStyleOption.TOP_TUCKED_IN, List.of("넣"),
            VtonStyleOption.TOP_UNTUCKED, List.of("밖으로 빼", "꺼내", "빼"),
            VtonStyleOption.SLEEVES_ROLLED, List.of("걷", "올려", "롤업"),
            VtonStyleOption.SLEEVES_LONG, List.of("내려", "길게"),
            VtonStyleOption.PANTS_CUFFED, List.of("접어", "단"),
            VtonStyleOption.PANTS_LONG, List.of("그대로"));

    private StyleIntentRules() {
    }

    /** Options named in [text], at most one per group, in canonical (declaration) order. Empty when none. */
    public static List<VtonStyleOption> pick(String text) {
        String compact = compact(text);
        Map<VtonStyleOption, Integer> lastPosition = new EnumMap<>(VtonStyleOption.class);
        WORDS.forEach((option, words) -> {
            int position = words.stream().mapToInt(word -> compact.lastIndexOf(compact(word))).max().orElse(-1);
            if (position >= 0) {
                lastPosition.put(option, position);
            }
        });
        return latestPerGroup(lastPosition);
    }

    /** One option per group (the given order: later beats earlier), returned in canonical order. */
    public static List<VtonStyleOption> onePerGroup(Collection<VtonStyleOption> options) {
        Map<VtonStyleOption, Integer> order = new EnumMap<>(VtonStyleOption.class);
        int index = 0;
        for (VtonStyleOption option : options) {
            order.put(option, index++);
        }
        return latestPerGroup(order);
    }

    private static List<VtonStyleOption> latestPerGroup(Map<VtonStyleOption, Integer> positions) {
        Map<VtonStyleOption.Group, VtonStyleOption> chosen = new LinkedHashMap<>();
        positions.forEach((option, position) -> chosen.merge(option.group(), option,
                (current, candidate) -> positions.get(candidate) > positions.get(current) ? candidate : current));
        return chosen.values().stream().sorted().toList();
    }

    private static String compact(String text) {
        return text == null ? "" : text.replaceAll("\\s+", "");
    }
}
