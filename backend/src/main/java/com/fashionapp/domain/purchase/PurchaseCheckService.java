package com.fashionapp.domain.purchase;

import com.fashionapp.domain.clothes.Clothes;
import com.fashionapp.domain.clothes.ClothesCategory;
import com.fashionapp.domain.clothes.ClothesClassification;
import com.fashionapp.domain.clothes.ClothesClassifier;
import com.fashionapp.domain.clothes.ClothesEmbedder;
import com.fashionapp.domain.clothes.ClothesEmbeddingStore;
import com.fashionapp.domain.clothes.ClothesRepository;
import com.fashionapp.domain.combo.Combo;
import com.fashionapp.domain.combo.ComboAddition;
import com.fashionapp.domain.combo.ComboCountService;
import com.fashionapp.domain.combo.ComboItem;
import com.fashionapp.domain.combo.ComboStats;
import com.fashionapp.domain.event.EventRecorder;
import com.fashionapp.domain.event.EventType;
import com.fashionapp.domain.wear.WearCalendar;
import com.fashionapp.domain.wear.WearService;
import com.fashionapp.domain.wear.WearStat;
import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
import com.fashionapp.infra.ImageKeys;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.web.multipart.MultipartFile;

import java.time.Clock;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.OptionalDouble;
import java.util.TreeMap;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.stream.Stream;

/**
 * FR-11 purchase check: classify → embed → top 3 similar pieces of the same category → +N with the combo engine →
 * rule verdict → AI picks and sentences (validated, rule fallback). The closet is unchanged; FR-12 keeps the photo
 * for 30 minutes and records the check (PurchaseRecordService), at most 30 checks a day (PurchaseDailyLimiter).
 */
@Slf4j
@Service
@RequiredArgsConstructor
public class PurchaseCheckService {

    static final int MIN_CLOSET_COMBOS = 1;
    static final int SIMILAR_LIMIT = 3;
    static final long MAX_PRICE = 100_000_000L;
    /** Same as storage.max-bytes and the multipart limit (10MB). */
    static final long MAX_IMAGE_BYTES = 10L * 1024 * 1024;

    private final ClothesRepository clothesRepository;
    private final ClothesClassifier clothesClassifier;
    private final ClothesEmbedder clothesEmbedder;
    private final ClothesEmbeddingStore embeddingStore;
    private final ComboCountService comboCountService;
    private final WearService wearService;
    private final PurchaseExplainer explainer;
    private final PurchaseCheckRules rules;
    private final PurchaseDailyLimiter dailyLimiter;
    private final PurchaseRecordService recordService;
    private final Clock clock;
    private final EventRecorder eventRecorder;

    // AI 호출(분류·임베딩·이유 문장)을 기다리는 동안 DB 커넥션을 붙잡지 않도록 트랜잭션을 걸지 않음 (ClothesService.register와 같은 이유)
    public PurchaseCheckResponse check(UUID userId, MultipartFile image, String rawPrice) {
        Long price = parsePrice(rawPrice);
        byte[] photo = ImageKeys.validate(image, MAX_IMAGE_BYTES);
        List<Clothes> closet = closetOf(userId);
        dailyLimiter.acquire(userId);
        long t0 = System.nanoTime();
        ClothesClassification item = clothesClassifier.classify(image)
                .orElseThrow(() -> new CustomException(ErrorCode.PURCHASE_CHECK_UNAVAILABLE));
        log.info("purchase.check classify={}ms", ms(t0, System.nanoTime()));
        float[] vector = embed(item);
        Judgement judgement = judge("check", userId, closet, item, vector);
        UUID checkId = recordService.open(userId, photo, image.getContentType(), judgement.context().item(),
                judgement.verdict(), judgement.plus(), price, judgement.costPerWear(price), vector);
        // FR-32: sample = judged against a closet with sample pieces, so weekly metrics can leave it out
        eventRecorder.record(userId, EventType.PURCHASE_CHECKED,
                Map.of("verdict", judgement.verdict().name(), "plus", judgement.plus(), "priced", price != null,
                        "sample", closet.stream().anyMatch(Clothes::isSampleItem)));
        return judgement.toResponse(checkId, price);
    }

    /**
     * FR-13: re-judges an undecided check with the attributes the user corrected. Classification is skipped (the
     * corrected attributes replace it); embedding, similarity, +N, verdict and sentences are computed again and the
     * record and draft are updated. Decided = 409, expired = 410. It is a correction, so the daily limit is not used.
     */
    public PurchaseCheckResponse recheck(UUID userId, UUID checkId, PurchaseAttributesRequest request) {
        PurchaseRecordService.Editable editable = recordService.editable(userId, checkId);
        ClothesClassification item = request.applyTo(editable.current());
        List<Clothes> closet = closetOf(userId);
        float[] vector = embed(item);
        Judgement judgement = judge("recheck", userId, closet, item, vector);
        recordService.reanalyzed(checkId, judgement.context().item(), judgement.verdict(), judgement.plus(),
                judgement.costPerWear(editable.price()), vector);
        return judgement.toResponse(checkId, editable.price());
    }

