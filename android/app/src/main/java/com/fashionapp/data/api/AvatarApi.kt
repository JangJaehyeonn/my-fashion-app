package com.fashionapp.data.api

import com.fashionapp.data.model.ApiResponse
import com.fashionapp.data.model.AvatarCandidates
import com.fashionapp.data.model.AvatarCandidatesRequest
import com.fashionapp.data.model.AvatarSelectRequest
import com.fashionapp.data.model.MyAvatar
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.POST

/** FR-46 내 아바타. Candidates take 10~20s (LongRunningTimeoutInterceptor). */
interface AvatarApi {
    @POST("avatar/candidates")
    suspend fun createCandidates(@Body request: AvatarCandidatesRequest): ApiResponse<AvatarCandidates>

    @POST("avatar")
    suspend fun select(@Body request: AvatarSelectRequest): ApiResponse<MyAvatar>

    // 404 AVATAR_NOT_FOUND when there is none
    @GET("avatar")
    suspend fun get(): ApiResponse<MyAvatar>

    @DELETE("avatar")
    suspend fun delete(): ApiResponse<Unit>
}
