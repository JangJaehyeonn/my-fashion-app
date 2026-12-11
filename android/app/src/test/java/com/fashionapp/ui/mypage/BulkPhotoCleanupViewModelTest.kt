package com.fashionapp.ui.mypage

import com.fashionapp.data.repository.ClosetChanges
import com.fashionapp.data.repository.ClothesRepository
import com.fashionapp.ui.closet.CleaningCompressor
import com.fashionapp.ui.closet.FakeClothesPhotos
import com.fashionapp.ui.closet.ReviewFakeClothesApi
import com.fashionapp.ui.closet.reviewPiece
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** FR-44 "등록한 옷 사진 한 번에 다듬기" on the my tab. */
@OptIn(ExperimentalCoroutinesApi::class)
class BulkPhotoCleanupViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val clothesApi = ReviewFakeClothesApi()
    private val photos = FakeClothesPhotos()
    private val compressor = CleaningCompressor()
    private val closetChanges = ClosetChanges()

    private val knit = reviewPiece("knit")
    private val jeans = reviewPiece("jeans")
    private val boots = reviewPiece("boots")
    private val sampleTee = reviewPiece("sample-tee", sample = true)

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        clothesApi.clothes = listOf(knit, sampleTee, jeans, boots)
        listOf(knit, jeans, boots, sampleTee).forEach { photos.photos[it.imageUrl] = it.id.toByteArray() }
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = BulkPhotoCleanupViewModel(ClothesRepository(clothesApi), photos, compressor, closetChanges)

    @Test
    fun `the confirm dialog counts the pieces without the samples`() = runTest(dispatcher) {
        val vm = viewModel()

        vm.request()
        advanceUntilIdle()

        assertEquals(BulkCleanupState.Confirm(3), vm.state.value)
        assertEquals("옷 3벌의 사진을 다듬어요. 분류·착용 기록은 그대로예요", BulkPhotoCleanupViewModel.confirmText(3))
        assertTrue(photos.replaced.isEmpty())
    }

    @Test
    fun `cleaning skips samples, shows progress and ends with cleaned and kept counts`() = runTest(dispatcher) {
        compressor.notCleanable += "jeans"
        val vm = viewModel()
        vm.request()
        advanceUntilIdle()
        val version = closetChanges.version.value

        val gate = CompletableDeferred<Unit>()
        photos.gate = gate
        vm.start()
        runCurrent()
        val first = vm.state.value as BulkCleanupState.Running
        assertEquals(BulkCleanupState.Running(current = 1, total = 3), first)
        assertEquals("1 / 3벌 다듬는 중", first.text)
        gate.complete(Unit)
        advanceUntilIdle()

        assertEquals(listOf("knit", "boots"), photos.replaced.map { it.first })
        assertTrue(photos.replaced.none { it.first == sampleTee.id })
        assertEquals(BulkCleanupState.Idle, vm.state.value)
        assertEquals("2벌 다듬었어요 · 1벌은 원본 유지", vm.message.value)
        assertEquals(version + 1, closetChanges.version.value)
    }

    @Test
    fun `progress counts each piece as it is cleaned`() {
        assertEquals("1 / 3벌 다듬는 중", BulkPhotoCleanupViewModel.progressText(1, 3))
        assertEquals("0벌 다듬었어요 · 2벌은 원본 유지", BulkPhotoCleanupViewModel.resultMessage(0, 2))
    }

    @Test
    fun `a failed upload or a missing photo keeps the original`() = runTest(dispatcher) {
        photos.failReplace += "knit"
        photos.photos.remove(boots.imageUrl)
        val vm = viewModel()
        vm.request()
        advanceUntilIdle()

        vm.start()
        advanceUntilIdle()

        assertEquals(listOf("jeans"), photos.replaced.map { it.first })
        assertEquals("1벌 다듬었어요 · 2벌은 원본 유지", vm.message.value)
    }

    @Test
    fun `cancel sends nothing, and a closet with samples only says there is nothing to clean`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.request()
        advanceUntilIdle()
        vm.cancel()
        vm.start()
        advanceUntilIdle()
        assertEquals(BulkCleanupState.Idle, vm.state.value)
        assertTrue(photos.replaced.isEmpty())

        clothesApi.clothes = listOf(sampleTee)
        vm.request()
        advanceUntilIdle()
        assertEquals(BulkCleanupState.Idle, vm.state.value)
        assertEquals(BulkPhotoCleanupViewModel.MSG_NOTHING, vm.message.value)
    }
}
