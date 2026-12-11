package com.fashionapp.domain.clothes;

import com.fashionapp.domain.user.UserPrincipal;
import com.fashionapp.global.common.ApiResponse;
import com.fashionapp.global.jwt.CurrentUser;
import lombok.RequiredArgsConstructor;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.multipart.MultipartFile;

import java.util.List;
import java.util.UUID;

@RestController
@RequestMapping("/api/clothes")
@RequiredArgsConstructor
public class ClothesController {

    private final ClothesService clothesService;
    private final SampleClosetService sampleClosetService;

    @PostMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<ClothesResponse>> register(
            @CurrentUser UserPrincipal userPrincipal,
            @RequestParam("image") MultipartFile image) {
        return ResponseEntity.status(HttpStatus.CREATED)
                .body(ApiResponse.success(clothesService.register(userPrincipal.getId(), image)));
    }

    @GetMapping
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<ClothesResponse>>> getMyClothes(
            @CurrentUser UserPrincipal userPrincipal) {
        return ResponseEntity.ok(ApiResponse.success(clothesService.getMyClothes(userPrincipal.getId())));
    }

    @GetMapping("/summary")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<ClosetSummaryResponse>> getSummary(
            @CurrentUser UserPrincipal userPrincipal) {
        return ResponseEntity.ok(ApiResponse.success(clothesService.getSummary(userPrincipal.getId())));
    }

    // FR-42: per category the maximum +N of one more piece, highest first
    @GetMapping("/next-best")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<List<NextBestResponse>>> getNextBest(
            @CurrentUser UserPrincipal userPrincipal) {
        return ResponseEntity.ok(ApiResponse.success(clothesService.getNextBest(userPrincipal.getId())));
    }

    // FR-32: creates the 8 sample pieces once; a second call changes nothing (created = false)
    @PostMapping("/sample")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<SampleClosetResponse>> createSampleCloset(
            @CurrentUser UserPrincipal userPrincipal) {
        return ResponseEntity.ok(ApiResponse.success(sampleClosetService.create(userPrincipal.getId())));
    }

    // FR-32 "샘플 지우기": removes the sample pieces and their wear records only. Literal path wins over /{id}.
    @DeleteMapping("/sample")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<SampleClosetResponse>> deleteSampleCloset(
            @CurrentUser UserPrincipal userPrincipal) {
        return ResponseEntity.ok(ApiResponse.success(sampleClosetService.delete(userPrincipal.getId())));
    }

    // FR-27: several pieces at once. Declared before /{id} for readability; the literal path wins either way.
    @PatchMapping("/status")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<ClothesStatusResponse>> changeStatus(
            @CurrentUser UserPrincipal userPrincipal,
            @RequestBody ClothesStatusRequest request) {
        return ResponseEntity.ok(ApiResponse.success(clothesService.changeStatus(userPrincipal.getId(), request)));
    }

    @PatchMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<ClothesResponse>> update(
            @CurrentUser UserPrincipal userPrincipal,
            @PathVariable UUID id,
            @RequestBody ClothesUpdateRequest request) {
        return ResponseEntity.ok(ApiResponse.success(clothesService.update(userPrincipal.getId(), id, request)));
    }

    // FR-44: swaps only the photo (cleaned-up PNG/JPEG); name, category, color and wear records stay
    @PutMapping("/{id}/image")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<ClothesResponse>> replaceImage(
            @CurrentUser UserPrincipal userPrincipal,
            @PathVariable UUID id,
            @RequestParam("image") MultipartFile image) {
        return ResponseEntity.ok(ApiResponse.success(clothesService.replaceImage(userPrincipal.getId(), id, image)));
    }

    @PostMapping("/{id}/reclassify")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<ClothesResponse>> reclassify(
            @CurrentUser UserPrincipal userPrincipal,
            @PathVariable UUID id) {
        return ResponseEntity.ok(ApiResponse.success(clothesService.reclassify(userPrincipal.getId(), id)));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Void>> delete(
            @CurrentUser UserPrincipal userPrincipal,
            @PathVariable UUID id) {
        clothesService.delete(userPrincipal.getId(), id);
        return ResponseEntity.ok(ApiResponse.success());
    }
}
