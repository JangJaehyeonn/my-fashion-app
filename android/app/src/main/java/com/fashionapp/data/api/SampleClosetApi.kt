package com.fashionapp.data.api

import com.fashionapp.data.model.ApiResponse
import com.fashionapp.data.model.SampleClosetResult
import retrofit2.http.DELETE
import retrofit2.http.POST

/** FR-32 sample closet. Kept apart from ClothesApi so the existing ClothesApi fakes stay as they are. */
interface SampleClosetApi {
    // Creates the 8 sample pieces once; when they already exist nothing changes (created = false)
    @POST("clothes/sample")
    suspend fun create(): ApiResponse<SampleClosetResult>

    // "샘플 지우기": removes the sample pieces and their wear records only
    @DELETE("clothes/sample")
    suspend fun delete(): ApiResponse<SampleClosetResult>
}
