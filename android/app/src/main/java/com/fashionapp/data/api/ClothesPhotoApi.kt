package com.fashionapp.data.api

import com.fashionapp.data.model.ApiResponse
import com.fashionapp.data.model.Clothes
import okhttp3.MultipartBody
import retrofit2.http.Multipart
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path

/** FR-44: photo of an already registered piece. Separate from [ClothesApi] so its test fakes stay as they are. */
interface ClothesPhotoApi {
    // Swaps only the photo (cleaned-up PNG/JPEG); name, category, color and wear records stay, no reclassification
    @Multipart
    @PUT("clothes/{id}/image")
    suspend fun replaceImage(@Path("id") id: String, @Part image: MultipartBody.Part): ApiResponse<Clothes>
}
