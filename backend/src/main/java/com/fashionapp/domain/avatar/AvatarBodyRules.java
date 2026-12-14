package com.fashionapp.domain.avatar;

/**
 * FR-46: deterministic body rules. BMI = kg / m²; below 18.5 SLIM, below 23 LEAN, below 25 AVERAGE, below 30 STOCKY,
 * otherwise HEAVY. Compared in exact integer arithmetic (kg·100000 vs threshold·10·cm²) so boundaries never drift.
 */
public final class AvatarBodyRules {

    // BMI thresholds × 10
    private static final int[] THRESHOLDS_X10 = {185, 230, 250, 300};
    private static final AvatarBuild[] BUILDS = {
            AvatarBuild.SLIM, AvatarBuild.LEAN, AvatarBuild.AVERAGE, AvatarBuild.STOCKY
    };

    private AvatarBodyRules() {}

    public static AvatarBuild build(int heightCm, int weightKg) {
        long scaledWeight = weightKg * 100_000L;
        long heightSquared = (long) heightCm * heightCm;
        for (int i = 0; i < THRESHOLDS_X10.length; i++) {
            if (scaledWeight < THRESHOLDS_X10[i] * heightSquared) {
                return BUILDS[i];
            }
        }
        return AvatarBuild.HEAVY;
    }

    /** Shoulder word first, then belly word, then the build label. NORMAL adds nothing. */
    public static String bodyDescription(AvatarBuild build, String shoulder, String belly) {
        return shoulderPrefix(shoulder) + bellyPrefix(belly) + build.getLabel();
    }

    private static String shoulderPrefix(String shoulder) {
        if ("BROAD".equals(shoulder)) {
            return "어깨 넓은 ";
        }
        return "NARROW".equals(shoulder) ? "어깨 좁은 " : "";
    }

    private static String bellyPrefix(String belly) {
        if ("ROUND".equals(belly)) {
            return "배가 조금 나온 ";
        }
        return "FLAT".equals(belly) ? "배가 납작한 " : "";
    }
}
