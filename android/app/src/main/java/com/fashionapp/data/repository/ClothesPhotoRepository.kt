package com.fashionapp.data.repository

import com.fashionapp.data.api.AuthInterceptor
import com.fashionapp.data.api.ClothesPhotoApi
import com.fashionapp.data.api.TokenAuthenticator
import com.fashionapp.data.api.imageOkHttpClient
import com.fashionapp.data.image.UploadPhoto
import com.fashionapp.data.model.Clothes
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import javax.inject.Inject
import javax.inject.Singleton

/** FR-44: reads the photo of a registered piece and replaces it with a cleaned-up one. */
interface ClothesPhotos {
    suspend fun download(imageUrl: String): Result<ByteArray>
    suspend fun replace(clothesId: String, photo: UploadPhoto): Result<Clothes>
}

@Singleton
class ClothesPhotoRepository @Inject constructor(
    private val api: ClothesPhotoApi,
    authInterceptor: AuthInterceptor,
    tokenAuthenticator: TokenAuthenticator
) : ClothesPhotos {

    // Same client as the app image loader: the token goes to the backend's /api/images only, not to S3
    private val client = imageOkHttpClient(authInterceptor, tokenAuthenticator)

    override suspend fun download(imageUrl: String): Result<ByteArray> = withContext(Dispatchers.IO) {
        runCatching {
            client.newCall(Request.Builder().url(imageUrl).build()).execute().use { response ->
                if (!response.isSuccessful) error("옷 사진을 불러오지 못했어요.")
                val body = response.body ?: error("옷 사진을 불러오지 못했어요.")
                if (body.contentLength() > MAX_BYTES) error("옷 사진이 너무 커요.")
                body.bytes().also { if (it.size > MAX_BYTES) error("옷 사진이 너무 커요.") }
            }
        }
    }

    override suspend fun replace(clothesId: String, photo: UploadPhoto): Result<Clothes> = runCatching {
        val part = MultipartBody.Part.createFormData(
            "image", photo.fileName, photo.bytes.toRequestBody(photo.mimeType.toMediaType())
        )
        api.replaceImage(clothesId, part).data ?: error("사진을 바꾸지 못했어요.")
    }

    private companion object {
        const val MAX_BYTES = 10L * 1024 * 1024
    }
}
