package com.fashionapp.ui.home

import android.Manifest
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.animation.animateContentSize
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Icon
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AcUnit
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Checkroom
import androidx.compose.material.icons.filled.Cloud
import androidx.compose.material.icons.filled.Dehaze
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Thunderstorm
import androidx.compose.material3.IconButton
import androidx.compose.material.icons.filled.Umbrella
import androidx.compose.material.icons.filled.WbCloudy
import androidx.compose.material.icons.filled.WbSunny
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import coil.compose.AsyncImage
import androidx.hilt.navigation.compose.hiltViewModel
import com.fashionapp.data.model.Situation
import com.fashionapp.data.model.Weather
import com.fashionapp.ui.common.ComboHint
import com.fashionapp.ui.common.GradientButton
import com.fashionapp.ui.common.LoadFailedNotice
import com.fashionapp.ui.common.OutfitCollage
import com.fashionapp.ui.common.OutfitNameChips
import com.fashionapp.ui.common.SampleClosetButton
import com.fashionapp.ui.outfittryon.OutfitTryOnCopy
import com.fashionapp.ui.outfittryon.OutfitTryOnEntryViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import com.fashionapp.ui.theme.WearonColors
import com.fashionapp.ui.theme.WearonShapes

// 홈 칩 노출 순서 — 가장 자주 쓰는 상황을 앞에 둔다
private val HOME_SITUATIONS = listOf(
    Situation.DAILY, Situation.WORK, Situation.DATE,
    Situation.EXERCISE, Situation.TRAVEL, Situation.INTERVIEW
)

