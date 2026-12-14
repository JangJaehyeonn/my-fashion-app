package com.fashionapp.ui.fitting

import com.fashionapp.data.model.ClothesCategory

/**
 * FR-49 '이 옷은' chips on the fitting screen: the kind preselected from words in the product title.
 * Checked in outer, top, bottom, shoes order so "데님 자켓" is an outer and "후드 집업 자켓" too. No match = none.
 */
object CandidateKind {

    /** Chip order on the screen. */
    val CHOICES = listOf(ClothesCategory.OUTER, ClothesCategory.TOP, ClothesCategory.BOTTOM, ClothesCategory.SHOES)

    private val KEYWORDS: List<Pair<ClothesCategory, List<String>>> = listOf(
        ClothesCategory.OUTER to listOf("코트", "자켓","점퍼", "패딩", "가디건"),
        ClothesCategory.TOP to listOf("맨투맨", "니트", "셔츠", "티", "후드", "스웨트"),
        ClothesCategory.BOTTOM to listOf("팬츠", "슬랙스", "청바지", "데님", "스커트", "바지"),
        ClothesCategory.SHOES to listOf("스니커즈", "로퍼", "부츠", "구두", "운동화")
    )

    fun fromTitle(title: String?): ClothesCategory? {
        if (title.isNullOrBlank()) return null
        val text = title.replace(" ", "")
        return KEYWORDS.firstOrNull { (_, words) -> words.any { it in text } }?.first
    }
}
