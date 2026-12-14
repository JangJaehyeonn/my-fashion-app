package com.fashionapp.domain.avatar;

/** FR-46: POST /api/avatar/candidates body. Values are checked by {@link AvatarSpec#from}. */
public record AvatarCandidateRequest(
        String gender,
        String ageGroup,
        Integer heightCm,
        Integer weightKg,
        String shoulder,
        String belly,
        String hair,
        String faceMood,
        String skinTone
) {
}
