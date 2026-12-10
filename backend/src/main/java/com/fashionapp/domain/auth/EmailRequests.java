package com.fashionapp.domain.auth;

import lombok.Getter;
import lombok.NoArgsConstructor;

/**
 * FR-38 request bodies. No toString on purpose — emails, codes, login ids and passwords must not reach logs.
 */
public final class EmailRequests {

    private EmailRequests() {}

    /** POST /api/auth/email/code, POST /api/auth/find-id, POST /api/users/me/email/code */
    @Getter
    @NoArgsConstructor
    public static class Email {
        private String email;
    }

    /** POST /api/auth/email/verify, PUT /api/users/me/email */
    @Getter
    @NoArgsConstructor
    public static class EmailCode {
        private String email;
        private String code;
    }

    /** POST /api/auth/password-reset/code */
    @Getter
    @NoArgsConstructor
    public static class ResetCode {
        private String loginId;
        private String email;
    }

    /** POST /api/auth/password-reset */
    @Getter
    @NoArgsConstructor
    public static class Reset {
        private String loginId;
        private String email;
        private String code;
        private String newPassword;
    }
}
