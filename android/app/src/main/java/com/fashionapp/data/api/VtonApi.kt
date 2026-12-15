package com.fashionapp.data.api

import com.fashionapp.data.model.ApiResponse
import com.fashionapp.data.model.StyleIntentRequest
import com.fashionapp.data.model.StyleIntentResult
import com.fashionapp.data.model.VtonQuota
import com.fashionapp.data.model.VtonResult
import okhttp3.MultipartBody
import okhttp3.RequestBody
import retrofit2.http.Body
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.POST
import retrofit2.http.Part

interface VtonApi {
    @Multipart
    @POST("vton")
    suspend fun tryOn(
        @Part personImage: MultipartBody.Part,
        @Part garmentImage: MultipartBody.Part,
        @Part("garmentDesc") garmentDesc: RequestBody
    ): ApiResponse<VtonResult>

    /**
     * FR-45: outfit fitting. [garmentImage] is the outfit board, [clothesIds] one "clothesIds" part per piece
     * (FR-49: followed by the candidate's "extraGarment" file and "extraCategory" parts, when there is one).
     */
    @Multipart
    @POST("vton")
    suspend fun tryOnOutfit(
        @Part personImage: MultipartBody.Part,
        @Part garmentImage: MultipartBody.Part,
        @Part clothesIds: List<MultipartBody.Part>
    ): ApiResponse<VtonResult>

    /** FR-47: outfit fitting on the user's avatar — no person photo, [useAvatar] is "true". FR-49: as above. */
    @Multipart
    @POST("vton")
    suspend fun tryOnAvatar(
        @Part garmentImage: MultipartBody.Part,
        @Part clothesIds: List<MultipartBody.Part>,
        @Part("useAvatar") useAvatar: RequestBody
    ): ApiResponse<VtonResult>

    // FR-37: '이번 주 남은 피팅 N회' (FR-47: and the avatar count)
    @GET("vton/quota")
    suspend fun quota(): ApiResponse<VtonQuota>

    // FR-51: '말로 정하기' sentence → FR-50 option names (does not use a fitting count)
    @POST("styles/intent")
    suspend fun styleIntent(@Body body: StyleIntentRequest): ApiResponse<StyleIntentResult>
}