@Composable
fun HomeScreen(
    viewModel: HomeViewModel = hiltViewModel(),
    wearViewModel: HomeWearViewModel = hiltViewModel(),
    shareViewModel: OutfitShareViewModel = hiltViewModel(),
    tryOnViewModel: OutfitTryOnEntryViewModel = hiltViewModel(),
    onGoToCloset: () -> Unit = {},
    onTryOnLook: () -> Unit = {}
) {
    val shareState by shareViewModel.state.collectAsState()
    val tryOnLine by tryOnViewModel.weeklyLineText.collectAsState()
    val weekCard by wearViewModel.weekCard.collectAsState()
    val weekFailed by wearViewModel.weekFailed.collectAsState()
    val wearMessage by wearViewModel.message.collectAsState()
    val timeline by viewModel.timeline.collectAsState()
    val ruleNotes by viewModel.ruleNotes.collectAsState()
    val weather by viewModel.weather.collectAsState()
    val isWeatherLoading by viewModel.isWeatherLoading.collectAsState()
    val closet by viewModel.closet.collectAsState()
    val isCreatingSample by viewModel.isCreatingSample.collectAsState()
    val errorMessage by viewModel.errorMessage.collectAsState()
    val locationLabel by viewModel.locationLabel.collectAsState()
    val needsLocationPrompt by viewModel.needsLocationPrompt.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    // FR-39 "옷 등록하기": the closet tab opens its register menu
    val onRegister = {
        viewModel.requestRegister()
        onGoToCloset()
    }

    // FR-39: back to the app on the home tab -> reload what failed
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) {
        viewModel.onResume()
        wearViewModel.onResume()
        // FR-45: a fitting made on the try-on screen changes this week's count
        tryOnViewModel.refresh()
    }

    // 허용·거부 어느 쪽이든 결과를 받으면 날씨를 불러옴 (거부 시 서울로 대체)
    val locationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { viewModel.onLocationPermissionResult() }

    if (needsLocationPrompt) {
        // 시스템 권한 창 전에 사용 목적을 먼저 설명 — 시스템 창 문구는 앱이 바꿀 수 없음
        AlertDialog(
            onDismissRequest = {},
            title = { Text("현재 위치의 날씨로 코디를 추천할게요") },
            text = {
                Text(
                    "대략적인 위치(약 1km 범위)를 날씨 조회에만 사용해요. " +
                        "날씨 제공을 위해 OpenWeatherMap에 전달되며, 계정과 연결해 저장하지 않아요.\n" +
                        "허용하지 않으면 서울 날씨로 추천해드려요.",
                    fontSize = 14.sp,
                    color = WearonColors.Ink
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    locationPermissionLauncher.launch(Manifest.permission.ACCESS_COARSE_LOCATION)
                }) { Text("위치 사용", color = WearonColors.Ink, fontWeight = FontWeight.SemiBold) }
            },
            dismissButton = {
                TextButton(onClick = viewModel::onLocationPermissionResult) {
                    Text("서울 날씨로 볼게요", color = WearonColors.SubText)
                }
            },
            containerColor = WearonColors.White
        )
    }

    // FR-20: this week's wear card follows the server every time the home tab shows
    LaunchedEffect(Unit) {
        wearViewModel.loadSummary()
        // FR-30: commute times saved on the my tab change the timeline moments
        viewModel.refreshTimeline()
    }

    LaunchedEffect(wearMessage) {
        wearMessage?.let {
            snackbarHostState.showSnackbar(it)
            wearViewModel.clearMessage()
        }
    }

    LaunchedEffect(errorMessage) {
        errorMessage?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearError()
        }
    }

    // FR-43: "N일 더 기록하면" guide or a share failure
    LaunchedEffect(shareState.message) {
        shareState.message?.let {
            snackbarHostState.showSnackbar(it)
            shareViewModel.clearMessage()
        }
    }
    shareState.sheet?.let { OutfitShareSheet(sheet = it, viewModel = shareViewModel) }

    Scaffold(
        containerColor = WearonColors.Ivory,
        // 바깥 AppNavigation Scaffold가 이미 시스템 바 인셋을 적용하므로 중복 적용 방지
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(vertical = 20.dp)
                .animateContentSize()
        ) {
            Text(
                "WEARON",
                fontSize = 22.sp,
                fontWeight = FontWeight.Black,
                letterSpacing = 2.sp,
                color = WearonColors.Ink,
                modifier = Modifier.padding(horizontal = 20.dp)
            )

            Spacer(Modifier.height(20.dp))
            WeatherCard(
                weather = weather,
                isLoading = isWeatherLoading,
                locationLabel = locationLabel,
                timeline = timeline,
                ruleNotes = ruleNotes,
                onRetry = viewModel::loadWeather,
                modifier = Modifier.padding(horizontal = 20.dp)
            )

            when (closet.status) {
                // FR-39: an empty closet gets the guide card from the start instead of the chips and the button
                HomeClosetStatus.EMPTY -> {
                    Spacer(Modifier.height(24.dp))
                    ClosetGuideCard(
                        isCreatingSample = isCreatingSample,
                        onRegister = onRegister,
                        onSample = viewModel::createSampleCloset,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }
                HomeClosetStatus.FAILED -> {
                    Spacer(Modifier.height(24.dp))
                    LoadFailedNotice(
                        closet.notice,
                        onRetry = viewModel::loadCloset,
                        modifier = Modifier.padding(horizontal = 20.dp)
                    )
                }
                HomeClosetStatus.LOADING -> Unit
                HomeClosetStatus.NO_COMBO, HomeClosetStatus.READY -> RecommendSection(
                    closet = closet,
                    viewModel = viewModel,
                    wearViewModel = wearViewModel,
                    onRegister = onRegister,
                    onShareLook = shareViewModel::openSituation,
                    tryOnLine = tryOnLine,
                    onTryOnLook = { look, situation ->
                        tryOnViewModel.open(look.items, situation)
                        onTryOnLook()
                    }
                )
            }

            val card = weekCard
            if (card != null) {
                Spacer(Modifier.height(28.dp))
                WeekWearCardView(
                    card = card,
                    sharing = shareState.loadingWeek,
                    onShare = shareViewModel::openWeek,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
            } else if (weekFailed) {
                // FR-39: a failed load is not "no wears"
                Spacer(Modifier.height(28.dp))
                LoadFailedNotice(
                    HomeWearViewModel.MSG_WEEK_FAILED,
                    onRetry = wearViewModel::loadSummary,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
            }
        }
    }
}

/** Situation chips, then (FR-39) the missing-kind hint card or the recommend button and the looks. */
@Composable
private fun RecommendSection(
    closet: HomeCloset,
    viewModel: HomeViewModel,
    wearViewModel: HomeWearViewModel,
    onRegister: () -> Unit,
    onShareLook: (LookCard, Situation) -> Unit,
    tryOnLine: String?,
    onTryOnLook: (LookCard, Situation) -> Unit
) {
    val recordedLooks by wearViewModel.recorded.collectAsState()
    val savingLooks by wearViewModel.saving.collectAsState()
    val launderedLooks by wearViewModel.laundered.collectAsState()
    val launderSavingLooks by wearViewModel.launderSaving.collectAsState()
    val availabilityText by viewModel.availabilityText.collectAsState()
    val weather by viewModel.weather.collectAsState()
    val selectedSituation by viewModel.selectedSituation.collectAsState()
    val looks by viewModel.looks.collectAsState()
    val isRecommending by viewModel.isRecommending.collectAsState()
    val recommendFailed by viewModel.recommendFailed.collectAsState()
    val recommendNotice by viewModel.recommendNotice.collectAsState()
    Column {
            Spacer(Modifier.height(28.dp))
            Text(
                "오늘은 어떤 날인가요?",
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                color = WearonColors.Ink,
                modifier = Modifier.padding(horizontal = 20.dp)
            )
            Spacer(Modifier.height(12.dp))
            SituationChips(
                selected = selectedSituation,
                onSelect = viewModel::selectSituation
            )

            if (closet.status == HomeClosetStatus.NO_COMBO && closet.hint != null) {
                // FR-39: the looks would be empty anyway; say which kind is missing
                Spacer(Modifier.height(24.dp))
                ComboHintCard(hint = closet.hint, onRegister = onRegister, modifier = Modifier.padding(horizontal = 20.dp))
                return@Column
            }

            Spacer(Modifier.height(24.dp))
            GradientButton(
                onClick = viewModel::recommend,
                enabled = weather != null && !isRecommending,
                modifier = Modifier
                    .padding(horizontal = 20.dp)
                    .fillMaxWidth()
                    .height(52.dp)
            ) {
                if (isRecommending) {
                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = WearonColors.Primary)
                } else {
                    Text("오늘의 코디 추천", fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
                }
            }

            if (recommendFailed && looks.isEmpty()) {
                // FR-39: a failed recommendation is not "no looks"
                Spacer(Modifier.height(24.dp))
                LoadFailedNotice(
                    recommendNotice,
                    onRetry = viewModel::recommend,
                    modifier = Modifier.padding(horizontal = 20.dp)
                )
            } else if (looks.isNotEmpty()) {
                Spacer(Modifier.height(32.dp))
                // recordedLooks/savingLooks are read here so a change recomposes the buttons
                val wearStateOf: (LookCard) -> WearButtonState = remember(recordedLooks, savingLooks) {
                    { look -> wearViewModel.buttonState(look) }
                }
                val laundryStateOf: (LookCard) -> LaundryButtonState =
                    remember(recordedLooks, savingLooks, launderedLooks, launderSavingLooks) {
                        { look -> wearViewModel.laundryState(look) }
                    }
                LookPager(
                    looks = looks,
                    situation = selectedSituation,
                    availabilityText = availabilityText,
                    wearStateOf = wearStateOf,
                    laundryStateOf = laundryStateOf,
                    onWorn = wearViewModel::recordWorn,
                    onLaundry = wearViewModel::putInLaundry,
                    onShare = { look -> onShareLook(look, selectedSituation) },
                    tryOnLine = tryOnLine,
                    onTryOn = { look -> onTryOnLook(look, selectedSituation) }
                )
            }
    }
}

@Composable
private fun WeatherCard(
    weather: Weather?,
    isLoading: Boolean,
    locationLabel: String,
    timeline: CommuteTimeline?,
    ruleNotes: List<String>,
    onRetry: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(WearonShapes.Card)
            .background(WearonColors.Beige)
            .padding(horizontal = 18.dp, vertical = 14.dp)
    ) {
        CurrentWeatherRow(weather, isLoading, locationLabel, onRetry)
        // FR-30: going out -> midday -> coming back, and the rule lines of the last recommendation
        if (weather != null && !isLoading) {
            timeline?.let {
                Spacer(Modifier.height(12.dp))
                Box(Modifier.fillMaxWidth().height(1.dp).background(WearonColors.BeigeDeep.copy(alpha = 0.4f)))
                Spacer(Modifier.height(10.dp))
                TimelineRow(it)
            }
            ruleNotes.forEach { note ->
                Spacer(Modifier.height(6.dp))
                Text(note, fontSize = 12.sp, color = WearonColors.Ink)
            }
        }
    }
}