    /** FR-42: the closet (without the new piece) must already make at least one combo to compare against. */
    private List<Clothes> closetOf(UUID userId) {
        List<Clothes> closet = clothesRepository.findByUser_IdOrderByCreatedAtDesc(userId);
        if (comboCountService.statsFor(userId, closet).total() < MIN_CLOSET_COMBOS) {
            throw new CustomException(ErrorCode.CLOSET_TOO_SMALL);
        }
        return closet;
    }

    private float[] embed(ClothesClassification item) {
        long t0 = System.nanoTime();
        float[] vector = clothesEmbedder.embedCandidate(item)
                .orElseThrow(() -> new CustomException(ErrorCode.PURCHASE_CHECK_UNAVAILABLE));
        log.info("purchase.embed embed={}ms", ms(t0, System.nanoTime()));
        return vector;
    }

    /** Everything after the embedding: similar pieces, +N, rule verdict, expected wears and the sentences. */
    private Judgement judge(String stage, UUID userId, List<Clothes> closet, ClothesClassification item,
                            float[] vector) {
        long t0 = System.nanoTime();
        List<ClothesEmbeddingStore.SimilarityHit> hits = findSimilar(userId, item.category(), vector);
        long t1 = System.nanoTime();

        ComboAddition addition = comboCountService.additionFor(closet, toComboItem(item));
        ComboStats stats = comboCountService.statsFor(userId, closet);
        long t2 = System.nanoTime();

        Map<UUID, Clothes> byId = closet.stream().collect(Collectors.toMap(Clothes::getId, Function.identity()));
        List<PurchaseCheckResponse.Similar> similar = toSimilar(similarOnly(hits, rules), byId,
                wearService.statsFor(userId));
        PurchaseVerdict verdict = rules.verdict(topSimilarity(similar), addition.plus());
        Integer expectedWears = expectedWears(userId, closet, stats, item.category(), addition.plus());
        long t3 = System.nanoTime();

        PurchaseContext context = new PurchaseContext(toItem(item), verdict, addition.plus(), addition.before(),
                addition.after(), similar, distribution(closet), candidates(addition),
                (int) closet.stream().filter(c -> categoryOf(c) == item.category()).count(), pieceLabels(closet));
        PurchaseExplainer.Explanation explanation = explainer.explain(context);
        long t4 = System.nanoTime();

        // 판정이 느릴 때 어느 구간인지 가려내기 위한 구간별 소요 시간 (개인정보 없음)
        log.info("purchase.{} closet={} verdict={} plus={} similar={}ms combo={}ms rules={}ms explain={}ms",
                stage, closet.size(), verdict, addition.plus(), ms(t0, t1), ms(t1, t2), ms(t2, t3), ms(t3, t4));
        return new Judgement(context, addition, expectedWears, explanation);
    }

    /** One rule judgement with its sentences, before it is tied to a check id. */
    private record Judgement(PurchaseContext context, ComboAddition addition, Integer expectedWears,
                             PurchaseExplainer.Explanation explanation) {

        PurchaseVerdict verdict() {
            return context.verdict();
        }

        int plus() {
            return addition.plus();
        }

        Long costPerWear(Long price) {
            return ExpectedWears.costPerWear(price, expectedWears);
        }

        PurchaseCheckResponse toResponse(UUID checkId, Long price) {
            return new PurchaseCheckResponse(checkId, context.item(), context.verdict(), addition.plus(),
                    addition.before(), addition.after(), withNotes(context.similar(), explanation.notes()),
                    explanation.outfits(), explanation.headline(), explanation.reasons(), explanation.gap(),
                    expectedWears, price, costPerWear(price));
        }
    }

    /** Optional price in won: blank = none, otherwise a whole number 0..MAX_PRICE. */
    static Long parsePrice(String raw) {
        if (raw == null || raw.isBlank()) {
            return null;
        }
        try {
            long price = Long.parseLong(raw.trim());
            if (price < 0 || price > MAX_PRICE) {
                throw new CustomException(ErrorCode.INVALID_PURCHASE_PRICE);
            }
            return price;
        } catch (NumberFormatException e) {
            throw new CustomException(ErrorCode.INVALID_PURCHASE_PRICE);
        }
    }

    private List<ClothesEmbeddingStore.SimilarityHit> findSimilar(UUID userId, ClothesCategory category,
                                                                   float[] vector) {
        try {
            return embeddingStore.findMostSimilar(userId, category, vector, SIMILAR_LIMIT);
        } catch (RuntimeException e) {
            // Without the comparison a SIMILAR verdict could be missed, so the check is refused instead of guessed
            log.warn("purchase similarity search failed: {}", e.getClass().getSimpleName());
            throw new CustomException(ErrorCode.PURCHASE_CHECK_UNAVAILABLE);
        }
    }

