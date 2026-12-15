package com.fashionapp.domain.style;

import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import java.util.List;

import static com.fashionapp.domain.vton.VtonStyleOption.PANTS_CUFFED;
import static com.fashionapp.domain.vton.VtonStyleOption.PANTS_LONG;
import static com.fashionapp.domain.vton.VtonStyleOption.SLEEVES_LONG;
import static com.fashionapp.domain.vton.VtonStyleOption.SLEEVES_ROLLED;
import static com.fashionapp.domain.vton.VtonStyleOption.TOP_TUCKED_IN;
import static com.fashionapp.domain.vton.VtonStyleOption.TOP_UNTUCKED;
import static org.assertj.core.api.Assertions.assertThat;

/** FR-51: fixed word table, later word wins within a group, canonical output order. */
class StyleIntentRulesTest {

    @Test
    @DisplayName("'셔츠는 바지에 넣고 소매는 걷어줘' → 상의 넣기 + 소매 걷기, 몇 번을 불러도 같다")
    void exampleSentence() {
        String text = "셔츠는 바지에 넣고 소매는 걷어줘";
        assertThat(StyleIntentRules.pick(text)).containsExactly(TOP_TUCKED_IN, SLEEVES_ROLLED);
        assertThat(StyleIntentRules.pick(text)).isEqualTo(StyleIntentRules.pick(text));
    }

    @Test
    @DisplayName("충돌하는 말('넣었다가 빼줘')은 뒤에 나온 말을 따른다")
    void laterWordWins() {
        assertThat(StyleIntentRules.pick("넣었다가 빼줘")).containsExactly(TOP_UNTUCKED);
        assertThat(StyleIntentRules.pick("빼지 말고 넣어줘")).containsExactly(TOP_TUCKED_IN);
        assertThat(StyleIntentRules.pick("소매 올려 아니 내려줘")).containsExactly(SLEEVES_LONG);
        assertThat(StyleIntentRules.pick("바지는 그대로 두다가 단 접어줘")).containsExactly(PANTS_CUFFED);
    }

    @Test
    @DisplayName("낱말 표의 각 낱말을 알아듣고, 띄어쓰기는 무시한다")
    void wordTable() {
        assertThat(StyleIntentRules.pick("셔츠 밖으로빼줘")).containsExactly(TOP_UNTUCKED);
        assertThat(StyleIntentRules.pick("티 꺼내 입을래")).containsExactly(TOP_UNTUCKED);
        assertThat(StyleIntentRules.pick("소매 롤 업")).containsExactly(SLEEVES_ROLLED);
        assertThat(StyleIntentRules.pick("소매 길게")).containsExactly(SLEEVES_LONG);
        assertThat(StyleIntentRules.pick("바지 접어")).containsExactly(PANTS_CUFFED);
        assertThat(StyleIntentRules.pick("바지는 그대로")).containsExactly(PANTS_LONG);
    }

    @Test
    @DisplayName("결과는 말한 순서와 상관없이 상의·소매·바지 순서")
    void canonicalOrder() {
        assertThat(StyleIntentRules.pick("단 접고 소매 걷고 셔츠는 넣어"))
                .containsExactly(TOP_TUCKED_IN, SLEEVES_ROLLED, PANTS_CUFFED);
    }

    @Test
    @DisplayName("표에 없는 말은 빈 목록")
    void nothingMatched() {
        assertThat(StyleIntentRules.pick("멋있게 해줘")).isEmpty();
        assertThat(StyleIntentRules.pick(null)).isEmpty();
    }

    @Test
    @DisplayName("onePerGroup: 같은 묶음은 뒤에 온 값, 결과는 표 순서")
    void onePerGroup() {
        assertThat(StyleIntentRules.onePerGroup(List.of(PANTS_LONG, TOP_TUCKED_IN, TOP_UNTUCKED)))
                .containsExactly(TOP_UNTUCKED, PANTS_LONG);
    }
}
