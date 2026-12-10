package com.fashionapp.domain.combo;

import com.fashionapp.domain.clothes.Clothes;
import com.fashionapp.domain.clothes.ClothesCategory;
import com.github.benmanes.caffeine.cache.Cache;
import com.github.benmanes.caffeine.cache.Caffeine;
import org.springframework.stereotype.Service;

import java.time.Duration;
import java.util.Comparator;
import java.util.List;
import java.util.UUID;

/**
 * Per-user cache in front of {@link ComboEngine}. The cached result is keyed by the user and remembers the closet
 * snapshot (the combo-relevant attributes of every piece) it was computed from, so any add, delete or edit — through
 * any code path — makes the next lookup recompute, and an unchanged closet reuses the result.
 */
@Service
public class ComboCountService {

    private static final Comparator<ComboItem> SNAPSHOT_ORDER =
            Comparator.comparing(ComboItem::id, Comparator.nullsLast(Comparator.naturalOrder()));

    private record Cached(List<ComboItem> snapshot, ComboStats stats) {
    }

    private final ComboEngine engine;
    private final Cache<UUID, Cached> cache = Caffeine.newBuilder()
            .maximumSize(10_000)
            .expireAfterAccess(Duration.ofHours(1))
            .build();

    public ComboCountService(ComboEngine engine) {
        this.engine = engine;
    }

    /** Combo counts of the user's closet given its current clothes (recomputed only when the closet changed). */
    public ComboStats statsFor(UUID userId, List<Clothes> closet) {
        List<ComboItem> snapshot = snapshotOf(closet);
        Cached cached = cache.getIfPresent(userId);
        if (cached != null && cached.snapshot().equals(snapshot)) {
            return cached.stats();
        }
        ComboStats stats = engine.count(snapshot);
        cache.put(userId, new Cached(snapshot, stats));
        return stats;
    }

    /** +N and the new valid combos when a hypothetical piece (attributes only) joins the closet. */
    public ComboAddition additionFor(List<Clothes> closet, ComboItem candidate) {
        return engine.addition(snapshotOf(closet), candidate);
    }

    /** FR-39: required combo categories (TOP/BOTTOM/SHOES) the closet has no piece of, in that order. */
    public List<ClothesCategory> missingForCombo(List<Clothes> closet) {
        return engine.missingForCombo(snapshotOf(closet));
    }

    /**
     * FR-42: per category (TOP, BOTTOM, SHOES, OUTER) the pieces owned now and the most combos one more piece of it
     * could add — a piece without attributes, which the rules treat as compatible with everything. Sorted by that
     * maximum descending, ties in TOP, BOTTOM, SHOES, OUTER order. Pure: no clock, no randomness.
     */
    public List<NextBest> nextBest(List<Clothes> closet) {
        List<ComboItem> snapshot = snapshotOf(closet);
        return NEXT_BEST_CATEGORIES.stream()
                .map(category -> new NextBest(category,
                        (int) snapshot.stream().filter(item -> item.category() == category).count(),
                        engine.addition(snapshot, blankPiece(category)).plus()))
                .sorted(Comparator.comparingInt(NextBest::maxPlus).reversed())
                .toList();
    }

    /** One row of {@link #nextBest}: pieces of the category now, and the maximum +N of one more. */
    public record NextBest(ClothesCategory category, int count, int maxPlus) {
    }

    private static final List<ClothesCategory> NEXT_BEST_CATEGORIES = List.of(
            ClothesCategory.TOP, ClothesCategory.BOTTOM, ClothesCategory.SHOES, ClothesCategory.OUTER);

    private static ComboItem blankPiece(ClothesCategory category) {
        return new ComboItem(null, category, null, null, null, null, null);
    }

    /** Drops the cached result, e.g. when the account is deleted. */
    public void evict(UUID userId) {
        cache.invalidate(userId);
    }

    private static List<ComboItem> snapshotOf(List<Clothes> closet) {
        return closet.stream().map(ComboItem::of).sorted(SNAPSHOT_ORDER).toList();
    }
}
