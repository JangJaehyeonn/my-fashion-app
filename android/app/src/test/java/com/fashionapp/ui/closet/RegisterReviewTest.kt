package com.fashionapp.ui.closet

import com.fashionapp.data.api.WearApi
import com.fashionapp.data.model.ApiResponse
import com.fashionapp.data.model.WearRecordRequest
import com.fashionapp.data.model.WearRecordResult
import com.fashionapp.data.model.WearSummary
import com.fashionapp.data.model.WearWeek
import com.fashionapp.data.repository.ClosetChanges
import com.fashionapp.data.repository.ClothesRepository
import com.fashionapp.data.repository.ProductPageRepository
import com.fashionapp.data.repository.SampleClosetRepository
import com.fashionapp.data.repository.WearRepository
import com.fashionapp.ui.navigation.MutableClock
import com.fashionapp.ui.onboarding.PickedPhoto
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.time.Instant

/** FR-44: the register review step ("다듬은 사진 / 원본") in the closet tab. */
@OptIn(ExperimentalCoroutinesApi::class)
class RegisterReviewTest {

    private val dispatcher = StandardTestDispatcher()
    private val clothesApi = ReviewFakeClothesApi()
    private val compressor = CleaningCompressor()

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun TestScope.viewModel(): ClosetViewModel {
        val vm = ClosetViewModel(
            ClothesRepository(clothesApi), ProductPageRepository(), ClosetChanges(), WearRepository(NoWearApi()),
            compressor, SampleClosetRepository(FakeSampleClosetApi()), MutableClock(Instant.parse("2026-12-11T03:00:00Z"))
        )
        advanceUntilIdle()
        return vm
    }

    private fun photo(text: String) = PickedPhoto(open = { text.byteInputStream() }, mimeType = "image/jpeg")

    @Test
    fun `photos are cleaned first and shown for review with the cleaned photo chosen, nothing uploaded yet`() = runTest(dispatcher) {
        val vm = viewModel()

        vm.reviewPhotos(listOf(photo("a"), photo("b")))
        assertTrue(vm.review.value!!.preparing)
        advanceUntilIdle()

        val review = vm.review.value!!
        assertFalse(review.preparing)
        assertEquals(2, review.items.size)
        assertTrue(review.items.all { it.useCleaned && it.canClean && it.notice == null })
        assertTrue(clothesApi.uploads.isEmpty())
    }

    @Test
    fun `default upload is the cleaned transparent PNG`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.reviewPhotos(listOf(photo("a")))
        advanceUntilIdle()

        vm.confirmReview()
        advanceUntilIdle()

        assertNull(vm.review.value)
        assertEquals(listOf(UploadedPart("image/png", "clothes.png", "cleaned:a")), clothesApi.uploads)
    }

    @Test
    fun `choosing the original uploads the original JPEG for that photo only`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.reviewPhotos(listOf(photo("a"), photo("b")))
        advanceUntilIdle()

        vm.chooseCleaned(index = 1, useCleaned = false)
        assertFalse(vm.review.value!!.items[1].useCleaned)
        vm.confirmReview()
        advanceUntilIdle()

        assertEquals(
            listOf(
                UploadedPart("image/png", "clothes.png", "cleaned:a"),
                UploadedPart("image/jpeg", "clothes.jpg", "original:b")
            ),
            clothesApi.uploads
        )
    }

    @Test
    fun `switching back to the cleaned photo uploads the cleaned one again`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.reviewPhotos(listOf(photo("a")))
        advanceUntilIdle()

        vm.chooseCleaned(0, false)
        vm.chooseCleaned(0, true)
        vm.confirmReview()
        advanceUntilIdle()

        assertEquals("cleaned:a", clothesApi.uploads.single().body)
    }

    @Test
    fun `a photo that could not be cleaned shows the notice instead of the toggle and goes up as the original`() = runTest(dispatcher) {
        compressor.notCleanable += "b"
        val vm = viewModel()
        vm.reviewPhotos(listOf(photo("b")))
        advanceUntilIdle()

        val item = vm.review.value!!.items.single()
        assertFalse(item.canClean)
        assertEquals("이 사진은 다듬지 못해 원본으로 올려요", item.notice)

        vm.confirmReview()
        advanceUntilIdle()
        assertEquals(UploadedPart("image/jpeg", "clothes.jpg", "original:b"), clothesApi.uploads.single())
    }

    @Test
    fun `cancelling the review uploads nothing`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.reviewPhotos(listOf(photo("a")))
        advanceUntilIdle()

        vm.cancelReview()
        vm.confirmReview()
        advanceUntilIdle()

        assertNull(vm.review.value)
        assertTrue(clothesApi.uploads.isEmpty())
    }

    @Test
    fun `FR-39 notice counts a cleaned photo whose background stayed, not a chosen original`() = runTest(dispatcher) {
        compressor.backgroundFailures += setOf("a", "b")
        val vm = viewModel()
        vm.reviewPhotos(listOf(photo("a"), photo("b"), photo("c")))
        advanceUntilIdle()

        vm.chooseCleaned(1, false)
        vm.confirmReview()
        advanceUntilIdle()

        assertEquals(3, clothesApi.uploads.size)
        assertTrue(vm.message.value.orEmpty().contains("1벌은 원본 사진으로 등록했어요"))
    }

    @Test
    fun `review texts`() {
        assertEquals("사진 다듬는 중 2 / 3", PhotoCleanupTexts.preparing(2, 3))
        assertEquals("사진 다듬는 중…", PhotoCleanupTexts.preparing(1, 1))
        assertEquals("3벌 등록하기", PhotoCleanupTexts.register(3))
        assertEquals("등록하기", PhotoCleanupTexts.register(1))
    }
}

private class NoWearApi : WearApi {
    override suspend fun getSummary(): ApiResponse<WearSummary> = ApiResponse(true, WearSummary(weekCount = 0, monthCount = 0), null)
    override suspend fun record(request: WearRecordRequest): ApiResponse<WearRecordResult> = error("unused")
    override suspend fun getWeek(date: String): ApiResponse<WearWeek> = error("unused")
}
