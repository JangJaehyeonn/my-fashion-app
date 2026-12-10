package com.fashionapp.data.repository

import com.fashionapp.data.api.WearApi
import com.fashionapp.data.model.WearRecordRequest
import com.fashionapp.data.model.WearRecordResult
import com.fashionapp.data.model.WearSummary
import com.fashionapp.data.model.WearWeek
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class WearRepository @Inject constructor(
    private val wearApi: WearApi
) {
    suspend fun getSummary(): Result<WearSummary> = runCatching {
        wearApi.getSummary().data ?: error("착용 요약 조회 실패")
    }

    /** FR-43: worn pieces per day of the week holding [date] ("YYYY-MM-DD"). */
    suspend fun getWeek(date: String): Result<WearWeek> = runCatching {
        wearApi.getWeek(date).data ?: error("주간 착용 기록 조회 실패")
    }

    /** FR-20: records today's wear of [clothesIds] (the server decides "today"). */
    suspend fun recordToday(clothesIds: List<String>): Result<WearRecordResult> = runCatching {
        wearApi.record(WearRecordRequest(clothesIds)).data ?: error("착용 기록 실패")
    }
}
