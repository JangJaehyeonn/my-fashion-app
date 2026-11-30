package com.fashionapp.domain.clothes;

import com.fashionapp.domain.user.User;
import com.fashionapp.domain.user.UserRepository;
import com.fashionapp.domain.wear.WearRecordRepository;
import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
import com.fashionapp.infra.ImageStorage;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.UUID;

/**
 * FR-32 database side of the sample closet. Both methods lock the user row first, so a double tap cannot create the
 * samples twice (the second call sees the first one's rows).
 */
@Slf4j
@Component
@RequiredArgsConstructor
class SampleClosetWriter {

    private final ClothesRepository clothesRepository;
    private final UserRepository userRepository;
    private final WearRecordRepository wearRecordRepository;
    private final ImageStorage imageStorage;
    private final SampleClosetCatalog catalog;

    /** Pieces created by this call; empty when the user already had sample pieces (they are left as they are). */
    @Transactional
    public List<Clothes> createIfAbsent(UUID userId) {
        User user = userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new CustomException(ErrorCode.USER_NOT_FOUND));
        if (clothesRepository.existsByUser_IdAndSampleTrue(userId)) {
            return List.of();
        }
        List<String> storedKeys = new ArrayList<>();
        try {
            List<Clothes> pieces = new ArrayList<>();
            for (SampleClosetCatalog.Item item : catalog.items()) {
                String key = imageStorage.storeBytes(item.image(), SampleClosetCatalog.CONTENT_TYPE, "clothes", userId);
                storedKeys.add(key);
                pieces.add(newPiece(user, key, item));
            }
            return clothesRepository.saveAll(pieces);
        } catch (RuntimeException e) {
            // The rows roll back; do not leave their illustrations behind in storage
            storedKeys.forEach(this::deleteImage);
            throw e;
        }
    }

    /** Removes the user's sample pieces and their wear records. Real pieces are untouched. */
    @Transactional
    public Removed deleteAll(UUID userId) {
        userRepository.findByIdForUpdate(userId)
                .orElseThrow(() -> new CustomException(ErrorCode.USER_NOT_FOUND));
        List<Clothes> samples = clothesRepository.findByUser_IdAndSampleTrue(userId);
        int wears = 0;
        for (Clothes sample : samples) {
            // Wear records have no FK to clothes (FR-10), so they go together here like ClothesService.delete
            wears += wearRecordRepository.deleteAllByClothesId(sample.getId());
        }
        clothesRepository.deleteAll(samples);
        return new Removed(samples.size(), wears, samples.stream().map(Clothes::getImageUrl).toList());
    }

    /** What {@link #deleteAll} removed; the image keys are deleted from storage after the rows are gone. */
    record Removed(int pieces, int wears, List<String> imageKeys) {
    }

    private static Clothes newPiece(User user, String imageKey, SampleClosetCatalog.Item item) {
        Clothes clothes = Clothes.builder().user(user).imageUrl(imageKey).sample(true).build();
        clothes.applyClassification(item.classification());
        return clothes;
    }

    void deleteImage(String key) {
        try {
            imageStorage.delete(key);
        } catch (RuntimeException e) {
            log.warn("sample image delete failed: {}", e.getClass().getSimpleName());
        }
    }
}