@Composable
private fun TimelineRow(timeline: CommuteTimeline) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(
            timeline.pointsText,
            fontSize = 13.sp,
            color = WearonColors.Ink,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            timeline.rangeText,
            fontSize = 13.sp,
            fontWeight = if (timeline.rangeEmphasized) FontWeight.Bold else FontWeight.Normal,
            color = if (timeline.rangeEmphasized) WearonColors.Ink else WearonColors.SubText
        )
    }
}

@Composable
private fun CurrentWeatherRow(
    weather: Weather?,
    isLoading: Boolean,
    locationLabel: String,
    onRetry: () -> Unit
) {
    // 기온을 크게, 나머지는 보조 정보로
    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        when {
            isLoading -> {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = WearonColors.Ink)
                Spacer(Modifier.width(10.dp))
                Text("날씨를 불러오는 중…", color = WearonColors.SubText, fontSize = 13.sp)
            }
            weather == null -> {
                Text("날씨 정보를 불러올 수 없어요", color = WearonColors.SubText, fontSize = 13.sp, modifier = Modifier.weight(1f))
                Text(
                    "다시 시도",
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = WearonColors.Ink,
                    modifier = Modifier.clickable(onClick = onRetry).padding(4.dp)
                )
            }
            else -> {
                Text(
                    HomeTexts.temperatureText(weather.temperature),
                    fontSize = 40.sp,
                    fontWeight = FontWeight.Light,
                    letterSpacing = (-1).sp,
                    color = WearonColors.Ink
                )
                Spacer(Modifier.width(14.dp))
                Column(modifier = Modifier.weight(1f)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        // ui-spec: no emoji. The condition text next to the icon already describes it.
                        Icon(
                            weatherIcon(weather.condition),
                            contentDescription = null,
                            tint = WearonColors.Ink,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(4.dp))
                        Text(
                            weather.condition,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            color = WearonColors.Ink
                        )
                    }
                    Text(
                        "습도 ${weather.humidity}% · 바람 ${"%.1f".format(weather.windSpeed)}m/s",
                        fontSize = 12.sp,
                        color = WearonColors.SubText
                    )
                }
                Text(locationLabel, fontSize = 12.sp, color = WearonColors.SubText)
            }
        }
    }
}

