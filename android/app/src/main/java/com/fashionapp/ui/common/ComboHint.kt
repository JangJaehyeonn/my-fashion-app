package com.fashionapp.ui.common

import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory

/**
 * FR-39: the line that explains a zero combo count. The missing categories come from the server
 * (`missingForCombo` of GET /api/clothes/summary); the app does not decide them on its own.
 */
object ComboHint {

    const val SAMPLE_BUTTON = "샘플 옷장으로 먼저 써보기"
    const val SAMPLE_CREATING = "샘플 옷장을 만드는 중…"
    const val MSG_SAMPLE_FAILED = "샘플 옷장을 만들지 못했어요. 다시 시도해주세요."
    const val REGISTER_BUTTON = "옷 등록하기"

    /**
     * "신발을 1벌 등록하면 코디를 만들 수 있어요", or with several kinds "하의·신발을 1벌씩 등록하면…".
     * Null when nothing is missing or the closet can already make a combo.
     */
    fun text(comboCount: Int?, missing: List<ClothesCategory>): String? {
        if (comboCount != 0 || missing.isEmpty()) return null
        return "${registerPhrase(missing)} 코디를 만들 수 있어요"
    }

    /** FR-42: the kinds a first combo needs, in this order. */
    val REQUIRED: List<ClothesCategory> = listOf(ClothesCategory.TOP, ClothesCategory.BOTTOM, ClothesCategory.SHOES)

    /** FR-42: required kinds with no classified piece in [clothes] (same rule as the server's missingForCombo). */
    fun missingIn(clothes: List<Clothes>): List<ClothesCategory> =
        REQUIRED.filter { kind -> clothes.none { !it.isUnclassified && it.category == kind } }

    /**
     * FR-42 compare tab guide while the closet makes no combo: "신발을 1벌 등록하면 비교할 수 있어요" (only the
     * missing kinds). When every kind is there but nothing goes together, all three kinds are named.
     */
    fun compareGuide(missing: List<ClothesCategory>): String =
        "${registerPhrase(missing.ifEmpty { REQUIRED })} 비교할 수 있어요"

    /** "신발을 1벌 등록하면" or "하의·신발을 1벌씩 등록하면". */
    private fun registerPhrase(missing: List<ClothesCategory>): String {
        val names = missing.joinToString("·") { it.label }
        val each = if (missing.size > 1) "씩" else ""
        return "$names${objectParticle(names)} 1벌$each 등록하면"
    }

    /** 을 after a final consonant (받침), 를 otherwise. Non-Hangul endings get 를. */
    fun objectParticle(word: String): String {
        val last = word.lastOrNull() ?: return "를"
        if (last !in '가'..'힣') return "를"
        return if ((last - '가') % 28 != 0) "을" else "를"
    }
}
