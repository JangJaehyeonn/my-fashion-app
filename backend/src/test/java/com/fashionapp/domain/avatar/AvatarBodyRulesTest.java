package com.fashionapp.domain.avatar;

import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AvatarBodyRulesTest {

    @ParameterizedTest(name = "{0}cm {1}kg → {2}")
    @CsvSource({
            // exact boundaries at 200cm (4 m²): 74kg = 18.5, 92kg = 23, 100kg = 25, 120kg = 30
            "200, 73, SLIM",
            "200, 74, LEAN",
            "200, 91, LEAN",
            "200, 92, AVERAGE",
            "200, 99, AVERAGE",
            "200, 100, STOCKY",
            "200, 119, STOCKY",
            "200, 120, HEAVY",
            // 183cm 80kg = 23.89 → AVERAGE, 170cm 60kg = 20.76 → LEAN (acceptance examples)
            "183, 80, AVERAGE",
            "170, 60, LEAN",
            "160, 45, SLIM",
            "175, 90, STOCKY",
            "160, 100, HEAVY",
    })
    @DisplayName("BMI 경계 18.5·23·25·30에서 체형이 결정적으로 정해진다")
    void buildByBmi(int heightCm, int weightKg, AvatarBuild expected) {
        assertThat(AvatarBodyRules.build(heightCm, weightKg)).isEqualTo(expected);
        assertThat(AvatarBodyRules.build(heightCm, weightKg)).isEqualTo(expected);
    }

    @Test
    @DisplayName("앞말은 어깨 → 배 순서로 붙고 NORMAL은 붙지 않는다")
    void descriptionPrefixOrder() {
        assertThat(AvatarBodyRules.bodyDescription(AvatarBuild.AVERAGE, "BROAD", "NORMAL"))
                .isEqualTo("어깨 넓은 탄탄한 보통 체형");
        assertThat(AvatarBodyRules.bodyDescription(AvatarBuild.LEAN, "NORMAL", "NORMAL"))
                .isEqualTo("날씬한 보통 체형");
        assertThat(AvatarBodyRules.bodyDescription(AvatarBuild.STOCKY, "NARROW", "ROUND"))
                .isEqualTo("어깨 좁은 배가 조금 나온 다부진 체형");
        assertThat(AvatarBodyRules.bodyDescription(AvatarBuild.SLIM, "NORMAL", "FLAT"))
                .isEqualTo("배가 납작한 마른 체형");
        assertThat(AvatarBodyRules.bodyDescription(AvatarBuild.HEAVY, "BROAD", "FLAT"))
                .isEqualTo("어깨 넓은 배가 납작한 큰 체형");
    }

    @Test
    @DisplayName("선택 값이 없으면 기본값(NORMAL·NORMAL·SHORT·SOFT·MEDIUM)으로 채운다")
    void defaults() {
        AvatarSpec spec = AvatarSpec.from(new AvatarCandidateRequest("MALE", "20S", 183, 80,
                null, null, null, null, null));
        assertThat(spec.shoulder()).isEqualTo("NORMAL");
        assertThat(spec.belly()).isEqualTo("NORMAL");
        assertThat(spec.hair()).isEqualTo("SHORT");
        assertThat(spec.faceMood()).isEqualTo("SOFT");
        assertThat(spec.skinTone()).isEqualTo("MEDIUM");
        assertThat(spec.bodyDescription()).isEqualTo("탄탄한 보통 체형");
    }

    @ParameterizedTest
    @CsvSource(nullValues = "null", value = {
            "null, 20S, 183, 80, SHORT",
            "OTHER, 20S, 183, 80, SHORT",
            "MALE, null, 183, 80, SHORT",
            "MALE, 60S, 183, 80, SHORT",
            "MALE, 20S, null, 80, SHORT",
            "MALE, 20S, 139, 80, SHORT",
            "MALE, 20S, 211, 80, SHORT",
            "MALE, 20S, 250, 80, SHORT",
            "MALE, 20S, 183, 34, SHORT",
            "MALE, 20S, 183, 151, SHORT",
            "MALE, 20S, 183, null, SHORT",
            "MALE, 20S, 183, 80, MOHAWK",
    })
    @DisplayName("필수 값이 없거나 범위·목록 밖이면 AVATAR_INVALID")
    void invalidValues(String gender, String ageGroup, Integer height, Integer weight, String hair) {
        assertThatThrownBy(() -> AvatarSpec.from(new AvatarCandidateRequest(gender, ageGroup, height, weight,
                null, null, hair, null, null)))
                .isInstanceOfSatisfying(CustomException.class,
                        e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.AVATAR_INVALID));
    }

    @Test
    @DisplayName("경계값 140·210cm, 35·150kg은 허용된다")
    void rangeEdgesAllowed() {
        AvatarSpec.from(new AvatarCandidateRequest("FEMALE", "50S", 140, 35, "BROAD", "FLAT", "BUZZ", "CHIC", "DEEP"));
        AvatarSpec.from(new AvatarCandidateRequest("FEMALE", "30S", 210, 150, "NARROW", "ROUND", "LONG", "BRIGHT", "LIGHT"));
    }
}
