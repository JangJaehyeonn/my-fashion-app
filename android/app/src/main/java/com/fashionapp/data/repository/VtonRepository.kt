package com.fashionapp.data.repository

import com.fashionapp.data.api.VtonApi
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.data.model.VtonQuota
import com.fashionapp.data.model.VtonResult
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class VtonRepository @Inject constructor(
    private val vtonApi: VtonApi
) {
    suspend fun tryOn(
        personImage: MultipartBody.Part,
        garmentImage: MultipartBody.Part,
        garmentDesc: RequestBody
    ): Result<VtonResult> = runCatching {
        vtonApi.tryOn(personImage, garmentImage, garmentDesc).data ?: error("가상 피팅 실패")
    }

    /**
     * FR-45: the person photo, the outfit board PNG and the pieces drawn on it.
     * FR-49: [extra] is the candidate piece (also drawn on the board) sent as extraGarment + extraCategory.
     */
    suspend fun tryOnOutfit(
        personImage: MultipartBody.Part,
        boardPng: ByteArray,
        clothesIds: List<String>,
        extra: ExtraGarment? = null
    ): Result<VtonResult> = runCatching {
        val board = MultipartBody.Part.createFormData(GARMENT_FIELD, BOARD_FILE, boardPng.toRequestBody(PNG))
        vtonApi.tryOnOutfit(personImage, board, outfitParts(clothesIds, extra)).data ?: error("가상 피팅 실패")
    }

    /** FR-47: the outfit board PNG and its pieces fitted on the user's avatar (no person photo). FR-49: [extra]. */
    suspend fun tryOnAvatarOutfit(
        boardPng: ByteArray,
        clothesIds: List<String>,
        extra: ExtraGarment? = null
    ): Result<VtonResult> = runCatching {
        val board = MultipartBody.Part.createFormData(GARMENT_FIELD, BOARD_FILE, boardPng.toRequestBody(PNG))
        vtonApi.tryOnAvatar(board, outfitParts(clothesIds, extra), "true".toRequestBody(TEXT)).data
            ?: error("가상 피팅 실패")
    }

    // One "clothesIds" part per piece, then the candidate's file and kind (FR-49)
    private fun outfitParts(clothesIds: List<String>, extra: ExtraGarment?): List<MultipartBody.Part> {
        val ids = clothesIds.map { MultipartBody.Part.createFormData(CLOTHES_IDS_FIELD, it) }
        if (extra == null) return ids
        val file = MultipartBody.Part.createFormData(
            EXTRA_GARMENT_FIELD, extra.fileName, extra.bytes.toRequestBody(extra.mimeType.toMediaType())
        )
        return ids + file + MultipartBody.Part.createFormData(EXTRA_CATEGORY_FIELD, extra.category.name)
    }

    /** FR-37: fittings left this week; null when the server does not know. */
    suspend fun remainingThisWeek(): Result<Int?> = runCatching {
        vtonApi.quota().data?.remainingThisWeek
    }

    /** FR-47: own-photo and avatar fittings left this week (each null when unknown). */
    suspend fun quota(): Result<VtonQuota> = runCatching {
        vtonApi.quota().data ?: VtonQuota()
    }

    companion object {
        const val GARMENT_FIELD = "garmentImage"
        const val CLOTHES_IDS_FIELD = "clothesIds"
        const val EXTRA_GARMENT_FIELD = "extraGarment"
        const val EXTRA_CATEGORY_FIELD = "extraCategory"
        const val BOARD_FILE = "outfit_board.png"
        private val PNG = "image/png".toMediaType()
        private val TEXT = "text/plain".toMediaType()
    }
}

/** FR-49: the candidate piece's photo (cleaned PNG or JPEG) and its kind (OUTER, TOP, BOTTOM or SHOES). */
class ExtraGarment(val bytes: ByteArray, val mimeType: String, val category: ClothesCategory) {
    val fileName: String get() = if (mimeType == "image/png") "candidate.png" else "candidate.jpg"
}
