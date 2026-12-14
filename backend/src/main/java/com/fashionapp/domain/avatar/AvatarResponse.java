package com.fashionapp.domain.avatar;

import java.util.UUID;

/** FR-46: the user's chosen avatar. */
public record AvatarResponse(
        UUID id,
        String imageUrl,
        String gender,
        String ageGroup,
        Integer heightCm,
        Integer weightKg,
        String shoulder,
        String belly,
        String hair,
        String faceMood,
        String skinTone,
        AvatarBuild build,
        String bodyDescription
) {
    static AvatarResponse of(Avatar avatar, String imageUrl) {
        AvatarBuild build = avatar.buildValue();
        return new AvatarResponse(avatar.getId(), imageUrl, avatar.getGender(), avatar.getAgeGroup(),
                avatar.getHeightCm(), avatar.getWeightKg(), avatar.getShoulder(), avatar.getBelly(), avatar.getHair(),
                avatar.getFaceMood(), avatar.getSkinTone(), build,
                build == null ? null : AvatarBodyRules.bodyDescription(build, avatar.getShoulder(), avatar.getBelly()));
    }
}
