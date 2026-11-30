package com.fashionapp.data.repository

import com.fashionapp.data.api.SampleClosetApi
import com.fashionapp.data.model.SampleClosetResult
import javax.inject.Inject
import javax.inject.Singleton

/** FR-32: creates and removes the sample closet. */
@Singleton
class SampleClosetRepository @Inject constructor(
    private val api: SampleClosetApi
) {
    suspend fun create(): Result<SampleClosetResult> = runCatching {
        api.create().data ?: error("샘플 옷장 만들기 실패")
    }

    suspend fun delete(): Result<SampleClosetResult> = runCatching {
        api.delete().data ?: error("샘플 지우기 실패")
    }
}
