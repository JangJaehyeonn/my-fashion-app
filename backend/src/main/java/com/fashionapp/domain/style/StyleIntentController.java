package com.fashionapp.domain.style;

import com.fashionapp.domain.user.UserPrincipal;
import com.fashionapp.global.common.ApiResponse;
import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
import com.fashionapp.global.jwt.CurrentUser;
import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/styles")
@RequiredArgsConstructor
public class StyleIntentController {

    private final StyleIntentService styleIntentService;
    private final ObjectMapper objectMapper;

    /** FR-51: {text} (1–60 chars) → {options, matched}. 400 STYLE_INTENT_INVALID, 429 STYLE_INTENT_LIMIT. */
    @PostMapping("/intent")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<StyleIntentResponse>> intent(@CurrentUser UserPrincipal userPrincipal,
                                                                   @RequestBody(required = false) String body) {
        return ResponseEntity.ok(ApiResponse.success(styleIntentService.resolve(userPrincipal.getId(), parse(body))));
    }

    /**
     * Parsed here instead of by Spring so a malformed body is a plain 400 — the default error path would log the
     * parser message, which can quote part of the sentence.
     */
    StyleIntentRequest parse(String body) {
        try {
            JsonNode text = body == null ? null : objectMapper.readTree(body).get("text");
            return new StyleIntentRequest(text != null && text.isTextual() ? text.textValue() : null);
        } catch (Exception e) {
            throw new CustomException(ErrorCode.STYLE_INTENT_INVALID);
        }
    }
}
