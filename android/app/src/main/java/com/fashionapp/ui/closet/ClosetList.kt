package com.fashionapp.ui.closet

import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory
import java.time.LocalDate
import java.time.temporal.ChronoUnit

/** FR-19 sort orders of the closet grid. */
enum class ClosetSort(val label: String) {
    MOST_COMBOS("코디 많은 순"),
    LEAST_WORN("적게 입은 순"),
    RECENT("최근 등록")
}

/** Top-left card badge. Only one is shown, in this priority order (ui-spec). */
enum class ClothesBadge(val label: String) {
    LAUNDRY("세탁 중"),
    UNCLASSIFIED("미분류 · 확인 필요"),
    // FR-32: piece from the sample closet
    SAMPLE("샘플"),
    UNWORN("잘 안 입는 옷"),
    NEW("NEW")
}

/** Summary row: combos the closet can make, wears this month, classified pieces never worn after the grace period. */
data class ClosetSummaryRow(
    val comboCount: Int? = null,
    val monthWearCount: Int? = null,
    // null = the closet list could not be loaded (the cell shows "-")
    val unwornCount: Int? = 0
) {
    companion object {
        /** FR-19: every cell shows "-" while the closet list failed to load. */
        val UNKNOWN = ClosetSummaryRow(comboCount = null, monthWearCount = null, unwornCount = null)
    }
}

/** FR-19: result of the last closet list request. */
enum class ClosetLoadState { LOADING, SUCCESS, FAILED }

/** FR-19: what the area under the sort row shows. */
enum class ClosetBody {
    /** Spinner: nothing to show yet and a request is in flight. */
    LOADING,
    /** "옷장을 불러오지 못했어요" + "다시 시도": the list failed and nothing was loaded. */
    FAILED,
    /** "아직 등록된 옷이 없어요": the list loaded and the closet has 0 pieces. */
    EMPTY,
    /** "이 카테고리에 등록된 옷이 없어요": the closet has pieces but the filter shows none. */
    EMPTY_FILTERED,
    GRID
}

/**
 * FR-42 (#166): full-width items above the clothes cards inside the one closet grid.
 * Only the title row stays fixed; everything listed here scrolls with the cards.
 */
enum class ClosetHeaderItem {
    SAMPLE_NOTICE,
    SUMMARY,
    COMBO_HINT,
    NEXT_BEST,
    CHIPS,
    SORT,
    REGISTER_PROGRESS,
    /** Spinner, load failure or empty closet message; shown instead of the cards. */
    BODY_STATE
}

object ClosetList {

    const val MSG_LOAD_FAILED = "옷장을 불러오지 못했어요"

    /** FR-42 (#166): the grid's full-width items in display order; the cards follow them. */
    fun headerItems(
        hasSampleNotice: Boolean,
        hasComboHint: Boolean,
        hasNextBest: Boolean,
        isRegistering: Boolean,
        body: ClosetBody
    ): List<ClosetHeaderItem> = buildList {
        if (hasSampleNotice) add(ClosetHeaderItem.SAMPLE_NOTICE)
        add(ClosetHeaderItem.SUMMARY)
        if (hasComboHint) add(ClosetHeaderItem.COMBO_HINT)
        // the next-best card only sits on top of a loaded closet grid
        if (hasNextBest && body == ClosetBody.GRID) add(ClosetHeaderItem.NEXT_BEST)
        add(ClosetHeaderItem.CHIPS)
        add(ClosetHeaderItem.SORT)
        if (isRegistering) add(ClosetHeaderItem.REGISTER_PROGRESS)
        if (body != ClosetBody.GRID) add(ClosetHeaderItem.BODY_STATE)
    }

    /**
     * FR-42 (#166): after a filter or sort change the list goes back up to the chip row.
     * Returns the item index to scroll to, or null when the chips are already below the top edge
     * (the user is still looking at the header, so nothing moves).
     */
    fun scrollTargetOnViewChange(headers: List<ClosetHeaderItem>, firstVisibleIndex: Int): Int? {
        val chipIndex = headers.indexOf(ClosetHeaderItem.CHIPS)
        return if (chipIndex >= 0 && firstVisibleIndex >= chipIndex) chipIndex else null
    }

    /**
     * FR-19: a failed or unfinished load is never shown as an empty closet.
     * A failed reload that still has the previous pieces keeps showing them.
     */
    fun body(state: ClosetLoadState, closetEmpty: Boolean, gridEmpty: Boolean): ClosetBody = when {
        closetEmpty && state == ClosetLoadState.FAILED -> ClosetBody.FAILED
        closetEmpty && state == ClosetLoadState.LOADING -> ClosetBody.LOADING
        closetEmpty -> ClosetBody.EMPTY
        gridEmpty -> ClosetBody.EMPTY_FILTERED
        else -> ClosetBody.GRID
    }

    // Newest first; createdAt is ISO-8601 so string order is time order. Missing dates go last.
    private val RECENT_FIRST: Comparator<Clothes> =
        compareByDescending<Clothes, String?>(nullsFirst()) { it.createdAt }