@Composable
private fun SituationChips(selected: Situation, onSelect: (Situation) -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        HOME_SITUATIONS.forEach { situation ->
            val isSelected = situation == selected
            Box(
                modifier = Modifier
                    .height(34.dp)
                    .clip(WearonShapes.Image)
                    .background(if (isSelected) WearonColors.Ink else WearonColors.White)
                    .border(1.dp, if (isSelected) WearonColors.Ink else WearonColors.Line, WearonShapes.Image)
                    .clickable { onSelect(situation) }
                    .padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    situation.label,
                    fontSize = 13.sp,
                    fontWeight = if (isSelected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (isSelected) Color.White else WearonColors.Ink
                )
            }
        }
    }
}

@Composable
private fun LookPager(
    looks: List<LookCard>,
    situation: Situation,
    availabilityText: String?,
    wearStateOf: (LookCard) -> WearButtonState,
    laundryStateOf: (LookCard) -> LaundryButtonState,
    onWorn: (LookCard) -> Unit,
    onLaundry: (LookCard) -> Unit,
    onShare: (LookCard) -> Unit,
    tryOnLine: String?,
    onTryOn: (LookCard) -> Unit
) {
    val pagerState = rememberPagerState(pageCount = { looks.size })
    // 추천이 새로 오면 첫 장부터 다시 보여줌
    LaunchedEffect(looks) { pagerState.scrollToPage(0) }

    Column {
        Row(
            modifier = Modifier.padding(horizontal = 20.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            Text("오늘의 추천 코디", fontSize = 17.sp, fontWeight = FontWeight.Bold, color = WearonColors.Ink)
            Spacer(Modifier.width(6.dp))
            Text("${situation.label} · ${looks.size}", fontSize = 13.sp, color = WearonColors.SubText)
        }
        availabilityText?.let {
            Spacer(Modifier.height(4.dp))
            Text(it, fontSize = 12.sp, color = WearonColors.SubText, modifier = Modifier.padding(horizontal = 20.dp))
        }
        Spacer(Modifier.height(14.dp))

        HorizontalPager(
            state = pagerState,
            contentPadding = PaddingValues(horizontal = 20.dp),
            pageSpacing = 12.dp,
            verticalAlignment = Alignment.Top
        ) { page ->
            Column {
                LookCardView(index = page, look = looks[page], onShare = { onShare(looks[page]) })
                Spacer(Modifier.height(10.dp))
                // FR-45: outlined "오늘 이거 입었어요" | filled "아바타에 입혀보기", then this week's count on the right
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    WornTodayButton(
                        state = wearStateOf(looks[page]),
                        onClick = { onWorn(looks[page]) },
                        modifier = Modifier.weight(1f)
                    )
                    TryOnLookButton(onClick = { onTryOn(looks[page]) }, modifier = Modifier.weight(1f))
                }
                tryOnLine?.let {
                    Spacer(Modifier.height(6.dp))
                    Text(
                        it,
                        fontSize = 12.sp,
                        color = WearonColors.SubText,
                        textAlign = TextAlign.End,
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                LaundryButton(state = laundryStateOf(looks[page]), onClick = { onLaundry(looks[page]) })
            }
        }

        Spacer(Modifier.height(14.dp))
        PagerDots(count = looks.size, current = pagerState.currentPage)
    }
}

@Composable
private fun LookCardView(index: Int, look: LookCard, onShare: () -> Unit) {
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .clip(WearonShapes.Card)
            .background(WearonColors.White)
            .border(1.dp, WearonColors.Line, WearonShapes.Card)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "LOOK %02d".format(index + 1),
                fontSize = 15.sp,
                fontWeight = FontWeight.Bold,
                letterSpacing = 1.sp,
                color = WearonColors.Ink
            )
            Spacer(Modifier.weight(1f))
            if (look.styleTag.isNotBlank()) {
                Text(
                    look.styleTag,
                    fontSize = 11.sp,
                    fontWeight = FontWeight.Medium,
                    color = WearonColors.Ink,
                    modifier = Modifier
                        .clip(WearonShapes.Image)
                        .background(WearonColors.Beige)
                        .padding(horizontal = 8.dp, vertical = 3.dp)
                )
            }
            // FR-43 situation card
            ShareIconButton(description = "이 코디 공유", onClick = onShare)
        }
        Spacer(Modifier.height(12.dp))
        // FR-40: one flat-lay collage of the whole look + name chips (FR-29 revived piece marked on its chip)
        val pieces = remember(look) { look.collagePieces() }
        OutfitCollage(pieces, Modifier.fillMaxWidth().height(420.dp))
        Spacer(Modifier.height(10.dp))
        OutfitNameChips(pieces, revivedKey = look.revivedClothesId)

        Spacer(Modifier.height(12.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(WearonColors.Line))
        Spacer(Modifier.height(12.dp))
        Text(
            look.reason,
            fontSize = 13.sp,
            lineHeight = 20.sp,
            color = WearonColors.Ink.copy(alpha = 0.75f),
            maxLines = 4,
            overflow = TextOverflow.Ellipsis
        )
    }
}

