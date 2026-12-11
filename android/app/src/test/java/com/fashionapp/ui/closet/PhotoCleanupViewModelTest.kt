package com.fashionapp.ui.closet

import com.fashionapp.data.image.UploadPhoto
import com.fashionapp.data.repository.ClosetChanges
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

/** FR-44 "사진 다듬기" on the clothes detail: before/after, then only the photo is replaced. */
@OptIn(ExperimentalCoroutinesApi::class)
class PhotoCleanupViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val photos = FakeClothesPhotos()
    private val compressor = CleaningCompressor()
    private val closetChanges = ClosetChanges()
    private val shirt = reviewPiece("shirt")

    @Before
    fun setUp() {
        Dispatchers.setMain(dispatcher)
        photos.photos[shirt.imageUrl] = "shirt".toByteArray()
    }

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun viewModel() = PhotoCleanupViewModel(photos, compressor, closetChanges)

    @Test
    fun `opening shows the current photo and the cleaned one side by side`() = runTest(dispatcher) {
        val vm = viewModel()

        vm.open(shirt)
        assertEquals(PhotoCleanupState.Preparing, vm.state.value)
        advanceUntilIdle()

        val ready = vm.state.value as PhotoCleanupState.Ready
        assertEquals("shirt", String(ready.before))
        assertEquals("cleaned:shirt", String(ready.after.bytes))
        assertEquals(UploadPhoto.MIME_PNG, ready.after.mimeType)
        assertTrue(photos.replaced.isEmpty())
    }

    @Test
    fun `이 사진으로 바꾸기 replaces only the photo and reloads the closet`() = runTest(dispatcher) {
        val vm = viewModel()
        vm.open(shirt)
        advanceUntilIdle()
        val version = closetChanges.version.value

        vm.replace()
        advanceUntilIdle()

        assertEquals(listOf("shirt"), photos.replaced.map { it.first })
        assertEquals("cleaned:shirt", String(photos.replaced.single().second.bytes))
        assertNull(vm.state.value)
        assertEquals("/api/images/shirt-new.png", vm.replaced.value!!.imageUrl)
        assertEquals("사진을 바꿨어요", vm.message.value)
        assertEquals(version + 1, closetChanges.version.value)
    }

    @Test
    fun `a failed replacement keeps the sheet open and says so`() = runTest(dispatcher) {
        photos.failReplace += "shirt"
        val vm = viewModel()
        vm.open(shirt)
        advanceUntilIdle()

        vm.replace()
        advanceUntilIdle()

        val ready = vm.state.value as PhotoCleanupState.Ready
        assertEquals(false, ready.saving)
        assertEquals("사진을 바꾸지 못했어요. 다시 시도해 주세요.", vm.message.value)
    }

    @Test
    fun `a photo that cannot be cleaned or loaded is explained and nothing is sent`() = runTest(dispatcher) {
        compressor.notCleanable += "shirt"
        val vm = viewModel()
        vm.open(shirt)
        advanceUntilIdle()
        assertEquals(PhotoCleanupState.Failed(PhotoCleanupTexts.CLEAN_FAILED), vm.state.value)
        vm.replace()
        vm.dismiss()

        val missing = reviewPiece("gone")
        vm.open(missing)
        advanceUntilIdle()
        assertEquals(PhotoCleanupState.Failed(PhotoCleanupTexts.LOAD_FAILED), vm.state.value)
        assertTrue(photos.replaced.isEmpty())
    }
}
