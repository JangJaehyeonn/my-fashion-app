package com.fashionapp.data.api

import com.fashionapp.data.model.ApiResponse
import com.fashionapp.data.model.ResultSharedRequest
import com.fashionapp.data.model.ShareCardCreatedRequest
import retrofit2.http.Body
import retrofit2.http.POST

interface EventApi {
    // FR-14 APP_OPENED: no body, the app sends it once a day
    @POST("events/app-open")
    suspend fun appOpened(): ApiResponse<Unit>

    // FR-33 RESULT_SHARED: sent when the share sheet for a result card opens
    @POST("events/result-shared")
    suspend fun resultShared(@Body body: ResultSharedRequest): ApiResponse<Unit>

    // FR-43 SHARE_CARD_CREATED: sent when the share sheet for an outfit share card opens
    @POST("events/share-card")
    suspend fun shareCardCreated(@Body body: ShareCardCreatedRequest): ApiResponse<Unit>
}
