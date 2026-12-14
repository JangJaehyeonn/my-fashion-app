package com.fashionapp.domain.vton;

import com.fashionapp.domain.clothes.Clothes;
import com.fashionapp.domain.clothes.ClothesCategory;
import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;

import java.util.Comparator;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.stream.Collectors;

/**
 * FR-45: an outfit fitting request — one piece per wearable category (OUTER, TOP, BOTTOM, SHOES), at most four.
 * Built only from clothes already confirmed to be the user's. The garment description and the reuse key part are
 * deterministic (category order, sorted ids) so the same set always yields the same request.
 */
public final class VtonOutfit {

    public static final int MAX_PIECES = 4;
    static final List<ClothesCategory> WEARABLE =
            List.of(ClothesCategory.OUTER, ClothesCategory.TOP, ClothesCategory.BOTTOM, ClothesCategory.SHOES);
    private static final Map<ClothesCategory, String> LABELS = Map.of(
            ClothesCategory.OUTER, "outer",
            ClothesCategory.TOP, "top",
            ClothesCategory.BOTTOM, "bottom",
            ClothesCategory.SHOES, "shoes");

    private final Map<ClothesCategory, Clothes> pieces;

    private VtonOutfit(Map<ClothesCategory, Clothes> pieces) {
        this.pieces = pieces;
    }

    /** 400 VTON_OUTFIT_INVALID unless the requested ids are 1–4 distinct ids. Checked before any DB read. */
    public static void checkRequestedIds(List<UUID> ids) {
        if (ids.isEmpty() || ids.size() > MAX_PIECES || new HashSet<>(ids).size() != ids.size()) {
            throw new CustomException(ErrorCode.VTON_OUTFIT_INVALID);
        }
    }

    /**
     * @param requested ids from the request (already passed {@link #checkRequestedIds})
     * @param owned     the user's clothes among them; any missing id means another user's piece or none → 404
     */
    public static VtonOutfit of(List<UUID> requested, List<Clothes> owned) {
        Set<UUID> ownedIds = owned.stream().map(Clothes::getId).collect(Collectors.toSet());
        if (!ownedIds.containsAll(requested)) {
            throw new CustomException(ErrorCode.CLOTHES_NOT_FOUND);
        }
        Map<ClothesCategory, Clothes> byCategory = new EnumMap<>(ClothesCategory.class);
        for (Clothes clothes : owned) {
            ClothesCategory category = ClothesCategory.from(clothes.getCategory());
            if (!WEARABLE.contains(category) || byCategory.put(category, clothes) != null) {
                throw new CustomException(ErrorCode.VTON_OUTFIT_INVALID);
            }
        }
        return new VtonOutfit(byCategory);
    }

    /** "outer: 검정 코트; top: 흰색 셔츠; ..." in OUTER, TOP, BOTTOM, SHOES order. */
    public String garmentDesc() {
        return WEARABLE.stream()
                .filter(pieces::containsKey)
                .map(category -> LABELS.get(category) + ": " + nameOf(pieces.get(category)))
                .collect(Collectors.joining("; "));
    }

    /** Sorted ids joined by commas — part of the FR-37 reuse key. */
    public String reuseKeyPart() {
        return pieces.values().stream()
                .map(Clothes::getId)
                .sorted(Comparator.comparing(UUID::toString))
                .map(UUID::toString)
                .collect(Collectors.joining(","));
    }

    /**
     * FR-47 avatar reuse key part: "id=imageUrl" per piece, sorted by id. A piece whose photo changed (same id,
     * new image key) makes a new key.
     */
    public String piecesKey() {
        return pieces.values().stream()
                .sorted(Comparator.comparing(c -> c.getId().toString()))
                .map(c -> c.getId() + "=" + c.getImageUrl())
                .collect(Collectors.joining(","));
    }

    public int size() {
        return pieces.size();
    }

    private static String nameOf(Clothes clothes) {
        String name = clothes.getName();
        return name == null || name.isBlank() ? LABELS.get(ClothesCategory.from(clothes.getCategory())) : name.trim();
    }
}
