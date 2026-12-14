package com.fashionapp.ui.avatar

import com.fashionapp.data.api.AvatarApi
import com.fashionapp.data.model.ApiResponse
import com.fashionapp.data.model.AvatarAgeGroup
import com.fashionapp.data.model.AvatarBelly
import com.fashionapp.data.model.AvatarBodyRules
import com.fashionapp.data.model.AvatarBuild
import com.fashionapp.data.model.AvatarCandidate
import com.fashionapp.data.model.AvatarCandidates
import com.fashionapp.data.model.AvatarCandidatesRequest
import com.fashionapp.data.model.AvatarGender
import com.fashionapp.data.model.AvatarHair
import com.fashionapp.data.model.AvatarSelectRequest
import com.fashionapp.data.model.AvatarShoulder
import com.fashionapp.data.model.MyAvatar
import com.fashionapp.data.repository.AuthRepository
import com.fashionapp.data.repository.AvatarRepository
import com.fashionapp.ui.signup.FakeAuthApi
import com.fashionapp.ui.signup.FakeTokenStore
import com.fashionapp.ui.signup.testProfile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response

internal fun avatarHttpError(status: Int, code: String, message: String): HttpException {
    val body = """{"success":false,"data":null,"message":"$message","code":"$code"}"""
        .toResponseBody("application/json".toMediaType())
    return HttpException(Response.error<Any>(status, body))
}

internal val sampleAvatar = MyAvatar(
    id = "a1", imageUrl = "https://img/a1.png", gender = "FEMALE", ageGroup = "30S", heightCm = 165, weightKg = 55,
    shoulder = "NARROW", belly = "FLAT", hair = "LONG", faceMood = "CHIC", skinTone = "LIGHT", build = "LEAN",
    bodyDescription = "어깨 좁은 배가 납작한 날씬한 보통 체형"
)

internal class FakeAvatarApi : AvatarApi {
    var avatar: MyAvatar? = null
    var remaining: Int? = 2
    var createError: Throwable? = null
    var selectError: Throwable? = null
    var deleteError: Throwable? = null
    val requests = mutableListOf<AvatarCandidatesRequest>()
    val selected = mutableListOf<String>()
    var deletes = 0

    override suspend fun createCandidates(request: AvatarCandidatesRequest): ApiResponse<AvatarCandidates> {
        requests += request
        createError?.let { throw it }
        val made = (1..3).map { AvatarCandidate("c$it", "https://img/c$it.png") }
        return ApiResponse(true, AvatarCandidates(made, "AVERAGE", "어깨 넓은 탄탄한 보통 체형", remaining), null)
    }

    override suspend fun select(request: AvatarSelectRequest): ApiResponse<MyAvatar> {
        selected += request.candidateId
        selectError?.let { throw it }
        return ApiResponse(true, sampleAvatar.copy(id = request.candidateId), null)
    }

    override suspend fun get(): ApiResponse<MyAvatar> {
        val current = avatar ?: throw avatarHttpError(404, "AVATAR_NOT_FOUND", "아직 내 아바타가 없어요.")
        return ApiResponse(true, current, null)
    }

    override suspend fun delete(): ApiResponse<Unit> {
        deletes++
        deleteError?.let { throw it }
        avatar = null
        return ApiResponse(true, Unit, null)
    }
}

@OptIn(ExperimentalCoroutinesApi::class)
class AvatarBuilderViewModelTest {

    private val dispatcher = StandardTestDispatcher()
    private val avatarApi = FakeAvatarApi()
    private val authApi = FakeAuthApi()
    private val vm by lazy {
        AvatarBuilderViewModel(AvatarRepository(avatarApi), AuthRepository(authApi, FakeTokenStore()))
    }

    @Before
    fun setUp() = Dispatchers.setMain(dispatcher)

    @After
    fun tearDown() = Dispatchers.resetMain()

    private fun fillBody() {
        vm.setGender(AvatarGender.MALE)
        vm.setAgeGroup(AvatarAgeGroup.AGE_20S)
        vm.setHeight(183)
        vm.setWeight(80)
        vm.setShoulder(AvatarShoulder.BROAD)
    }

