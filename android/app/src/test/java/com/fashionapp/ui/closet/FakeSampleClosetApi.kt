package com.fashionapp.ui.closet

import com.fashionapp.data.api.SampleClosetApi
import com.fashionapp.data.model.ApiResponse
import com.fashionapp.data.model.SampleClosetResult
import kotlinx.coroutines.channels.Channel

/** FR-32 fake: like the server, creates 8 pieces only once and removes them all. */
internal class FakeSampleClosetApi : SampleClosetApi {
    var fail = false
    var hold = false
    val release = Channel<Unit>(Channel.UNLIMITED)
    var createCalls = 0
    var deleteCalls = 0
    var samples = 0

    /** Called when the server creates the samples (lets the closet fake add the pieces). */
    var onCreated: () -> Unit = {}

    override suspend fun create(): ApiResponse<SampleClosetResult> {
        createCalls++
        if (hold) release.receive()
        if (fail) throw RuntimeException("network")
        val created = samples == 0
        if (created) {
            samples = 8
            onCreated()
        }
        return ApiResponse(true, SampleClosetResult(created = created, sampleCount = samples), null)
    }

    override suspend fun delete(): ApiResponse<SampleClosetResult> {
        deleteCalls++
        if (hold) release.receive()
        if (fail) throw RuntimeException("network")
        val removed = samples
        samples = 0
        return ApiResponse(true, SampleClosetResult(removed = removed), null)
    }
}