@Composable
private fun TryOnLookButton(onClick: () -> Unit, modifier: Modifier = Modifier) {
    // FR-47 wording: "아바타에 입혀보기" is longer, so a narrower side padding keeps it on one line at 14sp
    GradientButton(
        onClick = onClick,
        modifier = modifier.height(48.dp),
        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Text(OutfitTryOnCopy.ENTRY_BUTTON, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false)
    }
}

@Composable
private fun WornTodayButton(state: WearButtonState, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val done = state == WearButtonState.DONE
    OutlinedButton(
        onClick = onClick,
        enabled = state == WearButtonState.IDLE,
        modifier = modifier.height(48.dp),
        shape = WearonShapes.Card,
        border = BorderStroke(1.dp, if (done) WearonColors.Beige else WearonColors.Ink),
        colors = ButtonDefaults.outlinedButtonColors(
            containerColor = WearonColors.White,
            contentColor = WearonColors.Ink,
            disabledContainerColor = if (done) WearonColors.Beige else WearonColors.White,
            disabledContentColor = WearonColors.Ink
        )
    ) {
        when (state) {
            WearButtonState.SAVING ->
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = WearonColors.Ink)
            WearButtonState.DONE -> {
                Icon(Icons.Filled.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("착용 기록에 남겼어요", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
            }
            WearButtonState.IDLE -> Text("오늘 이거 입었어요", fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
    }
}

// FR-30 text button under a recorded look: puts its pieces in the laundry basket
@Composable
private fun LaundryButton(state: LaundryButtonState, onClick: () -> Unit) {
    val label = state.label ?: return
    TextButton(
        onClick = onClick,
        enabled = state == LaundryButtonState.IDLE,
        modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)
    ) {
        Text(
            label,
            fontSize = 13.sp,
            fontWeight = if (state == LaundryButtonState.IDLE) FontWeight.SemiBold else FontWeight.Normal,
            color = if (state == LaundryButtonState.IDLE) WearonColors.Ink else WearonColors.SubText,
            textDecoration = if (state == LaundryButtonState.IDLE) TextDecoration.Underline else TextDecoration.None
        )
    }
}

@Composable
private fun WeekWearCardView(card: WeekWearCard, sharing: Boolean, onShare: () -> Unit, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .clip(WearonShapes.Card)
            .border(1.dp, WearonColors.Line, WearonShapes.Card)
            .padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(card.weekText, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = WearonColors.Ink)
        Spacer(Modifier.width(12.dp))
        card.mostWornText?.let {
            Text(
                it,
                fontSize = 12.sp,
                color = WearonColors.SubText,
                textAlign = TextAlign.End,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.weight(1f)
            )
        } ?: Spacer(Modifier.weight(1f))
        // FR-43 weekly card
        if (sharing) {
            Box(Modifier.size(44.dp), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = WearonColors.Ink)
            }
        } else {
            ShareIconButton(description = "이번 주 코디 공유", onClick = onShare)
        }
    }
}

