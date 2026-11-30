package com.fashionapp.data.repository

import com.fashionapp.data.api.EventApi
import com.fashionapp.data.model.ResultSharedRequest
import javax.inject.Inject
import javax.inject.Singleton

/** FR-33: sends RESULT_SHARED (verdict, plus). Best-effort: a failed send never blocks sharing. */
@Singleton
class ResultShareReporter @Inject constructor(
    private val eventApi: EventApi
) {
    /** Returns true when the server accepted the event. */
    suspend fun report(request: ResultSharedRequest): Boolean =
        runCatching { eventApi.resultShared(request) }.isSuccess
}
