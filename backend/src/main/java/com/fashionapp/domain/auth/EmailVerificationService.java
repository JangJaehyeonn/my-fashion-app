package com.fashionapp.domain.auth;

import com.fashionapp.domain.auth.EmailCodeStore.Purpose;
import com.fashionapp.domain.user.User;
import com.fashionapp.domain.user.UserRepository;
import com.fashionapp.domain.user.UserResponse;
import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
import com.fashionapp.infra.MailGateway;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.stereotype.Service;
import org.springframework.transaction.support.TransactionTemplate;

import java.security.SecureRandom;
import java.time.Clock;
import java.time.LocalDateTime;
import java.util.Base64;
import java.util.Map;
import java.util.UUID;

/**
 * FR-38: email verification for local (id·password) accounts — at signup and later from the My tab.
 * A verified email belongs to one local account only (case-insensitive). Google·Kakao accounts are never changed.
 * Logs carry user ids only, never the email, code or login id.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class EmailVerificationService {

    static final String PROOF_KEY_PREFIX = "email:proof:";
    private static final SecureRandom RANDOM = new SecureRandom();

    private final MailGateway mailGateway;
    private final EmailCodeStore codeStore;
    private final EmailSendLimiter sendLimiter;
    private final UserRepository userRepository;
    private final RedisTemplate<String, String> redisTemplate;
    private final TransactionTemplate transactionTemplate;
    private final Clock clock;

    /** Signup step 1: mails a code unless the email is already linked to another local account (409). */
    public Map<String, Object> sendSignupCode(String email, String clientIp) {
        mailGateway.requireAvailable();
        String normalized = EmailCodeRules.requireEmail(email);
        requireNotLinked(normalized, null);
        sendCode(Purpose.SIGNUP, normalized, normalized, clientIp);
        return resendInfo();
    }

    /** Signup step 2: a correct code returns a one-time proof that POST /api/auth/signup accepts for 30 minutes. */
    public Map<String, String> verifySignupCode(String email, String code) {
        mailGateway.requireAvailable();
        String normalized = EmailCodeRules.requireEmail(email);
        requireCode(codeStore.verify(Purpose.SIGNUP, normalized, code));
        byte[] bytes = new byte[32];
        RANDOM.nextBytes(bytes);
        String proof = Base64.getUrlEncoder().withoutPadding().encodeToString(bytes);
        redisTemplate.opsForValue().set(PROOF_KEY_PREFIX + proof, normalized, EmailCodeRules.SIGNUP_PROOF_TTL);
        return Map.of("verificationToken", proof);
    }

    /**
     * Signup check: the proof must have been issued for this email and the email must still be free.
     * Returns the normalized email; call {@link #consumeSignupProof} after the account is saved.
     */
    public String requireSignupProof(String email, String proof) {
        String normalized = EmailCodeRules.requireEmail(email);
        String proven = proof == null || proof.isBlank() ? null : redisTemplate.opsForValue().get(PROOF_KEY_PREFIX + proof);
        if (!normalized.equals(proven)) {
            throw new CustomException(ErrorCode.EMAIL_NOT_VERIFIED);
        }
        requireNotLinked(normalized, null);
        return normalized;
    }

    public void consumeSignupProof(String proof) {
        redisTemplate.delete(PROOF_KEY_PREFIX + proof);
    }

    /** My tab: mails a code for registering or changing the signed-in local user's email. */
    public Map<String, Object> sendRegisterCode(UUID userId, String email, String clientIp) {
        mailGateway.requireAvailable();
        User user = requireLocalUser(userId);
        String normalized = EmailCodeRules.requireEmail(email);
        requireNotLinked(normalized, user.getId());
        sendCode(Purpose.REGISTER, registerSubject(userId, normalized), normalized, clientIp);
        return resendInfo();
    }

    /** My tab: a correct code links the email to the signed-in local user. */
    public UserResponse registerEmail(UUID userId, String email, String code) {
        mailGateway.requireAvailable();
        requireLocalUser(userId);
        String normalized = EmailCodeRules.requireEmail(email);
        requireCode(codeStore.verify(Purpose.REGISTER, registerSubject(userId, normalized), code));
        try {
            UserResponse response = transactionTemplate.execute(status -> {
                User user = requireLocalUser(userId);
                requireNotLinked(normalized, userId);
                user.linkVerifiedEmail(normalized, LocalDateTime.now(clock));
                userRepository.saveAndFlush(user);
                return UserResponse.from(user);
            });
            log.info("email registered userId={}", userId);
            return response;
        } catch (DataIntegrityViolationException e) {
            // another account linked the same email between the check and the save (unique index)
            throw new CustomException(ErrorCode.EMAIL_ALREADY_LINKED);
        }
    }

    private void sendCode(Purpose purpose, String subject, String to, String clientIp) {
        sendLimiter.acquire(to, clientIp);
        String code = codeStore.issue(purpose, subject);
        if (!mailGateway.send(to, AccountMailTexts.CODE_SUBJECT, AccountMailTexts.codeBody(code))) {
            codeStore.discard(purpose, subject);
            throw new CustomException(ErrorCode.MAIL_UNAVAILABLE);
        }
    }

    private void requireNotLinked(String normalizedEmail, UUID allowedUserId) {
        userRepository.findLocalByVerifiedEmail(normalizedEmail)
                .filter(owner -> !owner.getId().equals(allowedUserId))
                .ifPresent(owner -> { throw new CustomException(ErrorCode.EMAIL_ALREADY_LINKED); });
    }

    private User requireLocalUser(UUID userId) {
        User user = userRepository.findById(userId).orElseThrow(() -> new CustomException(ErrorCode.USER_NOT_FOUND));
        if (!user.isLocal()) {
            throw new CustomException(ErrorCode.EMAIL_NOT_SUPPORTED);
        }
        return user;
    }

    static void requireCode(EmailCodeStore.Result result) {
        switch (result) {
            case OK -> { }
            case WRONG -> throw new CustomException(ErrorCode.INVALID_EMAIL_CODE);
            case EXPIRED -> throw new CustomException(ErrorCode.EMAIL_CODE_EXPIRED);
        }
    }

    private static String registerSubject(UUID userId, String normalizedEmail) {
        return userId + ":" + normalizedEmail;
    }

    private static Map<String, Object> resendInfo() {
        return Map.of("resendAfterSeconds", EmailCodeRules.RESEND_INTERVAL.toSeconds());
    }
}
