package com.fashionapp.ui.purchase

import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesSeason
import com.fashionapp.data.model.PurchaseCheckResult
import com.fashionapp.data.model.PurchaseVerdict
import com.fashionapp.ui.common.CollagePiece
import com.fashionapp.ui.common.displayName
import java.text.NumberFormat
import java.util.Locale
import kotlin.math.roundToInt

/** Card background of a verdict (ui-spec 결과 4). Mapped to theme colors by the screen. */
enum class VerdictCardTone { BEIGE, INK, WHITE }

/** Badge background of a verdict: brown + white text, white + black text, light beige + black text. */
enum class VerdictBadgeTone { BROWN, WHITE, LIGHT_BEIGE }

data class VerdictStyle(val card: VerdictCardTone, val badge: VerdictBadgeTone, val label: String)

/** One "비슷한 내 옷" row. photoUrl comes from the closet list (null while it is not loaded). */
data class SimilarRow(
    val id: String,
    val name: String,
    val note: String?,
    val photoUrl: String?,
    val wearText: String,
    val similarityText: String
)

/**
 * One representative combo card. [photoUrls] are the closet pieces' photos; [pieces] is the FR-40 collage
 * input with the new piece first (isNew), and [namesText] the one-line names under the collage.
 */
data class OutfitCard(
    val label: String,
    val photoUrls: List<String?>,
    val pieces: List<CollagePiece> = emptyList(),
    val namesText: String = ""
)

/** Everything the result screen shows, derived from the server result only (numbers are never computed here). */
data class PurchaseResultUi(
    val title: String,
    val priceText: String?,
    val attributeChips: List<String>,
    val plusText: String,
    val comboChangeText: String,
    val comboTitle: String,
    val comboLine: String,
    val costPerWearText: String,
    val hasCostPerWear: Boolean,
    val verdict: VerdictStyle?,
    val headline: String?,
    val reasons: List<String>,
    val similar: List<SimilarRow>,
    val outfits: List<OutfitCard>,
    val outfitHeaderText: String,
    val gap: String?
)

object PurchaseResultFormatter {

    const val DEFAULT_TITLE = "옷"
    const val DEFAULT_OUTFIT_LABEL = "데일리"
    const val MSG_COST_PENDING = "착용 기록이 쌓이면 1회당 가격을 알려드려요"
    const val TITLE_COMBO_UP = "이 옷을 사면 코디가 늘어나요"
    const val TITLE_COMBO_SAME = "이 옷으로는 코디가 늘지 않아요"
    const val MSG_COMBO_UP ="내 옷장 옷과 새로 맞춰 입을 수 있어요"
    const val MSG_COMBO_SAME = "지금 옷장으로는 새 코디가 생기지 않아요"

    fun verdictStyle(verdict: PurchaseVerdict): VerdictStyle = when (verdict) {
        PurchaseVerdict.SIMILAR -> VerdictStyle(VerdictCardTone.BEIGE, VerdictBadgeTone.BROWN, verdict.label)
        PurchaseVerdict.BUY -> VerdictStyle(VerdictCardTone.INK, VerdictBadgeTone.WHITE, verdict.label)
        PurchaseVerdict.THINK -> VerdictStyle(VerdictCardTone.WHITE, VerdictBadgeTone.LIGHT_BEIGE, verdict.label)
    }

    /**
     * [closet] maps closet clothes id to the piece (photo, kind, name). [newPhoto] is the Coil model of the
     * photo being judged, drawn as the new piece in each combo collage.
     */
    fun format(result: PurchaseCheckResult, closet: Map<String, Clothes>, newPhoto: Any? = null): PurchaseResultUi {
        val outfits = result.outfits.orEmpty().take(MAX_OUTFITS)
        val title = result.item?.name?.takeIf { it.isNotBlank() } ?: result.item?.category?.label ?: DEFAULT_TITLE
        val newPiece = CollagePiece(NEW_PIECE_KEY, result.item?.category, title, newPhoto, isNew = true)
        val closetPhotos = closet.mapValues { it.value.imageUrl }
        return PurchaseResultUi(
            title = title,
            priceText = result.price?.let { "${won(it)} · 직접 입력" },
            attributeChips = attributeChips(result),
            plusText = "+${result.plus}",
            comboChangeText = "지금 ${result.comboCountBefore}개 → ${result.comboCountAfter}개",
            comboTitle = if (result.plus > 0) TITLE_COMBO_UP else TITLE_COMBO_SAME,
            comboLine = if (result.plus > 0) MSG_COMBO_UP else MSG_COMBO_SAME,
            costPerWearText = costPerWearText(result),
            hasCostPerWear = result.costPerWear != null,
            verdict = result.verdict?.let(::verdictStyle),
            headline = result.headline?.takeIf { it.isNotBlank() },
            reasons = result.reasons.orEmpty().filter { it.isNotBlank() }.take(MAX_REASONS),
            similar = result.similar.orEmpty().map { similar ->
                SimilarRow(
                    id = similar.id,
                    name = similar.name?.takeIf { it.isNotBlank() } ?: DEFAULT_TITLE,
                    note = similar.note?.takeIf { it.isNotBlank() },
                    photoUrl = closetPhotos[similar.id],
                    wearText = "착용 ${similar.wearCount}회",
                    similarityText = "${(similar.similarity * 100).roundToInt()}%"
                )
            },
            outfits = outfits.map { outfit ->
                val pieces = listOf(newPiece) + outfit.clothesIds.map { closetPiece(it, closet[it]) }
                OutfitCard(
                    label = outfit.label?.takeIf { it.isNotBlank() } ?: DEFAULT_OUTFIT_LABEL,
                    photoUrls = outfit.clothesIds.map { closetPhotos[it] },
                    pieces = pieces,
                    namesText = pieces.joinToString(" · ") { it.name }
                )
            },
            outfitHeaderText = "${result.plus}개 중 대표",
            gap = result.gap?.takeIf { it.isNotBlank() }
        )
    }

    /** Category, color, fit, material, pattern, season; unknown (null) attributes are left out. */
    fun attributeChips(result: PurchaseCheckResult): List<String> {
        val item = result.item ?: return emptyList()
        return listOfNotNull(
            item.category?.label,
            item.color,
            item.fit,
            item.material,
            item.pattern,
            item.season?.let { ClothesSeason.parse(it)?.label ?: it }
        ).filter { it.isNotBlank() }
    }

    fun costPerWearText(result: PurchaseCheckResult): String {
        val cost = result.costPerWear ?: return MSG_COST_PENDING
        val wears = result.expectedWears ?: return "한 번 입을 때 약 ${won(cost)}"
        return "한 번 입을 때 약 ${won(cost)} · 1년에 예상 ${wears}회"
    }

    fun won(amount: Long): String = NumberFormat.getNumberInstance(Locale.KOREA).format(amount) + "원"

    /** A closet piece of a combo. Until the closet list loads it is an unnamed placeholder ("내 옷"). */
    private fun closetPiece(id: String, clothes: Clothes?): CollagePiece =
        CollagePiece(id, clothes?.category, clothes?.displayName() ?: DEFAULT_CLOSET_NAME, clothes?.imageUrl)

    const val NEW_PIECE_KEY = "new"
    const val DEFAULT_CLOSET_NAME = "내 옷"
    /** ui-spec 결과 6: up to 4 representative combos in a 2-column grid. */
    const val MAX_OUTFITS = 4
    private const val MAX_REASONS = 3
}
