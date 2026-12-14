package com.fashionapp.ui.avatar

import com.fashionapp.data.repository.AvatarRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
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

@OptIn(ExperimentalCoroutinesApi::class)
class MyAvatarViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val api = FakeAvatarApi()
    private val vm by lazy { MyAvatarViewModel(AvatarRepository(api)) }

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    @Test
    fun `without an avatar the my tab row says 만들기`() = runTest(dispatcher) {
        vm.load()
        advanceUntilIdle()

        assertEquals(MyAvatarState.None, vm.state.value)
        assertEquals("만들기", MyAvatarViewModel.menuValue(vm.state.value))
    }

    @Test
    fun `with an avatar the row shows its body sentence`() = runTest(dispatcher) {
        api.avatar = sampleAvatar
        vm.load()
        advanceUntilIdle()

        assertEquals(MyAvatarState.Ready(sampleAvatar), vm.state.value)
        assertEquals("어깨 좁은 배가 납작한 날씬한 보통 체형", MyAvatarViewModel.menuValue(vm.state.value))
    }

    @Test
    fun `while loading the row shows no value`() {
        assertNull(MyAvatarViewModel.menuValue(MyAvatarState.Loading))
        assertNull(MyAvatarViewModel.menuValue(MyAvatarState.Failed))
    }

    @Test
    fun `deleting removes the avatar and leaves the screen`() = runTest(dispatcher) {
        api.avatar = sampleAvatar
        vm.load()
        advanceUntilIdle()
        var left = false

        vm.delete { left = true }
        advanceUntilIdle()

        assertEquals(1, api.deletes)
        assertTrue(left)
        assertEquals(MyAvatarState.Deleted, vm.state.value)
    }

    @Test
    fun `a failed delete keeps the avatar and shows a message`() = runTest(dispatcher) {
        api.avatar = sampleAvatar
        api.deleteError = RuntimeException("network")
        vm.load()
        advanceUntilIdle()
        var left = false

        vm.delete { left = true }
        advanceUntilIdle()

        assertFalse(left)
        assertEquals(MyAvatarState.Ready(sampleAvatar), vm.state.value)
        assertEquals(MyAvatarViewModel.MSG_DELETE_FAILED, vm.message.value)
    }

    @Test
    fun `a network failure on load is not mistaken for no avatar`() = runTest(dispatcher) {
        val failing = object : com.fashionapp.data.api.AvatarApi by api {
            override suspend fun get() = throw avatarHttpError(500, "X", "x")
        }
        val failingVm = MyAvatarViewModel(AvatarRepository(failing))
        failingVm.load()
        advanceUntilIdle()

        assertEquals(MyAvatarState.Failed, failingVm.state.value)
    }
}
