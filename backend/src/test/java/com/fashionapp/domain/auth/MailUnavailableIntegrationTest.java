package com.fashionapp.domain.auth;

import com.fashionapp.global.exception.ErrorCode;
import com.fashionapp.infra.MailGateway;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.mail.javamail.JavaMailSender;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.put;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

/** MAIL_HOST가 비어 있는 테스트 설정: 서버는 뜨고(이 컨텍스트가 올라옴) 메일 API만 503 "지금은 메일을 보낼 수 없어요" */
class MailUnavailableIntegrationTest extends LocalAuthTestSupport {

    @Autowired MailGateway mailGateway;
    @Autowired org.springframework.context.ApplicationContext context;

    @Test
    @DisplayName("메일 발송기가 없고 메일 API는 모두 503, 다른 API(아이디 가입·로그인)는 그대로 동작")
    void mailApisAre503() throws Exception {
        assertThat(context.getBeanNamesForType(JavaMailSender.class)).isEmpty();
        assertThat(mailGateway.isAvailable()).isFalse();

        String[] tokens = signupOk(newLoginId());
        String bearer = "Bearer " + tokens[0];

        expect503(post("/api/auth/email/code").content(json("email", "a@example.com")));
        expect503(post("/api/auth/email/verify").content(json("email", "a@example.com", "code", "123456")));
        expect503(post("/api/auth/find-id").content(json("email", "a@example.com")));
        expect503(post("/api/auth/password-reset/code").content(json("loginId", "abcd1234", "email", "a@example.com")));
        expect503(post("/api/auth/password-reset").content(
                json("loginId", "abcd1234", "email", "a@example.com", "code", "123456", "newPassword", "abcd12345")));
        expect503(post("/api/users/me/email/code").header("Authorization", bearer).content(json("email", "a@example.com")));
        expect503(put("/api/users/me/email").header("Authorization", bearer)
                .content(json("email", "a@example.com", "code", "123456")));
    }

    private void expect503(MockHttpServletRequestBuilder request) throws Exception {
        mockMvc.perform(request.contentType(MediaType.APPLICATION_JSON))
                .andExpect(status().isServiceUnavailable())
                .andExpect(jsonPath("$.message").value("지금은 메일을 보낼 수 없어요"))
                .andExpect(jsonPath("$.code").value(ErrorCode.MAIL_UNAVAILABLE.name()));
    }
}