    /**
     * FR-18: only closet pieces at or above the similar threshold count as "similar", so pieces below it are left out
     * of the response (the app shows the section only when the list is not empty) and of the AI context.
     */
    static List<ClothesEmbeddingStore.SimilarityHit> similarOnly(List<ClothesEmbeddingStore.SimilarityHit> hits,
                                                                 PurchaseCheckRules rules) {
        return hits.stream().filter(hit -> rules.isSimilar(hit.similarity())).toList();
    }

    static List<PurchaseCheckResponse.Similar> toSimilar(List<ClothesEmbeddingStore.SimilarityHit> hits,
                                                         Map<UUID, Clothes> closet, Map<UUID, WearStat> wears) {
        return hits.stream()
                .filter(hit -> closet.containsKey(hit.clothesId()))
                .map(hit -> {
                    WearStat wear = wears.get(hit.clothesId());
                    return new PurchaseCheckResponse.Similar(hit.clothesId(), closet.get(hit.clothesId()).getName(),
                            round4(hit.similarity()), wear == null ? 0 : (int) wear.count(),
                            wear == null ? null : wear.lastWornOn(), null);
                })
                .toList();
    }

    private static OptionalDouble topSimilarity(List<PurchaseCheckResponse.Similar> similar) {
        return similar.stream().mapToDouble(PurchaseCheckResponse.Similar::similarity).max();
    }

    private Integer expectedWears(UUID userId, List<Clothes> closet, ComboStats stats, ClothesCategory category,
                                  int plus) {
        LocalDate today = WearCalendar.today(clock);
        LocalDate firstWornOn = wearService.firstWornOn(userId).orElse(null);
        if (firstWornOn == null) {
            return null;
        }
        Map<UUID, WearStat> recent = wearService.statsBetween(userId, ExpectedWears.windowStart(today), today);
        List<Clothes> sameCategory = closet.stream().filter(c -> categoryOf(c) == category).toList();
        long recentWears = sameCategory.stream().map(c -> recent.get(c.getId())).filter(Objects::nonNull)
                .mapToLong(WearStat::count).sum();
        // A combo holds at most one piece per category, so this sum is the number of combos with that category
        int categoryCombos = sameCategory.stream().mapToInt(c -> stats.countOf(c.getId())).sum();
        return ExpectedWears.expectedWears(recentWears, plus, categoryCombos, firstWornOn, today);
    }

    /** Combos with the new piece as closet ids only, in the engine's deterministic order. */
    static List<List<UUID>> candidates(ComboAddition addition) {
        return addition.combos().stream().map(PurchaseCheckService::closetIds).toList();
    }

    private static List<UUID> closetIds(Combo combo) {
        return combo.items().stream().map(ComboItem::id).filter(Objects::nonNull).toList();
    }

    private static Map<UUID, String> pieceLabels(List<Clothes> closet) {
        return closet.stream().collect(Collectors.toMap(Clothes::getId, c -> Stream.of(
                        PurchaseFallbackText.categoryLabel(categoryOf(c)), c.getColor(), c.getName())
                .filter(Objects::nonNull).collect(Collectors.joining(" "))));
    }

    static Map<String, Integer> distribution(List<Clothes> closet) {
        Map<String, Integer> counts = new TreeMap<>();
        closet.stream().map(PurchaseCheckService::categoryOf)
                .filter(c -> c != ClothesCategory.UNCLASSIFIED)
                .forEach(c -> counts.merge(c.name(), 1, Integer::sum));
        return counts;
    }

    private static List<PurchaseCheckResponse.Similar> withNotes(List<PurchaseCheckResponse.Similar> similar,
                                                                 Map<UUID, String> notes) {
        return similar.stream()
                .map(s -> new PurchaseCheckResponse.Similar(s.id(), s.name(), s.similarity(), s.wearCount(),
                        s.lastWornAt(), notes.get(s.id())))
                .toList();
    }

    private static ComboItem toComboItem(ClothesClassification item) {
        return new ComboItem(null, item.category(), item.color(),
                item.season() == null ? null : item.season().name(), item.pattern(), item.fit(), item.material());
    }

    private static PurchaseCheckResponse.Item toItem(ClothesClassification item) {
        return new PurchaseCheckResponse.Item(item.category(), item.color(), item.name(), item.fit(),
                item.material(), item.pattern(), item.season() == null ? null : item.season().name());
    }

    private static ClothesCategory categoryOf(Clothes clothes) {
        return ClothesCategory.from(clothes.getCategory());
    }

    private static double round4(double value) {
        return Math.round(value * 10_000) / 10_000.0;
    }

    private static long ms(long from, long to) {
        return (to - from) / 1_000_000;
    }
}
