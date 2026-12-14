package com.fashionapp.data.repository

import com.fashionapp.data.api.AvatarApi
import com.fashionapp.data.api.httpStatus
import com.fashionapp.data.model.AvatarCandidates
import com.fashionapp.data.model.AvatarCandidatesRequest
import com.fashionapp.data.model.AvatarSelectRequest
import com.fashionapp.data.model.MyAvatar
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AvatarRepository @Inject constructor(
    private val avatarApi: AvatarApi
) {
    suspend fun createCandidates(request: AvatarCandidatesRequest): Result<AvatarCandidates> = runCatching {
        avatarApi.createCandidates(request).data ?: error("아바타 후보 없음")
    }

    suspend fun select(candidateId: String): Result<MyAvatar> = runCatching {
        avatarApi.select(AvatarSelectRequest(candidateId)).data ?: error("아바타 선택 실패")
    }

    /** The user's avatar, or null when there is none (404). Other failures stay failures. */
    suspend fun get(): Result<MyAvatar?> = runCatching {
        try {
            avatarApi.get().data
        } catch (e: Exception) {
            if (e.httpStatus == 404) null else throw e
        }
    }

    suspend fun delete(): Result<Unit> = runCatching {
        avatarApi.delete()
        Unit
    }
}
