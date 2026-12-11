package com.fashionapp.ui.closet

import com.fashionapp.data.api.ClothesApi
import com.fashionapp.data.image.PhotoChoices
import com.fashionapp.data.image.UploadImageCompressor
import com.fashionapp.data.image.UploadPhoto
import com.fashionapp.data.model.ApiResponse
import com.fashionapp.data.model.ClosetSummary
import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.data.model.ClothesStatusRequest
import com.fashionapp.data.model.ClothesStatusResult
import com.fashionapp.data.model.ClothesUpdateRequest
import com.fashionapp.data.model.NextBest
import com.fashionapp.data.repository.ClothesPhotos
import kotlinx.coroutines.CompletableDeferred
import okhttp3.MultipartBody
import okio.Buffer
import java.io.InputStream

/** FR-44 fakes: a compressor that "cleans" by tagging bytes, a photo store and a clothes API recording uploads. */
internal class CleaningCompressor : UploadImageCompressor {
    /** Photos (by their raw text) that cannot be cleaned. */
    val notCleanable = mutableSetOf<String>()
    /** Photos (by their raw text) whose background could not be removed (FR-39). */
    val backgroundFailures = mutableSetOf<String>()
    var prepareCalls = 0

    override suspend fun compress(open: () -> InputStream?): ByteArray =
        ORIGINAL + (open()?.use { it.readBytes() } ?: error("no stream"))

    override suspend fun prepareChoices(open: () -> InputStream?): PhotoChoices {
        prepareCalls++
        val raw = open()?.use { it.readBytes() } ?: error("no stream")
        val text = String(raw)
        val cleaned = if (text in notCleanable) null else UploadPhoto(CLEANED + raw, UploadPhoto.MIME_PNG)
        return PhotoChoices(ORIGINAL + raw, cleaned, backgroundFailed = text in backgroundFailures)
    }

    companion object {
        val ORIGINAL = "original:".toByteArray()
        val CLEANED = "cleaned:".toByteArray()
    }
}

internal class FakeClothesPhotos : ClothesPhotos {
    val photos = mutableMapOf<String, ByteArray>()
    val replaced = mutableListOf<Pair<String, UploadPhoto>>()
    val failReplace = mutableSetOf<String>()
    /** When set, downloads wait for it (to observe progress mid-way). */
    var gate: CompletableDeferred<Unit>? = null

    override suspend fun download(imageUrl: String): Result<ByteArray> {
        gate?.await()
        return runCatching { photos[imageUrl] ?: error("not found") }
    }

    override suspend fun replace(clothesId: String, photo: UploadPhoto): Result<Clothes> = runCatching {
        if (clothesId in failReplace) error("network")
        replaced += clothesId to photo
        reviewPiece(clothesId, imageUrl = "/api/images/$clothesId-new.png")
    }
}

/** Uploaded part: content type and body text. */
internal data class UploadedPart(val contentType: String, val fileName: String?, val body: String)

internal class ReviewFakeClothesApi : ClothesApi {
    var clothes: List<Clothes> = emptyList()
    var failList = false
    val uploads = mutableListOf<UploadedPart>()

    override suspend fun register(image: MultipartBody.Part): ApiResponse<Clothes> {
        val buffer = Buffer().also { image.body.writeTo(it) }
        val disposition = image.headers?.get("Content-Disposition").orEmpty()
        val fileName = Regex("filename=\"([^\"]+)\"").find(disposition)?.groupValues?.get(1)
        uploads += UploadedPart(image.body.contentType().toString(), fileName, buffer.readUtf8())
        val piece = reviewPiece("new${uploads.size}", comboBefore = 0, comboAfter = 0)
        clothes = listOf(piece) + clothes
        return ApiResponse(true, piece, null)
    }

    override suspend fun getMyClothes(): ApiResponse<List<Clothes>> {
        if (failList) throw RuntimeException("network")
        return ApiResponse(true, clothes, null)
    }

    override suspend fun getSummary(): ApiResponse<ClosetSummary> = ApiResponse(true, ClosetSummary(comboCount = 0), null)
    override suspend fun getNextBest(): ApiResponse<List<NextBest>> = ApiResponse(true, emptyList(), null)
    override suspend fun updateStatus(request: ClothesStatusRequest): ApiResponse<ClothesStatusResult> = error("unused")
    override suspend fun update(id: String, request: ClothesUpdateRequest): ApiResponse<Clothes> = error("unused")
    override suspend fun reclassify(id: String): ApiResponse<Clothes> = error("unused")
    override suspend fun delete(id: String): ApiResponse<Unit> = error("unused")
}

internal fun reviewPiece(
    id: String,
    imageUrl: String = "/api/images/$id.jpg",
    sample: Boolean = false,
    comboBefore: Int? = null,
    comboAfter: Int? = null
) = Clothes(
    id = id, imageUrl = imageUrl, category = ClothesCategory.TOP, color = "블랙", name = id, createdAt = null,
    isSample = sample, comboCountBefore = comboBefore, comboCountAfter = comboAfter
)
