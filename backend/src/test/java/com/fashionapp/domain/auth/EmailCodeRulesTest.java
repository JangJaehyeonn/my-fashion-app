package com.fashionapp.domain.auth;

import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class EmailCodeRulesTest {

    @Test
    @DisplayName("아이디는 앞 3글자만 보이고 나머지는 *로 가린다")
    void masksLoginId() {
        assertThat(EmailCodeRules.maskLoginId("wogus1")).isEqualTo("wog***");
        assertThat(EmailCodeRules.maskLoginId("abcd")).isEqualTo("abc*");
        assertThat(EmailCodeRules.maskLoginId("abc")).isEqualTo("a**");
    }

    @Test
    @DisplayName("이메일은 앞뒤 공백을 지우고 소문자로 맞춘다, 형식이 틀리면 400 INVALID_EMAIL")
    void normalizesEmail() {
        assertThat(EmailCodeRules.requireEmail("  User.Name@Example.COM ")).isEqualTo("user.name@example.com");
        for (String bad : new String[]{null, "", "no-at.example.com", "a@b", "a b@c.com"}) {
            assertThatThrownBy(() -> EmailCodeRules.requireEmail(bad)).isInstanceOfSatisfying(CustomException.class,
                    e -> assertThat(e.getErrorCode()).isEqualTo(ErrorCode.INVALID_EMAIL));
        }
    }

    @Test
    @DisplayName("인증번호는 숫자 6자리만")
    void codeFormat() {
        assertThat(EmailCodeRules.isCodeFormat("012345")).isTrue();
        assertThat(EmailCodeRules.isCodeFormat("12345")).isFalse();
        assertThat(EmailCodeRules.isCodeFormat("12345a")).isFalse();
        assertThat(EmailCodeRules.isCodeFormat(null)).isFalse();
    }

    @Test
    @DisplayName("정책 숫자: 10분·5회·1분·하루 10회·IP 하루 30회")
    void policyNumbers() {
        assertThat(EmailCodeRules.CODE_TTL).hasMinutes(10);
        assertThat(EmailCodeRules.MAX_WRONG_ATTEMPTS).isEqualTo(5);
        assertThat(EmailCodeRules.RESEND_INTERVAL).hasMinutes(1);
        assertThat(EmailCodeRules.DAILY_PER_EMAIL).isEqualTo(10);
        assertThat(EmailCodeRules.DAILY_PER_IP).isEqualTo(30);
    }
}
