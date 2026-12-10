package com.fashionapp.domain.auth;

import com.fashionapp.domain.auth.EmailCodeStore.Purpose;
import com.fashionapp.domain.user.User;
import com.fashionapp.domain.user.UserRepository;
import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
import com.fashionapp.infra.MailGateway;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.data.redis.core.RedisTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Locale;
import java.util.Map;
import java.util.Optional;

/**
 * FR-38: find id and password reset for local accounts with a verified email.
 *
 * <p>Requests answer with the same status and message whether or not an account matches, and mails go out in the
 * background so the response time does not depend on it either. Send limits count every request. Logs carry user ids
 * only — never the email, code or login id.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AccountRecoveryService {

    public static final String SENT_MESSAGE = "입력한 정보가 맞으면 메일을 보냈어요";
    public static final String RESET_DONE_MESSAGE = "비밀번호를 바꿨어요. 새 비밀번호로 로그인해 주세요.";

    private final MailGateway mailGateway;
    private final EmailCodeStore codeStore;
    private final EmailSendLimiter sendLimiter;
    private final UserRepository userRepository;
    private final PasswordEncoder passwordEncoder;
    private final RedisTemplate<String, String> redisTemplate;
    private final LoginAttemptLimiter loginAttemptLimiter;

    /** Mails the masked login id linked to the email, if any. */
    public Map<String, String> findId(String email, String clientIp) {
        mailGateway.requireAvailable();
        String normalized = EmailCodeRules.requireEmail(email);
        sendLimiter.acquire(normalized, clientIp);
        userRepository.findLocalByVerifiedEmail(normalized).ifPresent(user -> {
            mailGateway.sendInBackground(normalized, AccountMailTexts.FIND_ID_SUBJECT,
                    AccountMailTexts.findIdBody(EmailCodeRules.maskLoginId(user.getLoginId())));
            log.info("find-id mail queued userId={}", user.getId());
        });
        return sentMessage();
    }

    /** Mails a reset code when the login id and the verified email belong to the same local account. */
    public Map<String, String> sendResetCode(String loginId, String email, String clientIp) {
        mailGateway.requireAvailable();
        String normalized = EmailCodeRules.requireEmail(email);
        sendLimiter.acquire(normalized, clientIp);
        findAccount(loginId, normalized).ifPresent(user -> {
            String code = codeStore.issue(Purpose.RESET, user.getId().toString());
            mailGateway.sendInBackground(normalized, AccountMailTexts.CODE_SUBJECT, AccountMailTexts.codeBody(code));
            log.info("password reset code queued userId={}", user.getId());
        });
        return sentMessage();
    }

    /**
     * Sets a new password when login id, email and code all match, then revokes every refresh token of the user.
     * A missing account answers like a code that was never sent (EMAIL_CODE_EXPIRED).
     */
    @Transactional
    public Map<String, String> resetPassword(EmailRequests.Reset request) {
        mailGateway.requireAvailable();
        String normalized = EmailCodeRules.requireEmail(request.getEmail());
        LocalAuthRules.requirePassword(request.getNewPassword());
        User user = findAccount(request.getLoginId(), normalized)
                .orElseThrow(() -> new CustomException(ErrorCode.EMAIL_CODE_EXPIRED));
        EmailVerificationService.requireCode(codeStore.verify(Purpose.RESET, user.getId().toString(), request.getCode()));

        user.changePasswordHash(passwordEncoder.encode(request.getNewPassword()));
        userRepository.save(user);
        // refresh:{userId} holds the user's only refresh token — deleting it signs every device out
        redisTemplate.delete("refresh:" + user.getId());
        loginAttemptLimiter.clear(user.getLoginId());
        log.info("password reset userId={}", user.getId());
        return Map.of("message", RESET_DONE_MESSAGE);
    }

    private Optional<User> findAccount(String loginId, String normalizedEmail) {
        String id = loginId == null ? "" : loginId.trim().toLowerCase(Locale.ROOT);
        return userRepository.findByLoginId(id)
                .filter(User::hasVerifiedEmail)
                .filter(user -> user.getEmail().equalsIgnoreCase(normalizedEmail));
    }

    private static Map<String, String> sentMessage() {
        return Map.of("message", SENT_MESSAGE);
    }
}
