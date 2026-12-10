package com.fashionapp.ui.common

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
        val names = missing.joinToString("·") { it.label }
        val each = if (missing.size > 1) "씩" else ""
        return "$names${objectParticle(names)} 1벌$each 등록하면 코디를 만들 수 있어요"
    }

    /** 을 after a final consonant (받침), 를 otherwise. Non-Hangul endings get 를. */
    fun objectParticle(word: String): String {
        val last = word.lastOrNull() ?: return "를"
        if (last !in '가'..'힣') return "를"
        return if ((last - '가') % 28 != 0) "을" else "를"
    }
}
