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
import org.springframework.web.multipart.support.MissingServletRequestPartException;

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
            // FR-47: not needed (and ignored) when useAvatar=true
            @RequestParam(value = "personImage", required = false) MultipartFile personImage,
            @RequestParam("garmentImage") MultipartFile garmentImage,
            @RequestParam(value = "garmentDesc", required = false, defaultValue = "") String garmentDesc,
            // FR-45: repeated form field, 1–4 ids → outfit fitting with an app-made outfit board as garmentImage
            @RequestParam(value = "clothesIds", required = false) List<UUID> clothesIds,
            // FR-47: true → fit the outfit on the user's avatar instead of a photo
            @RequestParam(value = "useAvatar", required = false, defaultValue = "false") boolean useAvatar,
            // FR-49: a candidate piece (not bought yet) fitted with the closet pieces; both or neither (400)
            @RequestParam(value = "extraGarment", required = false) MultipartFile extraGarment,
            @RequestParam(value = "extraCategory", required = false) String extraCategory,
            // FR-50: comma-joined wearing options (outfit fittings only), e.g. TOP_TUCKED_IN,SLEEVES_ROLLED
            @RequestParam(value = "styleOptions", required = false) String styleOptions)
            throws MissingServletRequestPartException {
        VtonExtra extra = VtonExtra.of(extraGarment, extraCategory);
        VtonStyle style = VtonStyle.parse(styleOptions);
        if (useAvatar) {
            return ResponseEntity.ok(ApiResponse.success(
                    vtonService.tryOnAvatar(userPrincipal.getId(), garmentImage, clothesIds, extra, style)));
        }
        if (personImage == null) {
            // same 400 as before personImage became optional
            throw new MissingServletRequestPartException("personImage");
        }
        return ResponseEntity.ok(ApiResponse.success(
                vtonService.tryOn(userPrincipal.getId(), personImage, garmentImage, garmentDesc, clothesIds, extra,
                        style)
        ));
    }

    // FR-37: '이번 주 남은 피팅 N회' before the first fitting of the session
    @GetMapping("/quota")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<VtonQuotaResponse>> quota(@CurrentUser UserPrincipal userPrincipal) {
        return ResponseEntity.ok(ApiResponse.success(vtonService.quota(userPrincipal.getId())));
    }
}
