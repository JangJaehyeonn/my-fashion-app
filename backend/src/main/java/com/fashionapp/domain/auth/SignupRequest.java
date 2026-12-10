package com.fashionapp.domain.auth;

import com.fashionapp.domain.consent.RequiredAgreements;
import lombok.Getter;
import lombok.NoArgsConstructor;

// toString을 만들지 않음 — 실수로 로그에 찍혀도 비밀번호가 노출되지 않게 (Object 기본 toString)
@Getter
@NoArgsConstructor
public class SignupRequest {
    private String loginId;
    private String password;
    private String nickname;
    // "만 14세 이상입니다" 체크 — true가 아니면 가입 거절
    private Boolean ageOver14;
    // 이용약관·개인정보처리방침 동의 — 둘 다 true가 아니면 가입 거절 (FR-05)
    private Boolean termsAgreed;
    private Boolean privacyAgreed;
    // FR-38: 인증한 이메일과 POST /api/auth/email/verify가 준 verificationToken. 앱 가입 화면은 둘 다 보낸다.
    // 둘 다 없으면 이메일 없이 가입(이메일 칸이 없는 옛 앱 버전 호환, ADR 0031) — 이메일만 있고 인증이 없으면 거절
    private String email;
    private String emailVerificationToken;

    public boolean hasEmail() {
        return (email != null && !email.isBlank()) || (emailVerificationToken != null && !emailVerificationToken.isBlank());
    }

    public RequiredAgreements agreements() {
        return new RequiredAgreements(termsAgreed, privacyAgreed, ageOver14);
    }
}
