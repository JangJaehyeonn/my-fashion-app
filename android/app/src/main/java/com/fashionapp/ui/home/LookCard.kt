package com.fashionapp.ui.home

import com.fashionapp.data.model.ClosetOutfit
import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.ui.common.CollagePiece
import com.fashionapp.ui.common.displayName

data class LookCard(
    val items: List<Clothes>,
    val reason: String,
    val styleTag: String,
    // FR-29: the long-unworn piece this look brings back (null = not a revived look)
    val revivedClothesId: String? = null
)

// 카드에 표시되는 순서 (아우터 → 상의 → 하의 → 신발 → 기타)
private val DISPLAY_ORDER = listOf(
    ClothesCategory.OUTER, ClothesCategory.TOP, ClothesCategory.BOTTOM, ClothesCategory.SHOES, ClothesCategory.ETC
)

fun ClosetOutfit.toLookCard() = LookCard(
    items = items.sortedBy { DISPLAY_ORDER.indexOf(it.category) },
    reason = reason,
    styleTag = styleTag,
    revivedClothesId = revivedClothesId?.takeIf { revived && items.any { item -> item.id == it } }
)

/** FR-40: the look's pieces for the outfit collage, in display order. */
fun LookCard.collagePieces(): List<CollagePiece> = items.map { item ->
    CollagePiece(key = item.id, category = item.category, name = item.displayName(), image = item.imageUrl)
}
