package com.fashionapp.ui.closet

import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.data.model.NextBest
import com.fashionapp.ui.common.ComboHint

/**
 * FR-42: the sheet shown once a registration ends. Numbers come from the register API (comboCountBefore/After);
 * several photos show the total from the first piece's before to the last piece's after.
 */
data class RegisterReward(
    val title: String,
    /** Photo of the registered piece (the last one when several were registered). */
    val imageUrl: String?,
    val before: Int,
    val after: Int,
    /** Required kinds the closet still has none of; named only when nothing was gained. */
    val missing: List<ClothesCategory>,
    val pieceCount: Int
) {
    val plus: Int
        get() = after - before

    /** false = "+0": a line and the missing kinds instead of the gradient card. */
    val gained: Boolean
        get() = plus > 0

    val plusText: String
        get() = "+$plus"

    val gainedText: String
        get() = "코디가 ${plus}개 늘었어요"

    val countsText: String
        get() = "만들 수 있는 코디 ${before}개 → ${after}개"

    val noGainText: String
        get() = if (pieceCount > 1) NO_GAIN_SEVERAL else NO_GAIN_ONE

    /** FR-39 wording, e.g. "신발을 1벌 등록하면 코디를 만들 수 있어요"; null when gained or nothing is missing. */
    val missingText: String?
        get() = if (gained) null else ComboHint.text(0, missing)

    companion object {
        const val NO_GAIN_ONE = "이 옷은 아직 코디에 들어가지 않았어요"
        const val NO_GAIN_SEVERAL = "등록한 옷은 아직 코디에 들어가지 않았어요"
        const val SHOW_OUTFITS = "늘어난 코디 보기"
        const val REGISTER_MORE = "옷 더 등록하기"

        /**
         * The sheet for the pieces registered in one go (in order), or null when there is nothing to show:
         * no piece was registered, or every piece is unclassified (or came from a server without the counts).
         * [closet] is the closet with the new pieces, for the missing kinds.
         */
        fun of(added: List<Clothes>, closet: List<Clothes>): RegisterReward? {
            val counted = added.filter { !it.isUnclassified && it.comboCountBefore != null && it.comboCountAfter != null }
            if (counted.isEmpty()) return null
            val shown = counted.last()
            return RegisterReward(
                title = titleOf(added),
                imageUrl = shown.imageUrl,
                before = counted.first().comboCountBefore ?: 0,
                after = shown.comboCountAfter ?: 0,
                missing = ComboHint.missingIn(closet),
                pieceCount = added.size
            )
        }

        private fun titleOf(added: List<Clothes>): String {
            if (added.size > 1) return "옷 ${added.size}벌을 등록했어요"
            val one = added.single()
            val name = one.name?.takeIf { it.isNotBlank() } ?: one.category.label
            return "$name${ComboHint.objectParticle(name)} 등록했어요"
        }
    }
}

/** FR-42 one row of "다음에 등록하면 좋은 옷". */
data class NextBestRow(val category: ClothesCategory, val label: String, val plusText: String) {
    companion object {
        const val TITLE = "다음에 등록하면 좋은 옷"
        const val SUBTITLE = "지금 옷장 기준, 한 벌 더 있을 때 늘어날 수 있는 코디예요"
        const val FOOTNOTE =
            "'최대'는 새 옷이 가진 옷 모두와 어울린다고 쳤을 때 숫자예요. 실제 옷을 찍으면 살까 말까에서 정확한 +N을 알려줘요."
        const val MAX_ROWS = 3

        /** Server order kept; rows with maxPlus 0 (or an unknown kind) are hidden, at most [MAX_ROWS]. */
        fun rows(nextBest: List<NextBest>): List<NextBestRow> =
            nextBest.mapNotNull { row ->
                val kind = row.category ?: return@mapNotNull null
                if (row.maxPlus <= 0) return@mapNotNull null
                val label = if (row.count == 0) "${kind.label} 1벌" else "${kind.label} 1벌 더"
                NextBestRow(kind, label, "최대 +${row.maxPlus}")
            }.take(MAX_ROWS)
    }
}
