package com.fashionapp.domain.auth;

import org.springframework.stereotype.Component;

import java.security.SecureRandom;

/** FR-38: random 6-digit verification code (a bean so tests can predict it). */
@Component
public class EmailCodeGenerator {

    private static final SecureRandom RANDOM = new SecureRandom();

    public String next() {
        return String.format("%06d", RANDOM.nextInt(1_000_000));
    }

    /** Per-code salt mixed into the stored hash. */
    public String salt() {
        byte[] bytes = new byte[16];
        RANDOM.nextBytes(bytes);
        return java.util.HexFormat.of().formatHex(bytes);
    }
}
