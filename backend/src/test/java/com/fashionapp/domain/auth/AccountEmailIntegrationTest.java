package com.fashionapp.domain.auth;

import com.fashionapp.domain.event.EventLogRepository;
import com.fashionapp.domain.user.User;
import com.fashionapp.global.exception.ErrorCode;
import com.fashionapp.global.jwt.JwtTokenProvider;
import com.jayway.jsonpath.JsonPath;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.mock.mockito.MockBean;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.mail.SimpleMailMessage;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.after;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.timeout;
import static org.mockito.Mockito.verify;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/**
 * FR-38 이메일 인증 가입·아이디 찾기·비밀번호 재설정·마이 탭 이메일 등록 (메일 발송은 목 — 실제 메일을 보내지 않음).
 * 요청마다 다른 IP를 써서 IP별 하루 30회 제한이 테스트끼리 섞이지 않게 한다.
 */
@ExtendWith(OutputCaptureExtension.class)
class AccountEmailIntegrationTest extends LocalAuthTestSupport {

    private static final Pattern SIX_DIGITS = Pattern.compile("\\b(\\d{6})\\b");

    @MockBean JavaMailSender mailSender;
    @Autowired JwtTokenProvider jwtTokenProvider;
    @Autowired JdbcTemplate jdbcTemplate;
    @Autowired EventLogRepository eventLogRepository;

    private final List<String> emails = new ArrayList<>();
    private final List<UUID> otherUsers = new ArrayList<>();

    @AfterEach
    void cleanUpEmails() {
        for (String email : emails) {
            redisTemplate.delete(redisTemplate.keys("email:*" + EmailCodeRules.sha256(email) + "*"));
        }
        otherUsers.forEach(id -> { if (userRepository.existsById(id)) userRepository.deleteById(id); });
    }

    // ── 가입 ──────────────────────────────────────────────────────

