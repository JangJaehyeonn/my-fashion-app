package com.fashionapp.domain.avatar;

import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;

import java.util.Set;

/**
 * FR-46: validated avatar options. Required: gender, ageGroup, heightCm (140–210), weightKg (35–150).
 * Optional values default to NORMAL / NORMAL / SHORT / SOFT / MEDIUM. Anything else → 400 AVATAR_INVALID.
 */
public record AvatarSpec(
        String gender,
        String ageGroup,
        int heightCm,
        int weightKg,
        String shoulder,
        String belly,
        String hair,
        String faceMood,
        String skinTone
) {

    static final Set<String> GENDERS = Set.of("MALE", "FEMALE");
    static final Set<String> AGE_GROUPS = Set.of("20S", "30S", "40S", "50S");
    static final Set<String> SHOULDERS = Set.of("NARROW", "NORMAL", "BROAD");
    static final Set<String> BELLIES = Set.of("FLAT", "NORMAL", "ROUND");
    static final Set<String> HAIRS = Set.of("SHORT", "TWO_BLOCK", "PERM", "LONG", "BUZZ");
    static final Set<String> FACE_MOODS = Set.of("SOFT", "CHIC", "BRIGHT");
    static final Set<String> SKIN_TONES = Set.of("LIGHT", "MEDIUM", "DEEP");

    public static final int MIN_HEIGHT = 140;
    public static final int MAX_HEIGHT = 210;
    public static final int MIN_WEIGHT = 35;
    public static final int MAX_WEIGHT = 150;

    public static AvatarSpec from(AvatarCandidateRequest req) {
        if (req == null) {
            throw invalid();
        }
        return new AvatarSpec(
                required(req.gender(), GENDERS),
                required(req.ageGroup(), AGE_GROUPS),
                inRange(req.heightCm(), MIN_HEIGHT, MAX_HEIGHT),
                inRange(req.weightKg(), MIN_WEIGHT, MAX_WEIGHT),
                optional(req.shoulder(), SHOULDERS, "NORMAL"),
                optional(req.belly(), BELLIES, "NORMAL"),
                optional(req.hair(), HAIRS, "SHORT"),
                optional(req.faceMood(), FACE_MOODS, "SOFT"),
                optional(req.skinTone(), SKIN_TONES, "MEDIUM"));
    }

    public AvatarBuild build() {
        return AvatarBodyRules.build(heightCm, weightKg);
    }

    public String bodyDescription() {
        return AvatarBodyRules.bodyDescription(build(), shoulder, belly);
    }

    private static String required(String value, Set<String> allowed) {
        if (value == null || !allowed.contains(value)) {
            throw invalid();
        }
        return value;
    }

    private static String optional(String value, Set<String> allowed, String fallback) {
        return value == null ? fallback : required(value, allowed);
    }

    private static int inRange(Integer value, int min, int max) {
        if (value == null || value < min || value > max) {
            throw invalid();
        }
        return value;
    }

    private static CustomException invalid() {
        return new CustomException(ErrorCode.AVATAR_INVALID);
    }
}
