package com.fashionapp.domain.vton;

import com.fashionapp.domain.user.UserPrincipal;
import com.fashionapp.global.common.ApiResponse;
import com.fashionapp.global.jwt.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/vton")
@RequiredArgsConstructor
public class VtonController {

    private final VtonService vtonService;

    @PostMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<VtonResponse>> tryOn(
            @CurrentUser UserPrincipal userPrincipal,
            @RequestParam("personImage") MultipartFile personImage,
            @RequestParam("garmentImage") MultipartFile garmentImage,
            @RequestParam(value = "garmentDesc", required = false, defaultValue = "") String garmentDesc,
            // FR-45: repeated form field, 1–4 ids → outfit fitting with an app-made outfit board as garmentImage
            @RequestParam(value = "clothesIds", required = false) List<UUID> clothesIds) {
        return ResponseEntity.ok(ApiResponse.success(
                vtonService.tryOn(userPrincipal.getId(), personImage, garmentImage, garmentDesc, clothesIds)
        ));
    }

    // FR-37: '이번 주 남은 피팅 N회' before the first fitting of the session
    @GetMapping("/quota")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<VtonQuotaResponse>> quota(@CurrentUser UserPrincipal userPrincipal) {
        return ResponseEntity.ok(ApiResponse.success(vtonService.quota(userPrincipal.getId())));
    }
}
