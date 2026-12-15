package com.fashionapp.domain.vton;

import com.fashionapp.domain.clothes.Clothes;
import com.fashionapp.domain.clothes.ClothesCategory;
import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;

import java.util.Comparator;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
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

    // FR-49: description of the candidate piece; the model only needs to know it is one more garment on the board
    static final String EXTRA_NAME = "candidate piece";

    private final Map<ClothesCategory, Clothes> pieces;
    private final VtonExtra extra;
    // FR-50: chosen wearing options (NONE when none)
    private final VtonStyle style;

    private VtonOutfit(Map<ClothesCategory, Clothes> pieces, VtonExtra extra, VtonStyle style) {
        this.pieces = pieces;
        this.extra = extra;
        this.style = style;
    }

    /** 400 VTON_OUTFIT_INVALID unless the requested ids are 1–4 distinct ids. Checked before any DB read. */
    public static void checkRequestedIds(List<UUID> ids) {
        checkRequestedIds(ids, null);
    }

    /**
     * FR-49: with a candidate piece the ids plus the candidate must be 1–4 pieces (the candidate alone is fine).
     * Checked before any DB read.
     */
    public static void checkRequestedIds(List<UUID> ids, VtonExtra extra) {
        int total = ids.size() + (extra == null ? 0 : 1);
        if (total == 0 || total > MAX_PIECES || new HashSet<>(ids).size() != ids.size()) {
            throw new CustomException(ErrorCode.VTON_OUTFIT_INVALID);
        }
    }

    /**
     * @param requested ids from the request (already passed {@link #checkRequestedIds})
     * @param owned     the user's clothes among them; any missing id means another user's piece or none → 404
     */
    public static VtonOutfit of(List<UUID> requested, List<Clothes> owned) {
        return of(requested, owned, null);
    }

    /** FR-49: as {@link #of(List, List)}; the candidate's kind must not be one of the owned pieces' kinds (400). */
    public static VtonOutfit of(List<UUID> requested, List<Clothes> owned, VtonExtra extra) {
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
        if (extra != null && byCategory.containsKey(extra.category())) {
            throw new CustomException(ErrorCode.VTON_OUTFIT_INVALID);
        }
        return new VtonOutfit(byCategory, extra, VtonStyle.NONE);
    }

    /** FR-50: the same outfit worn with [style]; 400 VTON_OUTFIT_INVALID when an option does not fit the pieces. */
    public VtonOutfit withStyle(VtonStyle style) {
        VtonStyle chosen = style == null ? VtonStyle.NONE : style;
        chosen.checkFits(kinds());
        return new VtonOutfit(pieces, extra, chosen);
    }

    /** Kinds of pieces in the fitting, the candidate's kind included. */
    public Set<ClothesCategory> kinds() {
        Set<ClothesCategory> kinds = EnumSet.noneOf(ClothesCategory.class);
        kinds.addAll(pieces.keySet());
        if (extra != null) {
            kinds.add(extra.category());
        }
        return kinds;
    }

    public VtonStyle style() {
        return style;
    }

    /**
     * "outer: 검정 코트; top: 흰색 셔츠; ..." in OUTER, TOP, BOTTOM, SHOES order. FR-49: the candidate piece is listed
     * in its kind's place as "outer: candidate piece".
     */
    public String garmentDesc() {
        return WEARABLE.stream()
                .map(this::describe)
                .filter(Objects::nonNull)
                .collect(Collectors.joining("; "));
    }

    private String describe(ClothesCategory category) {
        if (pieces.containsKey(category)) {
            return LABELS.get(category) + ": " + nameOf(pieces.get(category));
        }
        if (extra != null && extra.category() == category) {
            return LABELS.get(category) + ": " + EXTRA_NAME;
        }
        return null;
    }

    /**
     * Sorted ids joined by commas — part of the FR-37 reuse key. FR-49: plus the candidate's kind and photo hash.
     * FR-50: plus the chosen options in canonical order.
     */
    public String reuseKeyPart() {
        String ids = pieces.values().stream()
                .map(Clothes::getId)
                .sorted(Comparator.comparing(UUID::toString))
                .map(UUID::toString)
                .collect(Collectors.joining(","));
        return withExtra(ids);
    }

    /** FR-49: whether a candidate piece is part of the fitting. */
    public boolean hasExtra() {
        return extra != null;
    }

    // FR-50: options are appended only when chosen, so fittings without options keep their earlier keys
    private String withExtra(String key) {
        String withCandidate = extra == null ? key : key + ";" + extra.keyPart();
        return style.isEmpty() ? withCandidate : withCandidate + ";style=" + style.wireValue();
    }

    /**
     * FR-47 avatar reuse key part: "id=imageUrl" per piece, sorted by id. A piece whose photo changed (same id,
     * new image key) makes a new key.
     */
    public String piecesKey() {
        String key = pieces.values().stream()
                .sorted(Comparator.comparing(c -> c.getId().toString()))
                .map(c -> c.getId() + "=" + c.getImageUrl())
                .collect(Collectors.joining(","));
        return withExtra(key);
    }

    /** Pieces in the fitting, the candidate included. */
    public int size() {
        return pieces.size() + (extra == null ? 0 : 1);
    }

    private static String nameOf(Clothes clothes) {
        String name = clothes.getName();
        return name == null || name.isBlank() ? LABELS.get(ClothesCategory.from(clothes.getCategory())) : name.trim();
    }
}
