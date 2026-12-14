package com.fashionapp.domain.avatar;

import com.fashionapp.domain.event.EventRecorder;
import com.fashionapp.domain.event.EventType;
import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
import com.fashionapp.infra.AiAvatarRequest;
import com.fashionapp.infra.AiAvatarResponse;
import com.fashionapp.infra.AiServerClient;
import com.fashionapp.infra.ImageStorage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.Clock;
import java.util.ArrayList;
import java.util.Base64;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * FR-46 내 아바타 만들기. The build and body description come from {@link AvatarBodyRules}; the AI server only draws.
 * No user photo is sent, so the fitting photo consent (FR-37) is not needed. Like VtonService, the AI call runs
 * outside a transaction so no DB connection waits on it.
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class AvatarService {

    static final int CANDIDATE_COUNT = 3;
    static final String STORAGE_CATEGORY = "avatar";

    private final AvatarRepository avatarRepository;
    private final AvatarWeeklyLimiter weeklyLimiter;
    private final AiServerClient aiServerClient;
    private final ImageStorage imageStorage;
    private final EventRecorder eventRecorder;
    private final Clock clock;

    /** Avatar images live under avatar/{userId}/ so account deletion can remove them by prefix. */
    public static String storageDir(UUID userId) {
        return STORAGE_CATEGORY + "/" + userId;
    }

    public AvatarCandidatesResponse createCandidates(UUID userId, AvatarCandidateRequest request) {
        AvatarSpec spec = AvatarSpec.from(request);
        AvatarBuild build = spec.build();
        weeklyLimiter.checkAvailable(userId);

        List<String> images = generate(spec, build);
        List<AvatarCandidatesResponse.Candidate> candidates = new ArrayList<>();
        for (String base64 : images) {
            candidates.add(store(userId, spec, base64));
        }
        // only a successful generation uses the weekly limit; failures above throw before this line
        Integer remaining = weeklyLimiter.consume(userId);
        eventRecorder.record(userId, EventType.AVATAR_CANDIDATES_CREATED, Map.of("count", candidates.size()));
        return new AvatarCandidatesResponse(candidates, build, spec.bodyDescription(), remaining);
    }

    @Transactional
    public AvatarResponse select(UUID userId, AvatarSelectRequest request) {
        UUID candidateId = request == null ? null : request.candidateId();
        Avatar candidate = candidateId == null ? null
                : avatarRepository.findByIdAndUserId(candidateId, userId).filter(Avatar::hasBody).orElse(null);
        if (candidate == null) {
            throw new CustomException(ErrorCode.AVATAR_CANDIDATE_NOT_FOUND);
        }
        avatarRepository.unselectAll(userId);
        // unselectAll cleared the persistence context, so load the row again before changing it
        Avatar chosen = avatarRepository.findById(candidate.getId()).orElseThrow();
        chosen.select();
        eventRecorder.record(userId, EventType.AVATAR_SELECTED);
        return toResponse(chosen);
    }

    @Transactional(readOnly = true)
    public AvatarResponse get(UUID userId) {
        return avatarRepository.findFirstByUserIdAndSelectedTrueOrderByCreatedAtDesc(userId)
                .map(this::toResponse)
                .orElseThrow(() -> new CustomException(ErrorCode.AVATAR_NOT_FOUND));
    }

    /** FR-47: the user's chosen avatar for fitting, or 404 AVATAR_NOT_FOUND. */
    public Avatar selected(UUID userId) {
        return avatarRepository.findFirstByUserIdAndSelectedTrueOrderByCreatedAtDesc(userId)
                .orElseThrow(() -> new CustomException(ErrorCode.AVATAR_NOT_FOUND));
    }

    /** FR-47: bytes of the chosen avatar image, or 404 AVATAR_NOT_FOUND when the stored image is gone. */
    public byte[] imageBytes(Avatar avatar) {
        return imageStorage.readBytes(avatar.getImageKey())
                .orElseThrow(() -> new CustomException(ErrorCode.AVATAR_NOT_FOUND));
    }

    /** Un-selects the avatar and clears the stored height and weight. The user profile is not touched. */
    public void delete(UUID userId) {
        avatarRepository.clearAll(userId);
    }

    /** Account deletion: rows only (images are removed by prefix afterwards). */
    public void deleteRecords(UUID userId) {
        avatarRepository.deleteAllByUserId(userId);
    }

    private List<String> generate(AvatarSpec spec, AvatarBuild build) {
        AiAvatarRequest aiRequest = new AiAvatarRequest(spec.gender(), spec.ageGroup(), spec.heightCm(),
                spec.weightKg(), spec.shoulder(), spec.belly(), spec.hair(), spec.faceMood(), spec.skinTone(),
                build.name(), CANDIDATE_COUNT);
        AiAvatarResponse response;
        try {
            response = aiServerClient.createAvatars(aiRequest);
        } catch (CustomException e) {
            throw new CustomException(ErrorCode.AVATAR_GENERATION_FAILED);
        }
        List<String> images = response == null || response.imagesBase64() == null ? List.of()
                : response.imagesBase64().stream().filter(s -> s != null && !s.isBlank()).toList();
        if (images.isEmpty()) {
            throw new CustomException(ErrorCode.AVATAR_GENERATION_FAILED);
        }
        return images.size() > CANDIDATE_COUNT ? images.subList(0, CANDIDATE_COUNT) : images;
    }

    private AvatarCandidatesResponse.Candidate store(UUID userId, AvatarSpec spec, String base64) {
        byte[] bytes = decode(base64);
        String imageKey;
        try {
            imageKey = imageStorage.storeBytes(bytes, contentTypeOf(bytes), STORAGE_CATEGORY, userId);
        } catch (CustomException e) {
            // the AI server sent something that is not an image: a generation failure, not a bad request
            throw new CustomException(ErrorCode.AVATAR_GENERATION_FAILED);
        }
        Avatar avatar = avatarRepository.save(new Avatar(UUID.randomUUID(), userId, imageKey, spec, clock.instant()));
        return new AvatarCandidatesResponse.Candidate(avatar.getId(), imageStorage.resolveUrl(imageKey));
    }

    private static byte[] decode(String base64) {
        try {
            return Base64.getDecoder().decode(base64);
        } catch (IllegalArgumentException e) {
            throw new CustomException(ErrorCode.AVATAR_GENERATION_FAILED);
        }
    }

    /** Gemini usually answers PNG; JPEG is recognised by its first bytes. */
    public static String contentTypeOf(byte[] bytes) {
        boolean jpeg = bytes.length >= 3 && (bytes[0] & 0xFF) == 0xFF && (bytes[1] & 0xFF) == 0xD8
                && (bytes[2] & 0xFF) == 0xFF;
        return jpeg ? "image/jpeg" : "image/png";
    }

    private AvatarResponse toResponse(Avatar avatar) {
        return AvatarResponse.of(avatar, imageStorage.resolveUrl(avatar.getImageKey()));
    }
}
