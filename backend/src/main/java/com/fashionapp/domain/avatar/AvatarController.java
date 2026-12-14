package com.fashionapp.domain.avatar;

import com.fashionapp.domain.user.UserPrincipal;
import com.fashionapp.global.common.ApiResponse;
import com.fashionapp.global.exception.ErrorCode;
import com.fashionapp.global.jwt.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.http.converter.HttpMessageNotReadableException;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** FR-46 내 아바타: candidates, choose, read, remove. */
@RestController
@RequestMapping("/api/avatar")
@RequiredArgsConstructor
public class AvatarController {

    private final AvatarService avatarService;

    @PostMapping("/candidates")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<AvatarCandidatesResponse>> candidates(
            @CurrentUser UserPrincipal userPrincipal,
            @RequestBody(required = false) AvatarCandidateRequest request) {
        return ResponseEntity.ok(ApiResponse.success(avatarService.createCandidates(userPrincipal.getId(), request)));
    }

    @PostMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<AvatarResponse>> select(
            @CurrentUser UserPrincipal userPrincipal,
            @RequestBody(required = false) AvatarSelectRequest request) {
        return ResponseEntity.ok(ApiResponse.success(avatarService.select(userPrincipal.getId(), request)));
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<AvatarResponse>> get(@CurrentUser UserPrincipal userPrincipal) {
        return ResponseEntity.ok(ApiResponse.success(avatarService.get(userPrincipal.getId())));
    }

    @DeleteMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Void>> delete(@CurrentUser UserPrincipal userPrincipal) {
        avatarService.delete(userPrincipal.getId());
        return ResponseEntity.ok(ApiResponse.success());
    }

    // a number field sent as text (e.g. "heightCm": "abc") or a broken body is an invalid avatar request, not a 500
    @ExceptionHandler(HttpMessageNotReadableException.class)
    public ResponseEntity<ApiResponse<Void>> unreadable(HttpMessageNotReadableException e) {
        ErrorCode code = ErrorCode.AVATAR_INVALID;
        return ResponseEntity.status(code.getStatus()).body(ApiResponse.error(code.getMessage(), code.name()));
    }
}