    private val TIE_BREAK: Comparator<Clothes> = RECENT_FIRST.thenBy { it.id }

    /** A piece registered fewer days ago than this has not had a chance to be worn yet (ui-spec). */
    const val UNWORN_GRACE_DAYS = 30L

    /**
     * Classified, registered at least [UNWORN_GRACE_DAYS] days before [today] and the server says it was never worn.
     * Unknown (null) counts and a missing or unreadable createdAt are not treated as unworn.
     */
    fun isUnworn(clothes: Clothes, today: LocalDate): Boolean {
        if (clothes.isUnclassified || clothes.wearCount != 0) return false
        val registered = registeredDate(clothes.createdAt) ?: return false
        return ChronoUnit.DAYS.between(registered, today) >= UNWORN_GRACE_DAYS
    }

    fun unwornCount(clothes: List<Clothes>, today: LocalDate): Int = clothes.count { isUnworn(it, today) }

    // createdAt is ISO-8601 ("2026-11-01T10:00:00", maybe with an offset); the date part is enough for whole days
    private fun registeredDate(createdAt: String?): LocalDate? =
        createdAt?.takeIf { it.length >= 10 }?.let { runCatching { LocalDate.parse(it.substring(0, 10)) }.getOrNull() }

    /** [laundryOnly] (FR-30 laundry basket chip) shows only pieces in the laundry, across all categories. */
    fun filter(clothes: List<Clothes>, category: ClothesCategory?, laundryOnly: Boolean = false): List<Clothes> = when {
        laundryOnly -> clothes.filter { it.isInLaundry }
        category == null -> clothes
        else -> clothes.filter { it.category == category }
    }

    fun laundryCount(clothes: List<Clothes>): Int = clothes.count { it.isInLaundry }

    fun sampleCount(clothes: List<Clothes>): Int = clothes.count { it.isSample }

    /** FR-32 notice line above the summary row; null (hidden) when there are no sample pieces. */
    fun sampleNotice(sampleCount: Int): String? =
        if (sampleCount > 0) "샘플 옷 ${sampleCount}벌 · 내 옷을 등록하면 지워 주세요" else null

    fun sort(clothes: List<Clothes>, sort: ClosetSort): List<Clothes> = clothes.sortedWith(comparator(sort))

    private fun comparator(sort: ClosetSort): Comparator<Clothes> = when (sort) {
        ClosetSort.MOST_COMBOS -> compareByDescending<Clothes> { it.comboCount ?: 0 }.then(TIE_BREAK)
        // Fewest wears first; among equals the one worn longest ago (never worn = no date) comes first
        ClosetSort.LEAST_WORN -> compareBy<Clothes> { it.wearCount ?: 0 }
            .thenBy(nullsFirst()) { it.lastWornAt }
            .then(TIE_BREAK)
        ClosetSort.RECENT -> TIE_BREAK
    }

    fun badge(clothes: Clothes, boughtIds: Set<String>, today: LocalDate): ClothesBadge? = when {
        clothes.isInLaundry -> ClothesBadge.LAUNDRY
        clothes.isUnclassified -> ClothesBadge.UNCLASSIFIED
        clothes.isSample -> ClothesBadge.SAMPLE
        isUnworn(clothes, today) -> ClothesBadge.UNWORN
        clothes.id in boughtIds -> ClothesBadge.NEW
        else -> null
    }

    /** Bottom-left photo badge: the server's combo count, or "코디 계산 전" for unclassified pieces. */
    fun comboLabel(clothes: Clothes): String =
        if (clothes.isUnclassified || clothes.comboCount == null) "코디 계산 전" else "코디 ${clothes.comboCount}개"

    /** Wear line under the card: "착용 N회", or "아직 안 입었어요" for zero. Null when the server sent no count. */
    fun wearLabel(clothes: Clothes): String? = when (val count = clothes.wearCount) {
        null -> null
        0 -> "아직 안 입었어요"
        else -> "착용 ${count}회"
    }

    /** FR-39 (#173): shown in place of a count the app does not know. */
    const val UNKNOWN_COUNT = "—"

    /**
     * FR-39 (#173): counts only once the closet is known (a load succeeded or pieces are shown).
     * A failed or unfinished first load gives an empty map, so nothing reads as "0".
     */
    fun countsOrEmpty(clothes: List<Clothes>, state: ClosetLoadState): Map<ClothesCategory?, Int> =
        if (state == ClosetLoadState.SUCCESS || clothes.isNotEmpty()) countByCategory(clothes) else emptyMap()

    /** Title "옷장 N"; "옷장" alone while the total is unknown. */
    fun title(total: Int?): String = if (total == null) "옷장" else "옷장 $total"

    /** Chip and sort row number; [UNKNOWN_COUNT] while unknown. */
    fun countText(count: Int?): String = count?.toString() ?: UNKNOWN_COUNT

    fun countByCategory(clothes: List<Clothes>): Map<ClothesCategory?, Int> = buildMap {
        put(null, clothes.size)
        ClothesCategory.entries.forEach { c -> put(c, clothes.count { it.category == c }) }
    }
}
