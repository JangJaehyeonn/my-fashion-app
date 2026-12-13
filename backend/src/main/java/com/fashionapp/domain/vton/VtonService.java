package com.fashionapp.domain.vton;

import com.fashionapp.domain.clothes.ClothesRepository;
import com.fashionapp.domain.event.EventRecorder;
import com.fashionapp.domain.event.EventType;
import com.fashionapp.domain.user.User;
import com.fashionapp.domain.user.UserRepository;
import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
import com.fashionapp.infra.AiServerClient;
import com.fashionapp.infra.AiVtonResponse;
import com.fashionapp.infra.ImageStorage;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Base64;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.function.Supplier;

@Service
@RequiredArgsConstructor
public class VtonService {

    private final UserRepository userRepository;
    private final AiServerClient aiServerClient;
    private final ImageStorage imageStorage;
    private final EventRecorder eventRecorder;
    private final VtonWeeklyLimiter weeklyLimiter;
    private final VtonResultCache resultCache;
    private final ClothesRepository clothesRepository;

    // 결과 이미지는 DB에 기록이 없어 vton/{userId}/ 아래에 저장 → 회원 탈퇴 시 prefix로 한꺼번에 삭제
    public static String storageDir(UUID userId) {
        return "vton/" + userId;
    }

    /** FR-37: fittings left this week (null when the counter cannot be read). */
    public VtonQuotaResponse quota(UUID userId) {
        return new VtonQuotaResponse(weeklyLimiter.remaining(userId));
    }

    // AI 서버 호출(수 초~수 분)을 기다리는 동안 DB 커넥션을 붙잡지 않도록 트랜잭션을 걸지 않음 —
    // 조회·저장은 각 리포지토리 호출이 짧은 트랜잭션으로 처리 (open-in-view도 꺼져 있어야 함, application.yml)
    public VtonResponse tryOn(UUID userId, MultipartFile personImage, MultipartFile garmentImage, String garmentDesc) {
        return tryOn(userId, personImage, garmentImage, garmentDesc, null);
    }

    /**
     * FR-45: with clothesIds the garment image is an app-made outfit board. The pieces must all be the user's (404)
     * and one each of OUTER/TOP/BOTTOM/SHOES, at most four (400 VTON_OUTFIT_INVALID). The server writes the garment
     * description from the pieces and ignores the one sent; one success still uses one weekly fitting.
     */
    public VtonResponse tryOn(UUID userId, MultipartFile personImage, MultipartFile garmentImage, String garmentDesc,
                              List<UUID> clothesIds) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new CustomException(ErrorCode.USER_NOT_FOUND));
        // 전신 사진을 외부(Google Gemini API)로 보내기 전에 현재 버전 동의를 서버에서 확인 — 앱 화면만 믿지 않음
        if (!user.hasVtonConsent()) {
            throw new CustomException(ErrorCode.VTON_CONSENT_REQUIRED);
        }

        VtonOutfit outfit = outfitOf(userId, clothesIds);
        String outfitKey = outfit == null ? null : outfit.reuseKeyPart();

        byte[] person = bytesOf(personImage);
        byte[] garment = bytesOf(garmentImage);
        // FR-37: same photos, engine and model (FR-45: and the same set of pieces) → earlier result, no external call
        // and no weekly count
        Optional<String> reused = resultCache.find(userId, person, garment, outfitKey);
        if (reused.isPresent()) {
            return response(reused.get(), weeklyLimiter.remaining(userId));
        }

        weeklyLimiter.checkAvailable(userId);
        AiVtonResponse aiResult = outfit == null
                ? callAi(() -> aiServerClient.virtualTryOn(personImage, garmentImage, garmentDesc))
                : callAi(() -> aiServerClient.virtualTryOn(personImage, garmentImage, outfit.garmentDesc(),
                        AiServerClient.VTON_MODE_OUTFIT));

        byte[] resultBytes = Base64.getDecoder().decode(aiResult.getResultImageBase64());
        String imageKey = imageStorage.storeBytes(resultBytes, "image/png", "vton", userId);
        resultCache.put(userId, person, garment, outfitKey, imageKey);
        // only a successful synthesis uses the weekly limit; failures above throw before this line
        Integer remaining = weeklyLimiter.consume(userId);

        eventRecorder.record(userId, EventType.VTON_USED);
        return response(imageKey, remaining);
    }

    private VtonOutfit outfitOf(UUID userId, List<UUID> clothesIds) {
        if (clothesIds == null || clothesIds.isEmpty()) {
            return null;
        }
        VtonOutfit.checkRequestedIds(clothesIds);
        return VtonOutfit.of(clothesIds, clothesRepository.findByUser_IdAndIdIn(userId, clothesIds));
    }

    private AiVtonResponse callAi(Supplier<CompletableFuture<AiVtonResponse>> call) {
        try {
            return call.get().join();
        } catch (CompletionException e) {
            if (e.getCause() instanceof CustomException customException) {
                throw customException;
            }
            throw e;
        }
    }

    private VtonResponse response(String imageKey, Integer remaining) {
        return VtonResponse.builder()
                .resultImageUrl(imageStorage.resolveUrl(imageKey))
                .remainingThisWeek(remaining)
                .build();
    }

    private static byte[] bytesOf(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
