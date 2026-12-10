package com.fashionapp.domain.wear;

import com.fashionapp.domain.user.UserPrincipal;
import com.fashionapp.global.common.ApiResponse;
import com.fashionapp.global.jwt.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/wears")
@RequiredArgsConstructor
public class WearController {

    private final WearService wearService;
    private final WearWeekService wearWeekService;

    @PostMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<WearRecordResponse>> record(
            @CurrentUser UserPrincipal userPrincipal,
            @RequestBody WearRequest request) {
        return ResponseEntity.ok(ApiResponse.success(wearService.record(userPrincipal.getId(), request)));
    }

    @GetMapping("/summary")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<WearSummaryResponse>> summary(
            @CurrentUser UserPrincipal userPrincipal) {
        return ResponseEntity.ok(ApiResponse.success(wearService.summary(userPrincipal.getId())));
    }

    /** FR-43: the Monday–Sunday week holding date (YYYY-MM-DD, required; missing or malformed is 400). */
    @GetMapping("/week")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<WearWeekResponse>> week(
            @CurrentUser UserPrincipal userPrincipal,
            @RequestParam(value = "date", required = false) String date) {
        return ResponseEntity.ok(ApiResponse.success(wearWeekService.week(userPrincipal.getId(), date)));
    }
}