    @Test
    fun `body defaults come from the profile height and weight`() = runTest(dispatcher) {
        authApi.profile = testProfile.copy(height = 168, weight = 58)
        vm.state
        advanceUntilIdle()

        val form = vm.state.value.form
        assertEquals(168, form.heightCm)
        assertEquals(58, form.weightKg)
        assertFalse(vm.state.value.isLoading)
    }

    @Test
    fun `without profile values the body starts at 175cm and 70kg`() = runTest(dispatcher) {
        authApi.profile = testProfile
        vm.state
        advanceUntilIdle()

        assertEquals(175, vm.state.value.form.heightCm)
        assertEquals(70, vm.state.value.form.weightKg)
        assertEquals(AvatarStep.BODY, vm.state.value.step)
        assertEquals("1 / 3", AvatarBuilderViewModel.progressLabel(vm.state.value.step))
    }

    @Test
    fun `changing the avatar starts with its values filled in`() = runTest(dispatcher) {
        authApi.profile = testProfile.copy(height = 180, weight = 75)
        avatarApi.avatar = sampleAvatar
        vm.state
        advanceUntilIdle()

        val form = vm.state.value.form
        assertEquals(AvatarGender.FEMALE, form.gender)
        assertEquals(AvatarAgeGroup.AGE_30S, form.ageGroup)
        assertEquals(165, form.heightCm)
        assertEquals(AvatarHair.LONG, form.hair)
        assertEquals("어깨 좁은 배가 납작한 날씬한 보통 체형", form.bodyDescription)
    }

    @Test
    fun `the body sentence follows the sliders with the backend rule`() = runTest(dispatcher) {
        vm.state
        advanceUntilIdle()
        fillBody()

        assertEquals("어깨 넓은 탄탄한 보통 체형", vm.state.value.form.bodyDescription)
        vm.setHeight(170)
        vm.setWeight(60)
        vm.setShoulder(AvatarShoulder.NORMAL)
        assertEquals("날씬한 보통 체형", vm.state.value.form.bodyDescription)
        vm.setBelly(AvatarBelly.ROUND)
        assertEquals("배가 조금 나온 날씬한 보통 체형", vm.state.value.form.bodyDescription)
    }

    @Test
    fun `sliders stay inside the allowed ranges`() = runTest(dispatcher) {
        vm.state
        advanceUntilIdle()
        vm.setHeight(250)
        vm.setWeight(10)

        assertEquals(210, vm.state.value.form.heightCm)
        assertEquals(35, vm.state.value.form.weightKg)
    }

    @Test
    fun `next needs gender and age group, then back returns to the body step`() = runTest(dispatcher) {
        vm.state
        advanceUntilIdle()

        vm.next()
        assertEquals(AvatarStep.BODY, vm.state.value.step)
        assertFalse(vm.back())

        fillBody()
        vm.next()
        assertEquals(AvatarStep.STYLE, vm.state.value.step)
        assertEquals("2 / 3", AvatarBuilderViewModel.progressLabel(vm.state.value.step))
        assertTrue(vm.back())
        assertEquals(AvatarStep.BODY, vm.state.value.step)
    }

    @Test
    fun `creating sends only codes and moves to picking with the remaining count`() = runTest(dispatcher) {
        vm.state
        advanceUntilIdle()
        fillBody()
        vm.next()
        vm.setHair(AvatarHair.PERM)
        assertEquals("아바타 만들기", AvatarBuilderViewModel.createLabel(vm.state.value.remainingThisWeek))

        vm.create()
        advanceUntilIdle()

        val sent = avatarApi.requests.single()
        assertEquals(AvatarCandidatesRequest("MALE", "20S", 183, 80, "BROAD", "NORMAL", "PERM", "SOFT", "MEDIUM"), sent)
        val s = vm.state.value
        assertEquals(AvatarStep.PICK, s.step)
        assertEquals("3 / 3", AvatarBuilderViewModel.progressLabel(s.step))
        assertEquals(3, s.candidates.size)
        assertEquals("c1", s.chosen?.id)
        assertEquals("어깨 넓은 탄탄한 보통 체형", s.serverBodyDescription)
        assertEquals(2, s.remainingThisWeek)
        assertEquals("다시 그리기 (2회)", AvatarBuilderViewModel.redrawLabel(s.remainingThisWeek))
        assertEquals("아바타 만들기 · 이번 주 2회", AvatarBuilderViewModel.createLabel(s.remainingThisWeek))
        assertFalse(s.isGenerating)
    }

