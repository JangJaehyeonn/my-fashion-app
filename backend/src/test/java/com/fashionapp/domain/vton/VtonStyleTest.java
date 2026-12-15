package com.fashionapp.domain.vton;

import com.fashionapp.domain.clothes.ClothesCategory;
import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

import java.util.EnumSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** FR-50: parsing, the option → instruction table and the outfit fit rules of the wearing options. */
class VtonStyleTest {

    private static void assertInvalid(Runnable call) {
        assertThatThrownBy(call::run).isInstanceOfSatisfying(CustomException.class,
                e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.VTON_OUTFIT_INVALID));
    }

    @Test
    @DisplayName("없거나 빈 값은 옵션 없음")
    void blankIsNone() {
        assertThat(VtonStyle.parse(null).isEmpty()).isTrue();
        assertThat(VtonStyle.parse(" ").isEmpty()).isTrue();
        assertThat(VtonStyle.parse("").wireValue()).isEmpty();
        assertThat(VtonStyle.parse(null).instructions()).isEmpty();
    }

    @ParameterizedTest
    @ValueSource(strings = {"TOP_TUCKED", "top_tucked_in", "셔츠는 넣고 소매는 걷어줘", "TOP_TUCKED_IN,HAT_ON"})
    @DisplayName("목록에 없는 값(자유 문장 포함)은 400")
    void unknownValueIsInvalid(String raw) {
        assertInvalid(() -> VtonStyle.parse(raw));
    }

    @ParameterizedTest
    @ValueSource(strings = {"TOP_TUCKED_IN,TOP_UNTUCKED", "SLEEVES_ROLLED,SLEEVES_LONG", "PANTS_LONG,PANTS_CUFFED"})
    @DisplayName("같은 쌍을 함께 고르면 400")
    void bothOfOnePairIsInvalid(String raw) {
        assertInvalid(() -> VtonStyle.parse(raw));
    }

    @Test
    @DisplayName("같은 옵션 조합은 순서와 상관없이 같은 값·같은 지시문")
    void orderDoesNotMatter() {
        VtonStyle a = VtonStyle.parse("PANTS_CUFFED, SLEEVES_ROLLED,TOP_TUCKED_IN");
        VtonStyle b = VtonStyle.parse("TOP_TUCKED_IN,PANTS_CUFFED,SLEEVES_ROLLED");

        assertThat(a.wireValue()).isEqualTo("TOP_TUCKED_IN,SLEEVES_ROLLED,PANTS_CUFFED").isEqualTo(b.wireValue());
        assertThat(a.instructions()).isEqualTo(b.instructions());
        assertThat(a.instructions()).isEqualTo(VtonStyleOption.TOP_TUCKED_IN.instruction() + " "
                + VtonStyleOption.SLEEVES_ROLLED.instruction() + " " + VtonStyleOption.PANTS_CUFFED.instruction());
        assertThat(a.size()).isEqualTo(3);
    }

    @Test
    @DisplayName("옵션마다 고정 영어 지시문이 있고 서로 다르다")
    void everyOptionHasItsOwnFixedInstruction() {
        Set<String> seen = new java.util.HashSet<>();
        for (VtonStyleOption option : VtonStyleOption.values()) {
            assertThat(option.instruction()).isNotBlank().matches("[\\x20-\\x7E]+");
            assertThat(seen.add(option.instruction())).isTrue();
        }
        assertThat(VtonStyleOption.TOP_TUCKED_IN.instruction()).contains("Tuck");
        assertThat(VtonStyleOption.SLEEVES_ROLLED.instruction()).contains("Roll the sleeves");
        assertThat(VtonStyleOption.PANTS_CUFFED.instruction()).contains("Cuff");
    }

    @Test
    @DisplayName("TOP_*은 상의+하의, SLEEVES_*는 상의 또는 아우터, PANTS_*는 하의가 있어야 한다")
    void fitRules() {
        Set<ClothesCategory> topBottom = EnumSet.of(ClothesCategory.TOP, ClothesCategory.BOTTOM);
        VtonStyle.parse("TOP_TUCKED_IN,SLEEVES_ROLLED,PANTS_CUFFED").checkFits(topBottom);
        VtonStyle.parse("SLEEVES_LONG").checkFits(EnumSet.of(ClothesCategory.OUTER));

        assertInvalid(() -> VtonStyle.parse("TOP_UNTUCKED").checkFits(EnumSet.of(ClothesCategory.TOP)));
        assertInvalid(() -> VtonStyle.parse("TOP_UNTUCKED").checkFits(EnumSet.of(ClothesCategory.OUTER,
                ClothesCategory.BOTTOM)));
        assertInvalid(() -> VtonStyle.parse("SLEEVES_ROLLED").checkFits(EnumSet.of(ClothesCategory.BOTTOM,
                ClothesCategory.SHOES)));
        assertInvalid(() -> VtonStyle.parse("PANTS_CUFFED").checkFits(EnumSet.of(ClothesCategory.TOP,
                ClothesCategory.SHOES)));
    }
}
