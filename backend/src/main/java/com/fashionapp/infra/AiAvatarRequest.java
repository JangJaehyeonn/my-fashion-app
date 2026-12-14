package com.fashionapp.infra;

/** FR-46: body of AI server POST /ai/avatar. Only codes and numbers, never user-written text. */
public record AiAvatarRequest(
        String gender,
        String ageGroup,
        int heightCm,
        int weightKg,
        String shoulder,
        String belly,
        String hair,
        String faceMood,
        String skinTone,
        String build,
        int count
) {
}
