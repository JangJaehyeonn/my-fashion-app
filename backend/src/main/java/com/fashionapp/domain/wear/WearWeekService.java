package com.fashionapp.domain.wear;

import com.fashionapp.domain.clothes.Clothes;
import com.fashionapp.domain.clothes.ClothesCategory;
import com.fashionapp.domain.clothes.ClothesRepository;
import com.fashionapp.global.exception.CustomException;
import com.fashionapp.global.exception.ErrorCode;
import com.fashionapp.infra.ImageStorage;
import lombok.RequiredArgsConstructor;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.LocalDate;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * FR-43: the week (Monday–Sunday, Korean calendar) of wear records for the weekly outfit share card.
 * Computed from wear_records only; the week is fixed by the requested date, so no clock is read here.
 */
@Service
@RequiredArgsConstructor
public class WearWeekService {

    static final int DAYS_IN_WEEK = 7;

    /** Within a day: outer, top, bottom, shoes, etc., then id (deterministic). */
    private static final List<ClothesCategory> CATEGORY_ORDER = List.of(
            ClothesCategory.OUTER, ClothesCategory.TOP, ClothesCategory.BOTTOM, ClothesCategory.SHOES,
            ClothesCategory.ETC, ClothesCategory.UNCLASSIFIED);
    private static final Comparator<WearWeekResponse.Piece> PIECE_ORDER =
            Comparator.comparingInt((WearWeekResponse.Piece p) -> CATEGORY_ORDER.indexOf(p.category()))
                    .thenComparing(WearWeekResponse.Piece::id);

    private final WearRecordRepository wearRecordRepository;
    private final ClothesRepository clothesRepository;
    private final ImageStorage imageStorage;

    @Transactional(readOnly = true)
    public WearWeekResponse week(UUID userId, String rawDate) {
        LocalDate start = WearCalendar.weekStart(parseDate(rawDate));
        LocalDate end = start.plusDays(DAYS_IN_WEEK - 1);
        List<WearRecord> records = wearRecordRepository.findByUserIdAndWornOnBetween(userId, start, end);
        Map<UUID, WearWeekResponse.Piece> pieces = piecesOf(userId, records);
        Map<LocalDate, Set<UUID>> idsByDay = groupByDay(records, pieces.keySet());
        List<WearWeekResponse.Day> days = new ArrayList<>(DAYS_IN_WEEK);
        for (int i = 0; i < DAYS_IN_WEEK; i++) {
            LocalDate day = start.plusDays(i);
            days.add(new WearWeekResponse.Day(day, dayPieces(idsByDay.get(day), pieces)));
        }
        int distinct = (int) idsByDay.values().stream().flatMap(Set::stream).distinct().count();
        return new WearWeekResponse(start, end, idsByDay.size(), distinct, days);
    }

    /** Only the user's own clothes that still exist are shown. */
    private Map<UUID, WearWeekResponse.Piece> piecesOf(UUID userId, List<WearRecord> records) {
        Set<UUID> ids = records.stream().map(WearRecord::getClothesId).collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return Map.of();
        }
        return clothesRepository.findByUser_IdAndIdIn(userId, ids).stream()
                .map(this::toPiece)
                .collect(Collectors.toMap(WearWeekResponse.Piece::id, Function.identity()));
    }

    private WearWeekResponse.Piece toPiece(Clothes clothes) {
        return new WearWeekResponse.Piece(clothes.getId(), clothes.getName(),
                ClothesCategory.from(clothes.getCategory()), imageStorage.resolveUrl(clothes.getImageUrl()));
    }

    /** Same piece twice on one day is listed once. Days whose pieces are all gone count as unrecorded. */
    private static Map<LocalDate, Set<UUID>> groupByDay(List<WearRecord> records, Set<UUID> known) {
        Map<LocalDate, Set<UUID>> byDay = new TreeMap<>();
        for (WearRecord record : records) {
            if (known.contains(record.getClothesId())) {
                byDay.computeIfAbsent(record.getWornOn(), d -> new TreeSet<>()).add(record.getClothesId());
            }
        }
        return byDay;
    }

    private static List<WearWeekResponse.Piece> dayPieces(Set<UUID> ids, Map<UUID, WearWeekResponse.Piece> pieces) {
        if (ids == null) {
            return List.of();
        }
        return ids.stream().map(pieces::get).filter(Objects::nonNull).sorted(PIECE_ORDER).toList();
    }

    private static LocalDate parseDate(String raw) {
        if (raw == null || raw.isBlank()) {
            throw new CustomException(ErrorCode.INVALID_WEAR_WEEK_DATE);
        }
        try {
            return LocalDate.parse(raw.trim());
        } catch (DateTimeParseException e) {
            throw new CustomException(ErrorCode.INVALID_WEAR_WEEK_DATE);
        }
    }
}