    @Test
    @DisplayName("이메일 인증번호를 확인하면 이메일이 연결된 채로 가입된다 (대소문자는 무시하고 소문자로 저장)")
    void signupWithVerifiedEmail() throws Exception {
        String email = newEmail();
        String token = verifySignupEmail(email.toUpperCase());

        String loginId = newLoginId();
        signupWithEmail(loginId, email.toUpperCase(), token).andExpect(status().isOk());

        User user = userRepository.findByLoginId(loginId).orElseThrow();
        assertThat(user.getEmail()).isEqualTo(email);
        assertThat(user.getEmailVerifiedAt()).isNotNull();
        // 인증 증명은 한 번만 쓴다
        signupWithEmail(newLoginId(), email, token)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ErrorCode.EMAIL_NOT_VERIFIED.name()));
    }

    @Test
    @DisplayName("인증하지 않은 이메일이나 다른 이메일의 인증 증명으로는 가입할 수 없다")
    void signupRejectsUnverifiedEmail() throws Exception {
        String loginId = newLoginId();
        signupWithEmail(loginId, newEmail(), null)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ErrorCode.EMAIL_NOT_VERIFIED.name()));
        signupWithEmail(loginId, newEmail(), "made-up-token")
                .andExpect(status().isBadRequest());

        String token = verifySignupEmail(newEmail());
        signupWithEmail(loginId, newEmail(), token)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ErrorCode.EMAIL_NOT_VERIFIED.name()));
        assertThat(userRepository.findByLoginId(loginId)).isEmpty();
    }

    @Test
    @DisplayName("이미 다른 아이디 계정에 연결된 이메일은 인증번호도 안 보내고 가입도 안 된다 (대소문자 무시, 409)")
    void signupRejectsLinkedEmail() throws Exception {
        String email = newEmail();
        String first = signupVerified(email);

        // 다른 계정이 연결하기 전에 받아 둔 인증 증명으로 늦게 가입하는 경우도 막힌다
        String lateToken = "late-" + UUID.randomUUID();
        redisTemplate.opsForValue().set(EmailVerificationService.PROOF_KEY_PREFIX + lateToken, email);
        String second = newLoginId();
        signupWithEmail(second, email.toUpperCase(), lateToken)
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(ErrorCode.EMAIL_ALREADY_LINKED.name()));
        redisTemplate.delete(EmailVerificationService.PROOF_KEY_PREFIX + lateToken);

        sendSignupCode(email.toUpperCase())
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.code").value(ErrorCode.EMAIL_ALREADY_LINKED.name()));
        assertThat(userRepository.findByLoginId(first)).isPresent();
        assertThat(userRepository.findByLoginId(second)).isEmpty();
    }

    @Test
    @DisplayName("Google·카카오 계정이 같은 이메일을 써도 아이디 가입은 된다 (OAuth 계정은 바뀌지 않음)")
    void oauthEmailDoesNotBlockLocalSignup() throws Exception {
        String email = newEmail();
        User google = userRepository.save(User.builder().provider(User.AuthProvider.google)
                .providerId("g-" + UUID.randomUUID()).email(email).nickname("구글").build());
        otherUsers.add(google.getId());

        signupVerified(email);

        User reloaded = userRepository.findById(google.getId()).orElseThrow();
        assertThat(reloaded.getEmailVerifiedAt()).isNull();
        assertThat(reloaded.getEmail()).isEqualTo(email);
    }

    @Test
    @DisplayName("인증번호가 틀리면 400 INVALID_EMAIL_CODE, 5번 틀린 뒤에는 맞아도 EMAIL_CODE_EXPIRED")
    void wrongCodes() throws Exception {
        String email = newEmail();
        String code = sendSignupCodeAndRead(email);
        String wrong = code.equals("000000") ? "111111" : "000000";
        for (int i = 0; i < 5; i++) {
            verifyCode(email, wrong)
                    .andExpect(status().isBadRequest())
                    .andExpect(jsonPath("$.code").value(ErrorCode.INVALID_EMAIL_CODE.name()));
        }
        verifyCode(email, code)
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ErrorCode.EMAIL_CODE_EXPIRED.name()));
    }

    @Test
    @DisplayName("같은 이메일로 1분 안에 다시 보내면 429")
    void resendTooSoon() throws Exception {
        String email = newEmail();
        sendSignupCode(email).andExpect(status().isOk()).andExpect(jsonPath("$.data.resendAfterSeconds").value(60));
        sendSignupCode(email)
                .andExpect(status().isTooManyRequests())
                .andExpect(jsonPath("$.code").value(ErrorCode.EMAIL_SEND_TOO_SOON.name()));
    }

    @Test
    @DisplayName("이메일 없이 가입하는 옛 앱 요청은 그대로 된다 (이메일 미등록 상태)")
    void legacySignupWithoutEmail() throws Exception {
        String loginId = newLoginId();
        signupOk(loginId);
        User user = userRepository.findByLoginId(loginId).orElseThrow();
        assertThat(user.getEmail()).isNull();
        assertThat(user.getEmailVerifiedAt()).isNull();
    }

    // ── 아이디 찾기 ───────────────────────────────────────────────

    @Test
    @DisplayName("아이디 찾기: 연결된 아이디를 앞 3글자만 보이게 가려 메일로 보내고, 없는 이메일도 같은 응답")
    void findId() throws Exception {
        String email = newEmail();
        String loginId = signupVerified(email);

        String found = findId(email.toUpperCase()).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        SimpleMailMessage mail = awaitMail();
        assertThat(mail.getTo()).containsExactly(email);
        assertThat(mail.getText()).contains(loginId.substring(0, 3) + "*".repeat(loginId.length() - 3))
                .doesNotContain(loginId);
        org.mockito.Mockito.clearInvocations(mailSender);

        String missing = findId(newEmail()).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        assertThat(missing).isEqualTo(found);
        findId(newEmail()).andExpect(jsonPath("$.data.message").value("입력한 정보가 맞으면 메일을 보냈어요"));
        verify(mailSender, after(500).never()).send(any(SimpleMailMessage.class));
    }

    @Test
    @DisplayName("아이디 찾기: 이메일을 인증하지 않은 계정은 찾을 수 없다 (같은 응답, 메일 없음)")
    void findIdIgnoresUnverified() throws Exception {
        String email = newEmail();
        User google = userRepository.save(User.builder().provider(User.AuthProvider.google)
                .providerId("g-" + UUID.randomUUID()).email(email).nickname("구글").build());
        otherUsers.add(google.getId());

        findId(email).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.message").value(AccountRecoveryService.SENT_MESSAGE));
        verify(mailSender, after(500).never()).send(any(SimpleMailMessage.class));
    }

    // ── 비밀번호 재설정 ───────────────────────────────────────────

    @Test
    @DisplayName("비밀번호 재설정: 아이디·이메일·인증번호가 맞으면 바뀌고 기존 리프레시 토큰으로 갱신할 수 없다")
    void resetPassword() throws Exception {
        String email = newEmail();
        String loginId = newLoginId();
        String refresh = signupWithEmailOk(loginId, email)[1];

        String code = sendResetCodeAndRead(loginId, email);
        reset(loginId, email, code, "brandnew99")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.message").value(AccountRecoveryService.RESET_DONE_MESSAGE));

        mockMvc.perform(post("/api/auth/refresh").contentType(MediaType.APPLICATION_JSON)
                .content(json("refreshToken", refresh))).andExpect(status().isUnauthorized());
        login(loginId, PASSWORD).andExpect(status().isUnauthorized());
        login(loginId, "brandnew99").andExpect(status().isOk());
        // 인증번호는 한 번만 쓴다
        reset(loginId, email, code, "another77").andExpect(status().isBadRequest());
    }

    @Test
    @DisplayName("비밀번호 재설정: 아이디·이메일이 안 맞으면 메일을 보내지 않고 응답은 같다")
    void resetCodeMismatchSendsNothing() throws Exception {
        String email = newEmail();
        String loginId = signupVerified(email);
        String otherEmail = newEmail();

        String matched = sendResetCode(loginId, email).andReturn().getResponse().getContentAsString();
        awaitMail();
        pretendMinutePassed(email);
        org.mockito.Mockito.clearInvocations(mailSender);

        String wrongEmail = sendResetCode(loginId, otherEmail).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        String wrongId = sendResetCode(newLoginId(), newEmail()).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        assertThat(wrongEmail).isEqualTo(matched);
        assertThat(wrongId).isEqualTo(matched);
        verify(mailSender, after(500).never()).send(any(SimpleMailMessage.class));
    }

    @Test
    @DisplayName("비밀번호 재설정: 틀린 인증번호·다른 이메일·규칙 위반 비밀번호는 거절되고 비밀번호는 그대로")
    void resetRejectsWrongInput() throws Exception {
        String email = newEmail();
        String loginId = newLoginId();
        signupWithEmailOk(loginId, email);
        String code = sendResetCodeAndRead(loginId, email);
        String wrong = code.equals("000000") ? "111111" : "000000";

        reset(loginId, email, wrong, "brandnew99")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ErrorCode.INVALID_EMAIL_CODE.name()));
        reset(loginId, newEmail(), code, "brandnew99")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ErrorCode.EMAIL_CODE_EXPIRED.name()));
        reset(loginId, email, code, "short")
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ErrorCode.INVALID_PASSWORD.name()));
        login(loginId, PASSWORD).andExpect(status().isOk());
    }

    // ── 마이 탭 이메일 등록 ───────────────────────────────────────

    @Test
    @DisplayName("이메일 없는 기존 아이디 가입자가 인증번호를 확인하면 이메일이 저장된다")
    void registerEmailForExistingUser() throws Exception {
        String loginId = newLoginId();
        String access = signupOk(loginId)[0];
        String email = newEmail();

        withIp(post("/api/users/me/email/code").header("Authorization", "Bearer " + access)
                .contentType(MediaType.APPLICATION_JSON).content(json("email", email)))
                .andExpect(status().isOk());
        String code = readCode(awaitMail());

        mockMvc.perform(put("/api/users/me/email").header("Authorization", "Bearer " + access)
                        .contentType(MediaType.APPLICATION_JSON).content(json("email", email, "code", code)))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.email").value(email))
                .andExpect(jsonPath("$.data.emailVerifiedAt").isNotEmpty());
        assertThat(userRepository.findByLoginId(loginId).orElseThrow().hasVerifiedEmail()).isTrue();
    }

    @Test
    @DisplayName("마이 탭: 다른 아이디 계정에 연결된 이메일은 409, 소셜 계정은 400")
    void registerEmailRejections() throws Exception {
        String email = newEmail();
        signupVerified(email);
        String access = signupOk(newLoginId())[0];
        withIp(post("/api/users/me/email/code").header("Authorization", "Bearer " + access)
                .contentType(MediaType.APPLICATION_JSON).content(json("email", email)))
                .andExpect(status().isConflict());

        User kakao = userRepository.save(User.builder().ageConfirmedAt(java.time.LocalDateTime.now())
                .provider(User.AuthProvider.kakao).providerId("k-" + UUID.randomUUID()).nickname("카카오").build());
        otherUsers.add(kakao.getId());
        withIp(post("/api/users/me/email/code").header("Authorization", "Bearer " + jwtTokenProvider.createAccessToken(kakao.getId()))
                .contentType(MediaType.APPLICATION_JSON).content(json("email", newEmail())))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value(ErrorCode.EMAIL_NOT_SUPPORTED.name()));
    }

    // ── 로그·이벤트 ──────────────────────────────────────────────

    @Test
    @DisplayName("가입·아이디 찾기·재설정·등록을 모두 거쳐도 로그와 이벤트 props에 인증번호·이메일·아이디가 없다")
    void nothingSensitiveInLogsOrEvents(CapturedOutput output) throws Exception {
        String email = newEmail();
        String loginId = newLoginId();
        String signupCode = sendSignupCodeAndRead(email);
        String token = JsonPath.read(verifyCode(email, signupCode).andReturn().getResponse().getContentAsString(),
                "$.data.verificationToken");
        signupWithEmail(loginId, email, token).andExpect(status().isOk());
        findId(email);
        awaitMail();
        pretendMinutePassed(email);
        org.mockito.Mockito.clearInvocations(mailSender);
        String resetCode = sendResetCodeAndRead(loginId, email);
        reset(loginId, email, "999999".equals(resetCode) ? "000000" : "999999", "brandnew99");
        reset(loginId, email, resetCode, "brandnew99").andExpect(status().isOk());
        login(loginId, "wrong0000");

        String logs = output.getAll();
        assertThat(logs).contains("password reset userId=");  // 로그 캡처가 실제로 동작하는지
        assertThat(logs).doesNotContain(email).doesNotContain(loginId).doesNotContain(token);
        // 숫자 6자리는 다른 숫자 일부와 우연히 겹칠 수 있어 앞뒤가 숫자가 아닌 경우만 본다
        assertThat(logs).doesNotContainPattern("(?<!\\d)" + signupCode + "(?!\\d)")
                .doesNotContainPattern("(?<!\\d)" + resetCode + "(?!\\d)");

        UUID userId = userRepository.findByLoginId(loginId).orElseThrow().getId();
        List<String> props = jdbcTemplate.queryForList(
                "select coalesce(props::text, '') from events where user_id = ?", String.class, userId);
        assertThat(props).isNotEmpty().allSatisfy(p -> assertThat(p)
                .doesNotContain(email).doesNotContain(loginId).doesNotContain(signupCode).doesNotContain(resetCode));
        eventLogRepository.deleteAllByUserId(userId);
    }

    // ── helpers ───────────────────────────────────────────────────

    private String newEmail() {
        String email = "m" + UUID.randomUUID().toString().replace("-", "").substring(0, 12) + "@example.com";
        emails.add(email);
        return email;
    }

    /** 가입하고 아이디를 돌려줌 */
    private String signupVerified(String email) throws Exception {
        String loginId = newLoginId();
        signupWithEmailOk(loginId, email);
        return loginId;
    }

    private String[] signupWithEmailOk(String loginId, String email) throws Exception {
        String token = verifySignupEmail(email);
        String body = signupWithEmail(loginId, email, token).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
        return new String[]{JsonPath.read(body, "$.data.accessToken"), JsonPath.read(body, "$.data.refreshToken")};
    }

    private String verifySignupEmail(String email) throws Exception {
        String code = sendSignupCodeAndRead(email);
        String body = verifyCode(email, code).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.verificationToken");
    }

    private String sendSignupCodeAndRead(String email) throws Exception {
        sendSignupCode(email).andExpect(status().isOk());
        String code = readCode(awaitMail());
        org.mockito.Mockito.clearInvocations(mailSender);
        pretendMinutePassed(email);
        return code;
    }

    private String sendResetCodeAndRead(String loginId, String email) throws Exception {
        sendResetCode(loginId, email).andExpect(status().isOk());
        String code = readCode(awaitMail());
        org.mockito.Mockito.clearInvocations(mailSender);
        pretendMinutePassed(email);
        return code;
    }

    /** 같은 이메일 1분 1회 제한은 EmailCodePolicyIntegrationTest가 고정 시계로 확인한다. 여기서는 단계 사이에 1분이 지난 것으로 친다 */
    private void pretendMinutePassed(String email) {
        redisTemplate.delete(EmailSendLimiter.lastKey(EmailCodeRules.sha256(email.trim().toLowerCase())));
    }

    private SimpleMailMessage awaitMail() {
        ArgumentCaptor<SimpleMailMessage> captor = ArgumentCaptor.forClass(SimpleMailMessage.class);
        verify(mailSender, timeout(3000)).send(captor.capture());
        return captor.getValue();
    }

    private static String readCode(SimpleMailMessage mail) {
        Matcher m = SIX_DIGITS.matcher(mail.getText());
        assertThat(m.find()).isTrue();
        return m.group(1);
    }

    private ResultActions sendSignupCode(String email) throws Exception {
        return withIp(post("/api/auth/email/code").contentType(MediaType.APPLICATION_JSON).content(json("email", email)));
    }

    private ResultActions verifyCode(String email, String code) throws Exception {
        return mockMvc.perform(post("/api/auth/email/verify").contentType(MediaType.APPLICATION_JSON)
                .content(json("email", email, "code", code)));
    }

    private ResultActions signupWithEmail(String loginId, String email, String token) throws Exception {
        return mockMvc.perform(post("/api/auth/signup").contentType(MediaType.APPLICATION_JSON)
                .content(json("loginId", loginId, "password", PASSWORD, "nickname", "메일",
                        "ageOver14", "true", "termsAgreed", "true", "privacyAgreed", "true",
                        "email", email, "emailVerificationToken", token)));
    }

    private ResultActions findId(String email) throws Exception {
        return withIp(post("/api/auth/find-id").contentType(MediaType.APPLICATION_JSON).content(json("email", email)));
    }

    private ResultActions sendResetCode(String loginId, String email) throws Exception {
        return withIp(post("/api/auth/password-reset/code").contentType(MediaType.APPLICATION_JSON)
                .content(json("loginId", loginId, "email", email)));
    }

    private ResultActions reset(String loginId, String email, String code, String newPassword) throws Exception {
        return mockMvc.perform(post("/api/auth/password-reset").contentType(MediaType.APPLICATION_JSON)
                .content(json("loginId", loginId, "email", email, "code", code, "newPassword", newPassword)));
    }

    private ResultActions login(String loginId, String password) throws Exception {
        return mockMvc.perform(post("/api/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content(json("loginId", loginId, "password", password)));
    }

    /** 요청마다 다른 IP — IP별 하루 제한이 테스트끼리 쌓이지 않게 */
    private ResultActions withIp(MockHttpServletRequestBuilder builder) throws Exception {
        String ip = "10." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250) + "." + (int) (Math.random() * 250);
        return mockMvc.perform(builder.with(request -> {
            request.setRemoteAddr(ip);
            return request;
        }));
    }
}
