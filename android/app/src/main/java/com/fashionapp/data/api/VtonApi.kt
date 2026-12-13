package com.fashionapp.data.api

import com.fashionapp.data.model.ApiResponse
import com.fashionapp.data.model.VtonQuota
import com.fashionapp.data.model.VtonResult
import okhttp3.MultipartBody
import okhttp3.RequestBody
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

    /** FR-45: outfit fitting. [garmentImage] is the outfit board, [clothesIds] one "clothesIds" part per piece. */
    @Multipart
    @POST("vton")
    suspend fun tryOnOutfit(
        @Part personImage: MultipartBody.Part,
        @Part garmentImage: MultipartBody.Part,
        @Part clothesIds: List<MultipartBody.Part>
    ): ApiResponse<VtonResult>

    // FR-37: '이번 주 남은 피팅 N회'
    @GET("vton/quota")
    suspend fun quota(): ApiResponse<VtonQuota>
}
