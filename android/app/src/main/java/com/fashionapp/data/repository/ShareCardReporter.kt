package com.fashionapp.data.repository

import com.fashionapp.data.api.EventApi
import com.fashionapp.data.model.ShareCardCreatedRequest
import javax.inject.Inject
import javax.inject.Singleton

/** FR-43: sends SHARE_CARD_CREATED (kind, ratio, recordedDays). Best-effort: a failed send never blocks sharing. */
@Singleton
class ShareCardReporter @Inject constructor(
    private val eventApi: EventApi
) {
    /** Returns true when the server accepted the event. */
    suspend fun report(request: ShareCardCreatedRequest): Boolean =
        runCatching { eventApi.shareCardCreated(request) }.isSuccess
}
