package com.fashionapp.domain.vton;

import com.fashionapp.domain.clothes.ClothesCategory;
import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
import org.springframework.web.multipart.MultipartFile;

import java.io.IOException;
import java.io.UncheckedIOException;

/**
 * FR-49: the candidate piece (not bought yet) of an outfit fitting — one photo and its wearable kind. It is never
 * stored and never added to the closet: only its kind goes into the garment description and the SHA-256 of its bytes
 * into the reuse key. The app draws it on the outfit board itself.
 */
public final class VtonExtra {

    private final ClothesCategory category;
    private final String sha256;

    private VtonExtra(ClothesCategory category, String sha256) {
        this.category = category;
        this.sha256 = sha256;
    }

    /**
     * @return null when neither field came; 400 VTON_OUTFIT_INVALID when only one came, the file is empty or the kind
     * is not OUTER, TOP, BOTTOM or SHOES
     */
    public static VtonExtra of(MultipartFile garment, String category) {
        boolean hasGarment = garment != null;
        boolean hasCategory = category != null && !category.isBlank();
        if (!hasGarment && !hasCategory) {
            return null;
        }
        if (!hasGarment || !hasCategory || garment.isEmpty()) {
            throw new CustomException(ErrorCode.VTON_OUTFIT_INVALID);
        }
        ClothesCategory parsed = ClothesCategory.parseAssignable(category)
                .filter(VtonOutfit.WEARABLE::contains)
                .orElseThrow(() -> new CustomException(ErrorCode.VTON_OUTFIT_INVALID));
        return new VtonExtra(parsed, VtonResultCache.sha256(bytesOf(garment)));
    }

    public ClothesCategory category() {
        return category;
    }

    /** "extra=OUTER:{sha256}" — appended to the reuse key so a different candidate photo is a new fitting. */
    public String keyPart() {
        return "extra=" + category.name() + ":" + sha256;
    }

    private static byte[] bytesOf(MultipartFile file) {
        try {
            return file.getBytes();
        } catch (IOException e) {
            throw new UncheckedIOException(e);
        }
    }
}
