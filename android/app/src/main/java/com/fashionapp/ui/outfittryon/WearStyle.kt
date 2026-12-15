package com.fashionapp.ui.outfittryon

import com.fashionapp.data.model.ClothesCategory

/**
 * FR-50 '입는 방식' chip groups. Each group fits the outfit only with certain kinds of pieces (the server checks the
 * same rule and answers 400 VTON_OUTFIT_INVALID otherwise).
 */
enum class StyleGroup(val label: String) {
    /** 상의를 넣을지·뺄지 — needs a top and a bottom. */
    TOP("상의"),
    /** 소매 — needs a top or an outer. */
    SLEEVES("소매"),
    /** 바지 단 — needs a bottom. */
    PANTS("바지");

    fun fits(kinds: Set<ClothesCategory>): Boolean = when (this) {
        TOP -> ClothesCategory.TOP in kinds && ClothesCategory.BOTTOM in kinds
        SLEEVES -> ClothesCategory.TOP in kinds || ClothesCategory.OUTER in kinds
        PANTS -> ClothesCategory.BOTTOM in kinds
    }
}

/** FR-50 options; [name] is what the server receives in styleOptions (never a sentence). */
enum class StyleOption(val group: StyleGroup, val label: String) {
    TOP_TUCKED_IN(StyleGroup.TOP, "넣어 입기"),
    TOP_UNTUCKED(StyleGroup.TOP, "빼 입기"),
    SLEEVES_ROLLED(StyleGroup.SLEEVES, "걷기"),
    SLEEVES_LONG(StyleGroup.SLEEVES, "내리기"),
    PANTS_CUFFED(StyleGroup.PANTS, "단 접기"),
    PANTS_LONG(StyleGroup.PANTS, "그대로");

    companion object {
        fun of(group: StyleGroup): List<StyleOption> = entries.filter { it.group == group }
    }
}

/** FR-50: at most one option per group; nothing chosen is the default. */
data class WearStyle(val choices: Map<StyleGroup, StyleOption> = emptyMap()) {

    val count: Int get() = choices.size
    val isEmpty: Boolean get() = choices.isEmpty()

    fun isChosen(option: StyleOption): Boolean = choices[option.group] == option

    /** Chooses [option] (replacing its group's other option); choosing the chosen one again clears the group. */
    fun toggle(option: StyleOption): WearStyle =
        if (isChosen(option)) copy(choices = choices - option.group) else copy(choices = choices + (option.group to option))

    /**
     * FR-51: puts the options chosen from a sentence on the chips — each one replaces its group's choice, groups the
     * sentence did not mention stay as they were. Unknown names are ignored.
     */
    fun withNames(names: List<String>): WearStyle {
        val options = names.mapNotNull { name -> StyleOption.entries.firstOrNull { it.name == name } }
        return copy(choices = choices + options.associateBy { it.group })
    }

    /** Drops the groups that no longer fit [kinds] (e.g. the bottom was removed → no 바지 단). */
    fun fittedTo(kinds: Set<ClothesCategory>): WearStyle = copy(choices = choices.filterKeys { it.fits(kinds) })

    /** "TOP_TUCKED_IN,SLEEVES_ROLLED" in a fixed order, or null when nothing is chosen. */
    val wireValue: String?
        get() = StyleOption.entries.filter { isChosen(it) }.takeIf { it.isNotEmpty() }?.joinToString(",") { it.name }
}
