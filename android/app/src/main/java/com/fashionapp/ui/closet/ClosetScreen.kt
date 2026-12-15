package com.fashionapp.ui.closet

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.hilt.navigation.compose.hiltViewModel
import com.fashionapp.data.model.Clothes
import com.fashionapp.ui.common.ComboHintRow
import com.fashionapp.ui.common.SampleClosetButton
import com.fashionapp.ui.common.createCameraImageUri
import com.fashionapp.ui.onboarding.PickedPhoto
import androidx.compose.ui.graphics.SolidColor
import com.fashionapp.ui.theme.ClothesSwatches
import com.fashionapp.ui.theme.WearonBrushes
import com.fashionapp.ui.theme.WearonColors
import com.fashionapp.ui.theme.WearonShapes

// 갤러리에서 한 번에 고를 수 있는 최대 장수
private const val MAX_PICK = 10

@Composable
fun ClosetScreen(
    onOpenClothes: (Clothes) -> Unit = {},
    onGoToOutfits: () -> Unit = {},
    viewModel: ClosetViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val grid by viewModel.grid.collectAsState()
    val clothes = grid.items
    val counts by viewModel.countByCategory.collectAsState()
    val title by viewModel.title.collectAsState()
    val loadNotice by viewModel.loadNotice.collectAsState()
    val selectedCategory by viewModel.selectedCategory.collectAsState()
    val sort by viewModel.sort.collectAsState()
    val today by viewModel.today.collectAsState()
    val summary by viewModel.summary.collectAsState()
    val boughtIds by viewModel.boughtIds.collectAsState()
    val laundryCount by viewModel.laundryCount.collectAsState()
    val laundryOnly by viewModel.laundryOnly.collectAsState()
    val isFinishingLaundry by viewModel.isFinishingLaundry.collectAsState()
    val sampleNotice by viewModel.sampleNotice.collectAsState()
    val isDeletingSamples by viewModel.isDeletingSamples.collectAsState()
    val body by viewModel.body.collectAsState()
    val comboHint by viewModel.comboHint.collectAsState()
    val isCreatingSample by viewModel.isCreatingSample.collectAsState()
    val registerMenuRequested by viewModel.registerMenuRequested.collectAsState()
    val registerProgress by viewModel.registerProgress.collectAsState()
    val isRegistering = registerProgress != null
    val message by viewModel.message.collectAsState()
    val urlState by viewModel.urlState.collectAsState()
    val reward by viewModel.reward.collectAsState()
    val review by viewModel.review.collectAsState()
    val nextBestRows by viewModel.nextBestRows.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    var showAddMenu by remember { mutableStateOf(false) }
    var pendingCameraUri by remember { mutableStateOf<Uri?>(null) }
    var deleteTarget by remember { mutableStateOf<Clothes?>(null) }

    // FR-19: back to the first row when the filter or sort changes; data refreshes keep the position.
    // The handled version is saved so coming back from the detail screen does not jump to the top.
    val gridState = rememberLazyGridState()
    val headers = ClosetList.headerItems(
        hasSampleNotice = sampleNotice != null,
        hasComboHint = comboHint != null,
        hasNextBest = nextBestRows.isNotEmpty(),
        isRegistering = isRegistering,
        body = body
    )
    var handledScrollVersion by rememberSaveable { mutableIntStateOf(grid.scrollToTopVersion) }
    LaunchedEffect(grid.scrollToTopVersion) {
        if (grid.scrollToTopVersion != handledScrollVersion) {
            handledScrollVersion = grid.scrollToTopVersion
            // FR-42 (#166): back up to the chip row, which now scrolls with the cards
            ClosetList.scrollTargetOnViewChange(headers, gridState.firstVisibleItemIndex)
                ?.let { gridState.scrollToItem(it) }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
        val uri = pendingCameraUri
        pendingCameraUri = null
        // FR-44: the review step ("다듬은 사진 / 원본") comes before the upload
        if (success && uri != null) viewModel.reviewPhotos(listOf(pickedPhoto(context, uri)))
    }

    fun launchCamera() {
        val uri = createCameraImageUri(context)
        pendingCameraUri = uri
        cameraLauncher.launch(uri)
    }

    val cameraPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) launchCamera() else viewModel.setMessage("카메라 권한이 필요합니다.")
    }

    // 포토 피커 다중 선택 — 한 번에 너무 많이 올리면 AI 분류 대기가 길어지므로 최대 장수 제한
    val galleryLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.PickMultipleVisualMedia(maxItems = MAX_PICK)
    ) { uris: List<Uri> ->
        viewModel.reviewPhotos(uris.map { pickedPhoto(context, it) })
    }

    fun requestCamera() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) launchCamera() else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
    }

    // FR-39: "옷 등록하기" on the home tab opens the register menu here once
    LaunchedEffect(registerMenuRequested) {
        if (registerMenuRequested) {
            if (!isRegistering) showAddMenu = true
            viewModel.onRegisterMenuShown()
        }
    }

    // FR-19: back on the closet tab (tab switch, app resume) after a failed load -> load again
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { viewModel.onResume() }

    LaunchedEffect(message) {
        message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    Scaffold(
        containerColor = WearonColors.Ivory,
        // 바깥 AppNavigation Scaffold가 이미 시스템 바 인셋을 적용하므로 중복 적용 방지
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbarHostState) },
        bottomBar = {
            if (laundryOnly && laundryCount > 0) {
                FinishLaundryBar(count = laundryCount, isSaving = isFinishingLaundry, onFinish = viewModel::finishLaundry)
            }
        }
    ) { padding ->
        Column(modifier = Modifier.padding(padding).fillMaxSize()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(start = 20.dp, end = 12.dp, top = 20.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(title, fontSize = 22.sp, fontWeight = FontWeight.Black, color = WearonColors.Ink)
                Spacer(Modifier.weight(1f))
                Box {
                    Row(
                        modifier = Modifier
                            .clip(WearonShapes.Pill)
                            .background(if (isRegistering) SolidColor(WearonColors.Line) else WearonBrushes.Button)
                            .clickable(enabled = !isRegistering) { showAddMenu = true }
                            .heightIn(min = 44.dp)
                            .padding(horizontal = 14.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text("＋ 옷 등록", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = WearonColors.White)
                    }
                    DropdownMenu(expanded = showAddMenu, onDismissRequest = { showAddMenu = false }) {
                        DropdownMenuItem(
                            text = { Text("사진 촬영") },
                            onClick = { showAddMenu = false; requestCamera() }
                        )
                        DropdownMenuItem(
                            text = { Text("갤러리에서 선택 (최대 ${MAX_PICK}장)") },
                            onClick = {
                                showAddMenu = false
                                galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                            }
                        )
                        DropdownMenuItem(
                            text = { Text("상품 주소로 등록") },
                            onClick = {
                                showAddMenu = false
                                viewModel.openUrlDialog()
                            }
                        )
                    }
                }
            }

            // FR-42 (#166): only the title row is fixed; the header items scroll with the cards in one grid
            LazyVerticalGrid(
                columns = GridCells.Fixed(2),
                state = gridState,
                // 좌우 여백과 간격을 줄여 사진을 최대한 크게 (쇼핑몰 상품 그리드 느낌)
                contentPadding = PaddingValues(bottom = 24.dp),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxSize()
            ) {
                headers.forEach { header ->
                    item(key = header, span = { GridItemSpan(maxLineSpan) }, contentType = header) {
                        when (header) {
                            ClosetHeaderItem.SAMPLE_NOTICE -> sampleNotice?.let { notice ->
                                SampleNoticeRow(notice = notice, isDeleting = isDeletingSamples, onDelete = viewModel::deleteSamples)
                            }
                            ClosetHeaderItem.SUMMARY -> Column {
                                Spacer(Modifier.height(14.dp))
                                SummaryRow(summary = summary, onUnwornClick = viewModel::showUnworn)
                            }
                            // FR-39: why the closet makes no combo; tapping opens the register menu
                            ClosetHeaderItem.COMBO_HINT -> comboHint?.let { hint ->
                                ComboHintRow(text = hint, onClick = { if (!isRegistering) showAddMenu = true })
                            }
                            // FR-42: the kinds worth registering next; a row opens the register menu
                            ClosetHeaderItem.NEXT_BEST ->
                                NextBestCard(rows = nextBestRows, onRowClick = { if (!isRegistering) showAddMenu = true })
                            ClosetHeaderItem.CHIPS -> Column {
                                Spacer(Modifier.height(12.dp))
                                CategoryChips(
                                    selected = selectedCategory,
                                    counts = counts,
                                    onSelect = viewModel::selectCategory,
                                    laundryCount = laundryCount,
                                    laundryOnly = laundryOnly,
                                    onLaundry = viewModel::showLaundry
                                )
                            }
                            ClosetHeaderItem.SORT -> Column {
                                SortRow(count = clothes.size.takeIf { counts.isNotEmpty() }, selected = sort, onSelect = viewModel::selectSort)
                                Spacer(Modifier.height(4.dp))
                            }
                            ClosetHeaderItem.REGISTER_PROGRESS -> registerProgress?.let { RegisterProgressCard(it) }
                            ClosetHeaderItem.BODY_STATE -> ClosetBodyState(
                                body = body,
                                loadNotice = loadNotice,
                                isCreatingSample = isCreatingSample,
                                onRetry = viewModel::retry,
                                onCreateSample = viewModel::createSampleCloset
                            )
                        }
                    }
                }
                if (body == ClosetBody.GRID) {
                    itemsIndexed(clothes, key = { _, item -> item.id }) { index, item ->
                        // 2 columns: outer side keeps the 16dp screen margin, rows are 18dp apart
                        val margin = if (index % 2 == 0) Modifier.padding(start = 16.dp) else Modifier.padding(end = 16.dp)
                        Box(margin.padding(bottom = 18.dp)) {
                            ClothesCard(
                                item,
                                badge = ClosetList.badge(item, boughtIds, today),
                                onClick = { onOpenClothes(item) },
                                onDelete = { deleteTarget = item }
                            )
                        }
                    }
                }
            }
        }
    }

    urlState?.let { state ->
        UrlRegisterDialog(
            state = state,
            onUrlChange = viewModel::setUrl,
            onFetch = viewModel::fetchProduct,
            onSelectImage = viewModel::selectUrlImage,
            onRegister = viewModel::registerFromUrl,
            onDismiss = viewModel::closeUrlDialog
        )
    }

    review?.let { current ->
        RegisterReviewSheet(
            review = current,
            onChoose = viewModel::chooseCleaned,
            onConfirm = viewModel::confirmReview,
            onCancel = viewModel::cancelReview
        )
    }

    // FR-42: +N sheet once a registration ends
    reward?.let { current ->
        RegisterRewardSheet(
            reward = current,
            onDismiss = viewModel::dismissReward,
            onShowOutfits = {
                viewModel.dismissReward()
                onGoToOutfits()
            },
            onRegisterMore = {
                viewModel.dismissReward()
                if (!isRegistering) showAddMenu = true
            }
        )
    }

    deleteTarget?.let { target ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            title = { Text("옷을 삭제할까요?") },
            text = { Text(target.name ?: target.category.label) },
            confirmButton = {
                TextButton(onClick = { viewModel.delete(target); deleteTarget = null }) {
                    Text("삭제", color = WearonColors.Error)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) { Text("취소", color = WearonColors.Ink) }
            },
            containerColor = WearonColors.White
        )
    }
}

