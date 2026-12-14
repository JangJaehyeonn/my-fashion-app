package com.fashionapp.domain.event;

import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Set;

/**
 * FR-43 POST /api/events/share-card body: {"kind": "WEEK" | "SITUATION", "ratio": "FEED" | "STORY", "recordedDays": 4}.
 * FR-48 adds the avatar meme cards: kind "AVATAR_WEEK" | "AVATAR_SITUATION".
 * Only these whitelisted values reach the event; no nickname, height, weight, location, weather or photo path.
 */
public record ShareCardCreatedRequest(String kind, String ratio, Integer recordedDays) {

    static final Set<String> KINDS = Set.of("WEEK", "SITUATION", "AVATAR_WEEK", "AVATAR_SITUATION");
    static final Set<String> RATIOS = Set.of("FEED", "STORY");

    public Map<String, Object> props() {
        Map<String, Object> props = new LinkedHashMap<>();
        String parsedKind = pick(kind, KINDS);
        if (parsedKind != null) {
            props.put("kind", parsedKind);
        }
        String parsedRatio = pick(ratio, RATIOS);
        if (parsedRatio != null) {
            props.put("ratio", parsedRatio);
        }
        if (recordedDays != null && recordedDays >= 0 && recordedDays <= 7) {
            props.put("recordedDays", recordedDays);
        }
        return props;
    }

    private static String pick(String value, Set<String> allowed) {
        if (value == null) {
            return null;
        }
        String upper = value.trim().toUpperCase();
        return allowed.contains(upper) ? upper : null;
    }
}
