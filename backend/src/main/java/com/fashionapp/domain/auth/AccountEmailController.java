package com.fashionapp.domain.auth;

import com.fashionapp.domain.user.UserPrincipal;
import com.fashionapp.domain.user.UserResponse;
import com.fashionapp.global.common.ApiResponse;
import com.fashionapp.global.jwt.CurrentUser;
import jakarta.servlet.http.HttpServletRequest;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.PutMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RestController;

import java.util.Map;

/**
 * FR-38 mail APIs. /api/auth/** needs no login; /api/users/me/email/** is for the signed-in local user.
 * Every endpoint answers 503 MAIL_UNAVAILABLE when MAIL_HOST is not set.
 */
@RestController
@RequiredArgsConstructor
public class AccountEmailController {

    private final EmailVerificationService emailVerificationService;
    private final AccountRecoveryService accountRecoveryService;

    /** Signup: send a 6-digit code (409 when the email is linked to another id account, 429 over the send limit). */
    @PostMapping("/api/auth/email/code")
    public ResponseEntity<ApiResponse<Map<String, Object>>> sendSignupCode(
            @RequestBody EmailRequests.Email body, HttpServletRequest request) {
        return ok(emailVerificationService.sendSignupCode(body.getEmail(), request.getRemoteAddr()));
    }

    /** Signup: check the code → verificationToken for POST /api/auth/signup. */
    @PostMapping("/api/auth/email/verify")
    public ResponseEntity<ApiResponse<Map<String, String>>> verifySignupCode(@RequestBody EmailRequests.EmailCode body) {
        return ok(emailVerificationService.verifySignupCode(body.getEmail(), body.getCode()));
    }

    /** Find id: always "입력한 정보가 맞으면 메일을 보냈어요" (200). */
    @PostMapping("/api/auth/find-id")
    public ResponseEntity<ApiResponse<Map<String, String>>> findId(
            @RequestBody EmailRequests.Email body, HttpServletRequest request) {
        return ok(accountRecoveryService.findId(body.getEmail(), request.getRemoteAddr()));
    }

    /** Password reset step 1: always "입력한 정보가 맞으면 메일을 보냈어요" (200). */
    @PostMapping("/api/auth/password-reset/code")
    public ResponseEntity<ApiResponse<Map<String, String>>> sendResetCode(
            @RequestBody EmailRequests.ResetCode body, HttpServletRequest request) {
        return ok(accountRecoveryService.sendResetCode(body.getLoginId(), body.getEmail(), request.getRemoteAddr()));
    }

    /** Password reset step 2: code + new password; every refresh token of the user stops working. */
    @PostMapping("/api/auth/password-reset")
    public ResponseEntity<ApiResponse<Map<String, String>>> resetPassword(@RequestBody EmailRequests.Reset body) {
        return ok(accountRecoveryService.resetPassword(body));
    }

    /** My tab: send a code to the email to register (id accounts only). */
    @PostMapping("/api/users/me/email/code")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Map<String, Object>>> sendRegisterCode(
            @CurrentUser UserPrincipal principal, @RequestBody EmailRequests.Email body, HttpServletRequest request) {
        return ok(emailVerificationService.sendRegisterCode(principal.getId(), body.getEmail(), request.getRemoteAddr()));
    }

    /** My tab: save the email after the code is confirmed. */
    @PutMapping("/api/users/me/email")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<UserResponse>> registerEmail(
            @CurrentUser UserPrincipal principal, @RequestBody EmailRequests.EmailCode body) {
        return ok(emailVerificationService.registerEmail(principal.getId(), body.getEmail(), body.getCode()));
    }

    private static <T> ResponseEntity<ApiResponse<T>> ok(T data) {
        return ResponseEntity.ok(ApiResponse.success(data));
    }
}