private fun pickedPhoto(context: Context, uri: Uri) =
    PickedPhoto(open = { context.contentResolver.openInputStream(uri) }, mimeType = context.contentResolver.getType(uri))

internal fun Modifier.dashedBorder(color: Color): Modifier = drawWithContent {
    drawContent()
    val stroke = 1.5.dp.toPx()
    val inset = stroke / 2
    drawRoundRect(
        color = color,
        topLeft = Offset(inset, inset),
        size = Size(size.width - stroke, size.height - stroke),
        cornerRadius = CornerRadius(4.dp.toPx()),
        style = Stroke(width = stroke, pathEffect = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx())))
    )
}

// Register progress card under the sort row (one card for single or multi-photo registration)
@Composable
private fun RegisterProgressCard(progress: RegisterProgress) {
    val stageLabel = when (progress.stage) {
        RegisterStage.DOWNLOADING -> "상품 이미지를 가져오는 중…"
        RegisterStage.COMPRESSING -> "사진을 최적화하는 중…"
        RegisterStage.UPLOADING -> "업로드 중 ${progress.uploadPercent}%"
        RegisterStage.ANALYZING -> "AI가 옷을 분류하는 중…"
    }
    // 여러 장일 때만 "3/5 ·" 앞붙임
    val label = if (progress.total > 1) "${progress.current}/${progress.total} · $stageLabel" else stageLabel
    Column(
        modifier = Modifier
            .padding(horizontal = 16.dp, vertical = 12.dp)
            .fillMaxWidth()
            .clip(WearonShapes.Card)
            .background(WearonColors.Beige)
            .padding(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            CircularProgressIndicator(modifier = Modifier.size(18.dp), strokeWidth = 2.dp, color = WearonColors.Ink)
            Spacer(Modifier.width(12.dp))
            Text(label, fontSize = 13.sp, color = WearonColors.Ink)
        }
        Spacer(Modifier.height(10.dp))
        val barModifier = Modifier.fillMaxWidth().height(4.dp).clip(CircleShape)
        if (progress.stage == RegisterStage.ANALYZING) {
            // 서버가 AI 분류하는 동안은 끝을 알 수 없으므로 불확정 바
            LinearProgressIndicator(modifier = barModifier, color = WearonColors.Ink, trackColor = WearonColors.White)
        } else {
            // 앞서 끝낸 장수 + 지금 장의 압축/업로드 진행분(전체의 절반까지, 나머지 절반은 AI 분류)
            val within = if (progress.stage == RegisterStage.UPLOADING) 0.05f + 0.45f * progress.uploadPercent / 100f else 0.02f
            LinearProgressIndicator(
                progress = { ((progress.current - 1) + within) / progress.total },
                modifier = barModifier,
                color = WearonColors.Ink,
                trackColor = WearonColors.White
            )
        }
    }
}

