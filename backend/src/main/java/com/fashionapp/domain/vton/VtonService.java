package com.fashionapp.domain.vton;

import com.fashionapp.domain.avatar.Avatar;
import com.fashionapp.domain.avatar.AvatarService;
import com.fashionapp.domain.clothes.Clothes;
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
import java.util.Map;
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
    private final VtonAvatarWeeklyLimiter avatarWeeklyLimiter;
    private final AvatarService avatarService;

    // 결과 이미지는 DB에 기록이 없어 vton/{userId}/ 아래에 저장 → 회원 탈퇴 시 prefix로 한꺼번에 삭제
    public static String storageDir(UUID userId) {
        return "vton/" + userId;
    }

    /** FR-37: fittings left this week (null when the counter cannot be read). FR-47: plus avatar fittings left. */
    public VtonQuotaResponse quota(UUID userId) {
        return new VtonQuotaResponse(weeklyLimiter.remaining(userId), avatarWeeklyLimiter.remaining(userId));
    }

    /**
     * FR-47: outfit fitting on the user's chosen avatar instead of a photo. clothesIds are required and checked like
     * FR-45 (400 VTON_OUTFIT_INVALID); no chosen avatar is 404 AVATAR_NOT_FOUND. The fitting consent is still needed
     * because the garment photos go to Google. Counted on the avatar weekly limit, apart from own-photo fittings.
     */
    public VtonResponse tryOnAvatar(UUID userId, MultipartFile garmentImage, List<UUID> clothesIds) {
        return tryOnAvatar(userId, garmentImage, clothesIds, null);
    }

    /**
     * FR-49: [extra] is a candidate piece (not stored) fitted together with the closet pieces; the candidate alone is
     * fine. Its kind and photo hash are part of the reuse key.
     */
    public VtonResponse tryOnAvatar(UUID userId, MultipartFile garmentImage, List<UUID> clothesIds, VtonExtra extra) {
        return tryOnAvatar(userId, garmentImage, clothesIds, extra, VtonStyle.NONE);
    }

    /**
     * FR-50: [style] is how the outfit is worn; each option must fit the pieces (400 VTON_OUTFIT_INVALID). The
     * options are part of the reuse key, so other options make a new fitting that uses the weekly count.
     */
    public VtonResponse tryOnAvatar(UUID userId, MultipartFile garmentImage, List<UUID> clothesIds, VtonExtra extra,
                                    VtonStyle style) {
        requireConsent(userId);
        List<UUID> ids = clothesIds == null ? List.of() : clothesIds;
        VtonOutfit.checkRequestedIds(ids, extra);
        Avatar avatar = avatarService.selected(userId);
        VtonOutfit outfit = outfitOf(userId, ids, extra).withStyle(style);

        // same avatar + same pieces (ids and photos) + same engine/model → earlier result, no call and no count
        String piecesKey = outfit.piecesKey();
        Optional<String> reused = resultCache.findAvatar(userId, avatar.getId(), piecesKey);
        if (reused.isPresent()) {
            return response(reused.get(), avatarWeeklyLimiter.remaining(userId));
        }

        avatarWeeklyLimiter.checkAvailable(userId);
        byte[] avatarImage = avatarService.imageBytes(avatar);
        String contentType = AvatarService.contentTypeOf(avatarImage);
        AiVtonResponse aiResult = outfit.style().isEmpty()
                ? callAi(() -> aiServerClient.virtualTryOnAvatar(avatarImage, contentType, garmentImage,
                        outfit.garmentDesc()))
                : callAi(() -> aiServerClient.virtualTryOnAvatar(avatarImage, contentType, garmentImage,
                        outfit.garmentDesc(), outfit.style().wireValue()));

        String imageKey = storeResult(userId, aiResult);
        resultCache.putAvatar(userId, avatar.getId(), piecesKey, imageKey);
        Integer remaining = avatarWeeklyLimiter.consume(userId);

        recordUsed(userId, outfit);
        return response(imageKey, remaining);
    }

    // FR-49: hasExtra only — never the product address, title or photo. FR-50: plus styleCount (how many options
    // were chosen, only when any) — never the option names or a sentence
    private void recordUsed(UUID userId, VtonOutfit outfit) {
        boolean hasExtra = outfit != null && outfit.hasExtra();
        int styleCount = outfit == null ? 0 : outfit.style().size();
        Map<String, Object> props = styleCount == 0
                ? Map.of("hasExtra", hasExtra)
                : Map.of("hasExtra", hasExtra, "styleCount", styleCount);
        eventRecorder.record(userId, EventType.VTON_USED, props);
    }

    private void requireConsent(UUID userId) {
        User user = userRepository.findById(userId)
                .orElseThrow(() -> new CustomException(ErrorCode.USER_NOT_FOUND));
        // 사진을 외부(Google Gemini API)로 보내기 전에 현재 버전 동의를 서버에서 확인 — 앱 화면만 믿지 않음
        if (!user.hasVtonConsent()) {
            throw new CustomException(ErrorCode.VTON_CONSENT_REQUIRED);
        }
    }

    private String storeResult(UUID userId, AiVtonResponse aiResult) {
        byte[] resultBytes = Base64.getDecoder().decode(aiResult.getResultImageBase64());
        return imageStorage.storeBytes(resultBytes, "image/png", "vton", userId);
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
        return tryOn(userId, personImage, garmentImage, garmentDesc, clothesIds, null);
    }

    /** FR-49: with [extra] it is always an outfit fitting (the candidate alone is fine), as on the avatar. */
    public VtonResponse tryOn(UUID userId, MultipartFile personImage, MultipartFile garmentImage, String garmentDesc,
                              List<UUID> clothesIds, VtonExtra extra) {
        return tryOn(userId, personImage, garmentImage, garmentDesc, clothesIds, extra, VtonStyle.NONE);
    }

    /** FR-50: [style] only for outfit fittings; a single fitting with options is 400 VTON_OUTFIT_INVALID. */
    public VtonResponse tryOn(UUID userId, MultipartFile personImage, MultipartFile garmentImage, String garmentDesc,
                              List<UUID> clothesIds, VtonExtra extra, VtonStyle style) {
        requireConsent(userId);

        List<UUID> ids = clothesIds == null ? List.of() : clothesIds;
        VtonStyle chosen = style == null ? VtonStyle.NONE : style;
        boolean single = ids.isEmpty() && extra == null;
        if (single && !chosen.isEmpty()) {
            throw new CustomException(ErrorCode.VTON_OUTFIT_INVALID);
        }
        VtonOutfit outfit = single ? null : outfitOf(userId, ids, extra).withStyle(chosen);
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
        AiVtonResponse aiResult = callAi(() -> callPhoto(personImage, garmentImage, garmentDesc, outfit));

        String imageKey = storeResult(userId, aiResult);
        resultCache.put(userId, person, garment, outfitKey, imageKey);
        // only a successful synthesis uses the weekly limit; failures above throw before this line
        Integer remaining = weeklyLimiter.consume(userId);

        recordUsed(userId, outfit);
        return response(imageKey, remaining);
    }

    private CompletableFuture<AiVtonResponse> callPhoto(MultipartFile personImage, MultipartFile garmentImage,
                                                        String garmentDesc, VtonOutfit outfit) {
        if (outfit == null) {
            return aiServerClient.virtualTryOn(personImage, garmentImage, garmentDesc);
        }
        if (outfit.style().isEmpty()) {
            return aiServerClient.virtualTryOn(personImage, garmentImage, outfit.garmentDesc(),
                    AiServerClient.VTON_MODE_OUTFIT);
        }
        return aiServerClient.virtualTryOn(personImage, garmentImage, outfit.garmentDesc(),
                AiServerClient.VTON_MODE_OUTFIT, outfit.style().wireValue());
    }

    // FR-49: the candidate is never stored, so a fitting of the candidate alone reads no clothes
    private VtonOutfit outfitOf(UUID userId, List<UUID> ids, VtonExtra extra) {
        VtonOutfit.checkRequestedIds(ids, extra);
        List<Clothes> owned = ids.isEmpty() ? List.of() : clothesRepository.findByUser_IdAndIdIn(userId, ids);
        return VtonOutfit.of(ids, owned, extra);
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
