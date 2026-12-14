package com.fashionapp.domain.avatar;

import lombok.Getter;
import lombok.RequiredArgsConstructor;

/** FR-46: body build decided by BMI (see {@link AvatarBodyRules}). */
@Getter
@RequiredArgsConstructor
public enum AvatarBuild {
    SLIM("마른 체형"),
    LEAN("날씬한 보통 체형"),
    AVERAGE("탄탄한 보통 체형"),
    STOCKY("다부진 체형"),
    HEAVY("큰 체형");

    private final String label;
}