    @Test
    fun `tapping a small candidate swaps it into the big slot`() = runTest(dispatcher) {
        vm.state
        advanceUntilIdle()
        fillBody()
        vm.next()
        vm.create()
        advanceUntilIdle()

        vm.choose(2)
        assertEquals("c3", vm.state.value.chosen?.id)
        vm.choose(7)
        assertEquals("c3", vm.state.value.chosen?.id)
    }

    @Test
    fun `confirming selects the chosen candidate and leaves`() = runTest(dispatcher) {
        vm.state
        advanceUntilIdle()
        fillBody()
        vm.next()
        vm.create()
        advanceUntilIdle()
        vm.choose(1)
        var done = false

        vm.confirm { done = true }
        advanceUntilIdle()

        assertEquals(listOf("c2"), avatarApi.selected)
        assertTrue(done)
    }

    @Test
    fun `a failed selection shows a message and stays`() = runTest(dispatcher) {
        avatarApi.selectError = avatarHttpError(404, "AVATAR_CANDIDATE_NOT_FOUND", "x")
        vm.state
        advanceUntilIdle()
        fillBody()
        vm.next()
        vm.create()
        advanceUntilIdle()
        var done = false

        vm.confirm { done = true }
        advanceUntilIdle()

        assertFalse(done)
        assertEquals(AvatarBuilderViewModel.MSG_SELECT_FAILED, vm.message.value)
    }

    @Test
    fun `502 shows the draw failure message and keeps the style step`() = runTest(dispatcher) {
        avatarApi.createError = avatarHttpError(502, "AVATAR_GENERATION_FAILED", "서버 문구")
        vm.state
        advanceUntilIdle()
        fillBody()
        vm.next()

        vm.create()
        advanceUntilIdle()

        assertEquals(AvatarStep.STYLE, vm.state.value.step)
        assertEquals("아바타를 못 그렸어요. 잠시 뒤 다시 해 주세요.", vm.message.value)
        assertNull(vm.state.value.remainingThisWeek)
        vm.clearMessage()
        assertNull(vm.message.value)
    }

    @Test
    fun `429 shows the weekly limit and disables creating`() = runTest(dispatcher) {
        avatarApi.createError = avatarHttpError(
            429, "AVATAR_WEEKLY_LIMIT", "이번 주 아바타 만들기를 다 썼어요. 다음 주 월요일에 다시 만들 수 있어요."
        )
        vm.state
        advanceUntilIdle()
        fillBody()
        vm.next()

        vm.create()
        advanceUntilIdle()

        val s = vm.state.value
        assertEquals(0, s.remainingThisWeek)
        assertFalse(s.canCreate)
        assertEquals("아바타 만들기 · 이번 주 0회", AvatarBuilderViewModel.createLabel(s.remainingThisWeek))
        assertEquals(AvatarBuilderViewModel.MSG_LIMIT, vm.message.value)

        vm.create()
        advanceUntilIdle()
        assertEquals(1, avatarApi.requests.size)
    }

    @Test
    fun `using the last one this week disables redrawing`() = runTest(dispatcher) {
        avatarApi.remaining = 0
        vm.state
        advanceUntilIdle()
        fillBody()
        vm.next()
        vm.create()
        advanceUntilIdle()

        assertEquals(AvatarStep.PICK, vm.state.value.step)
        assertFalse(vm.state.value.canCreate)
        assertEquals("다시 그리기 (0회)", AvatarBuilderViewModel.redrawLabel(vm.state.value.remainingThisWeek))
    }

    @Test
    fun `app body rule matches the backend boundaries`() {
        assertEquals(AvatarBuild.SLIM, AvatarBodyRules.build(200, 73))
        assertEquals(AvatarBuild.LEAN, AvatarBodyRules.build(200, 74))
        assertEquals(AvatarBuild.AVERAGE, AvatarBodyRules.build(200, 92))
        assertEquals(AvatarBuild.STOCKY, AvatarBodyRules.build(200, 100))
        assertEquals(AvatarBuild.HEAVY, AvatarBodyRules.build(200, 120))
        assertEquals(AvatarBuild.AVERAGE, AvatarBodyRules.build(183, 80))
        assertEquals(AvatarBuild.LEAN, AvatarBodyRules.build(170, 60))
    }
}