/** FR-43 share icon: 44dp touch area with a content description. */
@Composable
private fun ShareIconButton(description: String, onClick: () -> Unit) {
    IconButton(onClick = onClick, modifier = Modifier.size(44.dp)) {
        Icon(Icons.Filled.Share, contentDescription = description, tint = WearonColors.Ink, modifier = Modifier.size(20.dp))
    }
}

// FR-39: empty closet guide shown from the start: 옷걸이 아이콘 · 안내 · 검정 "옷 등록하기" · 테두리 샘플 버튼
@Composable
private fun ClosetGuideCard(
    isCreatingSample: Boolean,
    onRegister: () -> Unit,
    onSample: () -> Unit,
    modifier: Modifier = Modifier
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(WearonShapes.Card)
            .background(WearonColors.Beige)
            .padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(Icons.Default.Checkroom, contentDescription = null, tint = WearonColors.Ink, modifier = Modifier.size(36.dp))
        Spacer(Modifier.height(12.dp))
        Text(
            HomeViewModel.GUIDE_TITLE,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 22.sp,
            color = WearonColors.Ink,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(16.dp))
        GradientButton(
            onClick = onRegister,
            modifier = Modifier.fillMaxWidth().height(48.dp)
        ) {
            Text(ComboHint.REGISTER_BUTTON, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(8.dp))
        SampleClosetButton(isCreating = isCreatingSample, onClick = onSample, modifier = Modifier.fillMaxWidth())
    }
}

// FR-39: the closet has pieces but a required kind is missing, so there is no look to recommend
@Composable
private fun ComboHintCard(hint: String, onRegister: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(WearonShapes.Card)
            .background(WearonColors.Beige)
            .padding(20.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            hint,
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            lineHeight = 22.sp,
            color = WearonColors.Ink,
            textAlign = TextAlign.Center
        )
        Spacer(Modifier.height(14.dp))
        OutlinedButton(
            onClick = onRegister,
            modifier = Modifier.heightIn(min = 44.dp),
            shape = WearonShapes.Card,
            border = BorderStroke(1.dp, WearonColors.Ink),
            colors = ButtonDefaults.outlinedButtonColors(containerColor = WearonColors.White, contentColor = WearonColors.Ink)
        ) {
            Text(ComboHint.REGISTER_BUTTON, fontWeight = FontWeight.Bold)
        }
    }
}

@Composable
private fun PagerDots(count: Int, current: Int) {
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.Center
    ) {
        repeat(count) { i ->
            val active = i == current
            Box(
                modifier = Modifier
                    .padding(horizontal = 3.dp)
                    .height(2.dp)
                    .width(if (active) 20.dp else 10.dp)
                    .background(if (active) WearonColors.Ink else WearonColors.BeigeDeep.copy(alpha = 0.5f))
            )
        }
    }
}

private fun weatherIcon(condition: String): ImageVector = when (condition) {
    "맑음" -> Icons.Default.WbSunny
    "구름많음" -> Icons.Default.Cloud
    "비" -> Icons.Default.Umbrella
    "천둥번개" -> Icons.Default.Thunderstorm
    "눈" -> Icons.Default.AcUnit
    "안개", "황사" -> Icons.Default.Dehaze
    else -> Icons.Default.WbCloudy
}