// FR-19 states shown in place of the cards, under the header items of the same scroll
@Composable
private fun ClosetBodyState(
    body: ClosetBody,
    loadNotice: String,
    isCreatingSample: Boolean,
    onRetry: () -> Unit,
    onCreateSample: () -> Unit
) {
    when (body) {
        ClosetBody.LOADING -> Box(Modifier.fillMaxWidth().padding(vertical = 80.dp), contentAlignment = Alignment.Center) {
            CircularProgressIndicator(color = WearonColors.BeigeDeep)
        }
        ClosetBody.FAILED -> ClosetLoadFailed(notice = loadNotice, onRetry = onRetry)
        ClosetBody.EMPTY -> EmptyCloset(isFiltered = false) {
            // FR-39: the way to the sample closet after the onboarding was dismissed
            Spacer(Modifier.height(18.dp))
            SampleClosetButton(isCreating = isCreatingSample, onClick = onCreateSample)
        }
        ClosetBody.EMPTY_FILTERED -> EmptyCloset(isFiltered = true)
        ClosetBody.GRID -> Unit
    }
}

// FR-19: the list could not be loaded; never shown as an empty closet
@Composable
private fun ClosetLoadFailed(notice: String, onRetry: () -> Unit) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 60.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(notice, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = WearonColors.Ink, textAlign = TextAlign.Center)
        Spacer(Modifier.height(14.dp))
        OutlinedButton(
            onClick = onRetry,
            modifier = Modifier.heightIn(min = 44.dp),
            shape = WearonShapes.Image,
            border = BorderStroke(1.dp, WearonColors.Ink)
        ) {
            Text("다시 시도", fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = WearonColors.Ink)
        }
    }
}

@Composable
private fun EmptyCloset(isFiltered: Boolean, extra: @Composable () -> Unit = {}) {
    Column(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 40.dp, vertical = 60.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text(
            if (isFiltered) "이 카테고리에 등록된 옷이 없어요" else "아직 등록된 옷이 없어요",
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold,
            color = WearonColors.Ink
        )
        Spacer(Modifier.height(6.dp))
        Text(
            "사진을 찍거나 갤러리에서 고르면\nAI가 자동으로 분류해드려요",
            fontSize = 13.sp,
            color = WearonColors.SubText,
            lineHeight = 19.sp,
            textAlign = androidx.compose.ui.text.style.TextAlign.Center
        )
        extra()
    }
}

// AI가 주는 한국어 대표 색상명 → 스와치 색 (목록에 없으면 스와치 없이 텍스트만 표시)
internal fun colorSwatch(name: String): Color? = ClothesSwatches.of(name)
