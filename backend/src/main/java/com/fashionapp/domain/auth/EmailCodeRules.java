package com.fashionapp.domain.auth;

import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.Duration;
import java.util.HexFormat;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * FR-38 email verification policy (ADR 0031): 6-digit code, valid 10 minutes, 5 wrong tries;
 * sending to one email at most once a minute and 10 times a Korean day, one IP 30 times a day.
 * Also email normalization, login id masking and the SHA-256 used for Redis keys and code hashes.
 */
public final class EmailCodeRules {

    public static final int CODE_LENGTH = 6;
    public static final Duration CODE_TTL = Duration.ofMinutes(10);
    public static final int MAX_WRONG_ATTEMPTS = 5;
    public static final Duration RESEND_INTERVAL = Duration.ofMinutes(1);
    public static final int DAILY_PER_EMAIL = 10;
    public static final int DAILY_PER_IP = 30;
    /** How long a verified signup email stays usable for POST /api/auth/signup. */
    public static final Duration SIGNUP_PROOF_TTL = Duration.ofMinutes(30);

    private static final int EMAIL_MAX = 254;
    private static final Pattern EMAIL = Pattern.compile("^[^\\s@]+@[^\\s@]+\\.[^\\s@]+$");
    private static final Pattern CODE = Pattern.compile("^[0-9]{6}$");
    private static final int VISIBLE_LOGIN_ID_CHARS = 3;

    private EmailCodeRules() {}

    /** Trimmed, lower-case email; 400 INVALID_EMAIL when the format is wrong. */
    public static String requireEmail(String email) {
        String normalized = email == null ? "" : email.trim().toLowerCase(Locale.ROOT);
        if (normalized.length() > EMAIL_MAX || !EMAIL.matcher(normalized).matches()) {
            throw new CustomException(ErrorCode.INVALID_EMAIL);
        }
        return normalized;
    }

    public static boolean isCodeFormat(String code) {
        return code != null && CODE.matcher(code).matches();
    }

    /** "wogus1" → "wog***": the first three characters, the rest as '*'. */
    public static String maskLoginId(String loginId) {
        if (loginId.length() <= VISIBLE_LOGIN_ID_CHARS) {
            return loginId.charAt(0) + "*".repeat(loginId.length() - 1);
        }
        return loginId.substring(0, VISIBLE_LOGIN_ID_CHARS) + "*".repeat(loginId.length() - VISIBLE_LOGIN_ID_CHARS);
    }

    public static String sha256(String value) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256").digest(value.getBytes(StandardCharsets.UTF_8));
            return HexFormat.of().formatHex(digest);
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }
}
