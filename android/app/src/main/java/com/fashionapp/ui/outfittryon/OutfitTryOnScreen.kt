package com.fashionapp.ui.outfittryon

import android.Manifest
import android.content.pm.PackageManager
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ModalBottomSheet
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
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import com.fashionapp.data.model.Clothes
import com.fashionapp.data.model.ClothesCategory
import com.fashionapp.ui.common.GradientButton
import com.fashionapp.ui.common.LoadFailedNotice
import com.fashionapp.ui.common.OutfitCollage
import com.fashionapp.ui.common.OutfitNameChips
import com.fashionapp.ui.common.displayName
import com.fashionapp.ui.fitting.FittingCopy
import com.fashionapp.ui.fitting.VtonConsentDialog
import com.fashionapp.ui.home.OutfitShareSheet
import com.fashionapp.ui.home.OutfitShareViewModel
import com.fashionapp.ui.theme.WearonColors
import com.fashionapp.ui.theme.WearonShapes

/**
 * FR-45 '코디 통째로 입어보기': picking → (camera) → result, with the fitting loading view while generating.
 * FR-47: with an avatar there is no photo step; without one a sheet offers making one ([onMakeAvatar]) or a photo.
 * [avatarCreated] is true once the builder opened from here has finished; [onAvatarCreatedHandled] clears it.
 */
@Composable
fun OutfitTryOnScreen(
    onBack: () -> Unit,
    onMakeAvatar: () -> Unit = {},
    avatarCreated: Boolean = false,
    onAvatarCreatedHandled: () -> Unit = {},
    viewModel: OutfitTryOnViewModel = hiltViewModel(),
    shareViewModel: OutfitShareViewModel = hiltViewModel()
) {
    val context = LocalContext.current
    val state by viewModel.state.collectAsState()
    val shareState by shareViewModel.state.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) { viewModel.start() }
    LaunchedEffect(state.message) {
        state.message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessage()
        }
    }
    LaunchedEffect(shareState.message) {
        shareState.message?.let {
            snackbarHostState.showSnackbar(it)
            shareViewModel.clearMessage()
        }
    }

    val galleryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri: Uri? ->
        uri?.let { viewModel.onPersonPhoto(context, it) }
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission(),
        viewModel::onCameraPermissionResult
    )
    // The permission dialog and the photo picker open here, after the photo source sheet has left the screen,
    // not from inside the sheet's click (FR-45 bug: '카메라로 찍기' did nothing on a real device)
    LaunchedEffect(state.pendingLaunch) {
        when (state.pendingLaunch) {
            PhotoLaunch.CAMERA_PERMISSION -> permissionLauncher.launch(Manifest.permission.CAMERA)
            PhotoLaunch.GALLERY ->
                galleryLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            null -> return@LaunchedEffect
        }
        viewModel.onLaunchHandled()
    }

    // FR-47: the board is drawn here (it needs a Context) and sent for the avatar
    LaunchedEffect(state.avatarRequested) {
        if (state.avatarRequested) viewModel.tryOnWithAvatar(context)
    }
    LaunchedEffect(avatarCreated) {
        if (avatarCreated) {
            onAvatarCreatedHandled()
            viewModel.onAvatarCreated()
        }
    }

    if (state.showAvatarChoice) {
        AvatarChoiceSheet(
            onMakeAvatar = {
                viewModel.chooseMakeAvatar()
                onMakeAvatar()
            },
            onOwnPhoto = viewModel::requestPhoto,
            onDismiss = viewModel::dismissAvatarChoice
        )
    }
    if (state.showConsent) {
        VtonConsentDialog(
            isSaving = state.isSavingConsent,
            onAgree = viewModel::agreeAndContinue,
            onDismiss = viewModel::dismissConsent
        )
    }
    if (state.showPhotoSource) {
        PhotoSourceSheet(
            onCamera = {
                viewModel.onCameraChosen(
                    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
                )
            },
            onGallery = viewModel::chooseGallery,
            onDismiss = viewModel::dismissPhotoSource
        )
    }
    state.pickingSlot?.let { slot ->
        SlotPickerSheet(
            slot = slot,
            choices = state.choices(slot),
            selected = state.selection[slot],
            onPick = viewModel::pick,
            onRemove = { viewModel.removeSlot(slot) },
            onDismiss = viewModel::closeSlot
        )
    }
    shareState.sheet?.let { OutfitShareSheet(sheet = it, viewModel = shareViewModel) }

    if (state.step == OutfitTryOnStep.CAMERA) {
        BackHandler(onBack = viewModel::closeCamera)
        GuidedCamera(
            pieces = state.selection.collagePieces(),
            onCaptured = { uri -> viewModel.onPersonPhoto(context, uri) },
            onClose = viewModel::closeCamera,
            onUnavailable = viewModel::onCameraDenied
        )
        return
    }
    if (state.step == OutfitTryOnStep.RESULT) BackHandler(onBack = viewModel::backToPick)

    Scaffold(
        containerColor = WearonColors.Ivory,
        contentWindowInsets = WindowInsets(0),
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                IconButton(
                    onClick = { if (state.step == OutfitTryOnStep.RESULT) viewModel.backToPick() else onBack() },
                    modifier = Modifier.size(44.dp)
                ) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로", tint = WearonColors.Ink)
                }
            }
            when {
                state.isProcessing -> ProcessingView()
                state.step == OutfitTryOnStep.RESULT && state.result != null -> ResultView(
                    state = state,
                    onToggleStyle = viewModel::toggleStyle,
                    styleText = styleTextInput(state, viewModel),
                    onRestyle = viewModel::restyle,
                    onRetry = viewModel::retry,
                    onOwnPhoto = viewModel::requestPhoto,
                    // FR-49: back to the purchase check result, which is right below this screen
                    onBuyLink = onBack,
                    onShare = {
                        state.result?.let { result ->
                            shareViewModel.openTryOn(state.resultPieces, result.resultImageUrl, state.situation)
                        }
                    }
                )
                else -> PickView(state = state, viewModel = viewModel)
            }
        }
    }
}

// FR-51: the '말로 정하기' row of both '입는 방식' sections
private fun styleTextInput(state: OutfitTryOnState, viewModel: OutfitTryOnViewModel) = StyleTextInput(
    text = state.styleText,
    notice = state.styleTextNotice,
    canApply = state.canApplyStyleText,
    isResolving = state.isResolvingStyle,
    onTextChange = viewModel::onStyleTextChange,
    onApply = viewModel::applyStyleText
)

@Composable
private fun PickView(state: OutfitTryOnState, viewModel: OutfitTryOnViewModel) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, bottom = 32.dp)
    ) {
        Text(state.title, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = WearonColors.Ink)
        Spacer(Modifier.height(4.dp))
        Text(state.subtitle, fontSize = 13.sp, color = WearonColors.SubText)
        Spacer(Modifier.height(20.dp))

        if (state.closetFailed && state.closet.isEmpty()) {
            LoadFailedNotice(OutfitTryOnCopy.MSG_CLOSET_FAILED, onRetry = viewModel::loadCloset)
            Spacer(Modifier.height(16.dp))
        }
        if (state.prefilledFromCombo) {
            Text(OutfitTryOnCopy.PREFILLED_HINT, fontSize = 12.sp, color = WearonColors.SubText)
            Spacer(Modifier.height(8.dp))
        }

        OutfitSelection.SLOTS.chunked(2).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                row.forEach { slot ->
                    val candidate = state.selection.candidate?.takeIf { it.category == slot }
                    if (candidate != null) {
                        CandidateSlotCard(
                            slot = slot,
                            candidate = candidate,
                            onRemove = { viewModel.removeSlot(slot) },
                            modifier = Modifier.weight(1f)
                        )
                    } else {
                        SlotCard(
                            slot = slot,
                            clothes = state.selection[slot],
                            onClick = { viewModel.openSlot(slot) },
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
            }
            Spacer(Modifier.height(10.dp))
        }

        // FR-50: '입는 방식' under the slots
        if (!state.selection.isEmpty) {
            Spacer(Modifier.height(6.dp))
            WearStyleSection(
                style = state.style,
                enabledGroups = state.enabledStyleGroups,
                onToggle = viewModel::toggleStyle,
                styleText = styleTextInput(state, viewModel)
            )
            Spacer(Modifier.height(10.dp))
        }

        Spacer(Modifier.height(6.dp))
        Text(
            OutfitTryOnCopy.PICK_NOTICE,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            color = WearonColors.Accent,
            modifier = Modifier
                .fillMaxWidth()
                .clip(WearonShapes.Image)
                .background(WearonColors.TintLavender)
                .padding(12.dp)
        )

        Spacer(Modifier.height(20.dp))
        GradientButton(
            onClick = viewModel::requestTryOn,
            enabled = state.canStart,
            modifier = Modifier.fillMaxWidth().height(52.dp)
        ) {
            Text(OutfitTryOnCopy.startLabel(state.selection.count), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        state.weeklyLine?.let { line ->
            Spacer(Modifier.height(8.dp))
            Text(line, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = WearonColors.Ink)
        }
        Spacer(Modifier.height(10.dp))
        Text(FittingCopy.TRANSFER_NOTICE, fontSize = 12.sp, color = WearonColors.SubText)
    }
}

/** Picked: purple 2dp border + photo + "바꾸기". Empty: purple dashed border + "+ {종류} 고르기" + "안 골라도 돼요". */
@Composable
private fun SlotCard(slot: ClothesCategory, clothes: Clothes?, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val base = modifier
        .aspectRatio(3f / 4f)
        .clip(WearonShapes.Card)
        .background(WearonColors.White)
    val bordered = if (clothes != null) {
        base.border(2.dp, WearonColors.Accent, WearonShapes.Card)
    } else {
        base.drawBehind {
            drawRoundRect(
                color = WearonColors.Accent,
                cornerRadius = CornerRadius(16.dp.toPx()),
                style = Stroke(width = 1.5.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(14f, 10f)))
            )
        }
    }
    Box(bordered.clickable(onClick = onClick), contentAlignment = Alignment.Center) {
        if (clothes != null) {
            Column(Modifier.fillMaxSize().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                AsyncImage(
                    model = clothes.imageUrl,
                    contentDescription = "${slot.label}: ${clothes.displayName()}",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.weight(1f).fillMaxWidth().clip(WearonShapes.Image).background(WearonColors.Beige)
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    clothes.displayName(),
                    fontSize = 12.sp,
                    color = WearonColors.Ink,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(OutfitTryOnCopy.SLOT_CHANGE, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = WearonColors.Accent)
            }
        } else {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text(OutfitTryOnCopy.slotPick(slot), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = WearonColors.Accent)
                Spacer(Modifier.height(4.dp))
                Text(OutfitTryOnCopy.SLOT_OPTIONAL, fontSize = 12.sp, color = WearonColors.SubText)
            }
        }
    }
}

/**
 * FR-49 candidate slot: pink 2dp border, cleaned photo, "살까 고민 중" badge top left and "빼기" top right (no change).
 * While the photo is cleaned: a small spinner and "사진 다듬는 중".
 */
@Composable
private fun CandidateSlotCard(
    slot: ClothesCategory,
    candidate: CandidatePiece,
    onRemove: () -> Unit,
    modifier: Modifier = Modifier
) {
    Box(
        modifier
            .aspectRatio(3f / 4f)
            .clip(WearonShapes.Card)
            .background(WearonColors.White)
            .border(2.dp, WearonColors.CandidatePink, WearonShapes.Card)
    ) {
        Column(Modifier.fillMaxSize().padding(10.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Spacer(Modifier.height(30.dp))
            val photo = candidate.photo
            if (photo == null) {
                Column(
                    Modifier.weight(1f).fillMaxWidth(),
                    verticalArrangement = Arrangement.Center,
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp, color = WearonColors.CandidatePink)
                    Spacer(Modifier.height(6.dp))
                    Text(OutfitTryOnCopy.CANDIDATE_CLEANING, fontSize = 12.sp, color = WearonColors.SubText)
                }
            } else {
                AsyncImage(
                    model = photo.bytes,
                    contentDescription = "${slot.label}: ${candidate.name} (${OutfitTryOnCopy.CANDIDATE_BADGE})",
                    contentScale = ContentScale.Fit,
                    modifier = Modifier.weight(1f).fillMaxWidth().clip(WearonShapes.Image).background(WearonColors.Beige)
                )
            }
            Spacer(Modifier.height(6.dp))
            Text(candidate.name, fontSize = 12.sp, color = WearonColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Text(
            OutfitTryOnCopy.CANDIDATE_BADGE,
            fontSize = 11.sp,
            fontWeight = FontWeight.SemiBold,
            color = WearonColors.White,
            modifier = Modifier
                .align(Alignment.TopStart)
                .padding(8.dp)
                .clip(WearonShapes.Image)
                .background(WearonColors.CandidatePink)
                .padding(horizontal = 6.dp, vertical = 2.dp)
        )
        TextButton(
            onClick = onRemove,
            modifier = Modifier.align(Alignment.TopEnd).heightIn(min = 44.dp),
            contentPadding = PaddingValues(horizontal = 8.dp)
        ) {
            Text(OutfitTryOnCopy.CANDIDATE_REMOVE, fontSize = 12.sp, fontWeight = FontWeight.SemiBold, color = WearonColors.CandidatePink)
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SlotPickerSheet(
    slot: ClothesCategory,
    choices: List<Clothes>,
    selected: Clothes?,
    onPick: (Clothes) -> Unit,
    onRemove: () -> Unit,
    onDismiss: () -> Unit
) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = WearonColors.White) {
        Column(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 24.dp)) {
            Text(OutfitTryOnCopy.slotPick(slot).removePrefix("+ "), fontSize = 17.sp, fontWeight = FontWeight.Bold, color = WearonColors.Ink)
            Spacer(Modifier.height(12.dp))
            if (choices.isEmpty()) {
                Text(OutfitTryOnCopy.SLOT_EMPTY_CLOSET, fontSize = 14.sp, color = WearonColors.SubText)
            } else {
                LazyVerticalGrid(
                    columns = GridCells.Fixed(3),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.heightIn(max = 420.dp)
                ) {
                    items(choices, key = { it.id }) { clothes ->
                        val isSelected = clothes.id == selected?.id
                        Column(
                            Modifier
                                .clip(WearonShapes.Image)
                                .border(if (isSelected) 2.dp else 1.dp, if (isSelected) WearonColors.Accent else WearonColors.Line, WearonShapes.Image)
                                .clickable { onPick(clothes) }
                                .padding(6.dp)
                        ) {
                            AsyncImage(
                                model = clothes.imageUrl,
                                contentDescription = clothes.displayName(),
                                contentScale = ContentScale.Fit,
                                modifier = Modifier.fillMaxWidth().aspectRatio(3f / 4f).background(WearonColors.Beige)
                            )
                            Spacer(Modifier.height(4.dp))
                            Text(clothes.displayName(), fontSize = 11.sp, color = WearonColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }
            if (selected != null) {
                Spacer(Modifier.height(8.dp))
                TextButton(onClick = onRemove, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
                    Text(OutfitTryOnCopy.SLOT_REMOVE, fontSize = 14.sp, color = WearonColors.SubText)
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun PhotoSourceSheet(onCamera: () -> Unit, onGallery: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = WearonColors.White) {
        Column(
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            // FR-47: own photos are often mirror selfies
            Text(OutfitTryOnCopy.PHOTO_SOURCE_HINT, fontSize = 13.sp, color = WearonColors.SubText)
            GradientButton(onClick = onCamera, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(OutfitTryOnCopy.SOURCE_CAMERA, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = onGallery,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = WearonShapes.Card,
                border = BorderStroke(1.dp, WearonColors.Ink),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = WearonColors.Ink)
            ) {
                Text(OutfitTryOnCopy.SOURCE_GALLERY, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** FR-47 "누구에게 입혀 볼까요?": no avatar yet — make one (FR-46) or use an own photo. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AvatarChoiceSheet(onMakeAvatar: () -> Unit, onOwnPhoto: () -> Unit, onDismiss: () -> Unit) {
    ModalBottomSheet(onDismissRequest = onDismiss, containerColor = WearonColors.White) {
        Column(
            Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(OutfitTryOnCopy.CHOICE_TITLE, fontSize = 18.sp, fontWeight = FontWeight.Bold, color = WearonColors.Ink)
            Text(OutfitTryOnCopy.CHOICE_BODY, fontSize = 14.sp, lineHeight = 20.sp, color = WearonColors.SubText)
            Spacer(Modifier.height(4.dp))
            GradientButton(onClick = onMakeAvatar, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(OutfitTryOnCopy.CHOICE_MAKE_AVATAR, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            OutlinedButton(
                onClick = onOwnPhoto,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = WearonShapes.Card,
                border = BorderStroke(1.dp, WearonColors.Ink),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = WearonColors.Ink)
            ) {
                Text(OutfitTryOnCopy.CHOICE_OWN_PHOTO, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

/** Same loading view as the single-piece fitting: spinner and the 1–2 minute notice. */
@Composable
private fun ProcessingView() {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        CircularProgressIndicator(modifier = Modifier.size(32.dp), strokeWidth = 3.dp, color = WearonColors.Primary)
        Spacer(Modifier.height(16.dp))
        Text(OutfitTryOnCopy.PROCESSING, fontSize = 13.sp, color = WearonColors.SubText, textAlign = TextAlign.Center)
    }
}

@Composable
private fun ResultView(
    state: OutfitTryOnState,
    onToggleStyle: (StyleOption) -> Unit,
    styleText: StyleTextInput,
    onRestyle: () -> Unit,
    onRetry: () -> Unit,
    onOwnPhoto: () -> Unit,
    onBuyLink: () -> Unit,
    onShare: () -> Unit
) {
    val result = state.result ?: return
    val mode = state.resultMode ?: TryOnMode.PHOTO
    val remaining = state.remainingFor(mode)
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 20.dp, end = 20.dp, bottom = 32.dp)
    ) {
        Text(OutfitTryOnCopy.RESULT_TITLE, fontSize = 22.sp, fontWeight = FontWeight.Bold, color = WearonColors.Ink)
        Spacer(Modifier.height(16.dp))
        AsyncImage(
            model = result.resultImageUrl,
            contentDescription = "가상 피팅 결과",
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxWidth().clip(WearonShapes.Card).background(WearonColors.Beige)
        )
        Spacer(Modifier.height(16.dp))
        Text(OutfitTryOnCopy.RESULT_WORN, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = WearonColors.Ink)
        Spacer(Modifier.height(8.dp))
        OutfitNameChips(state.resultPieces, candidateKey = OutfitSelection.CANDIDATE_KEY)
        if (state.showBuyLink) {
            TextButton(onClick = onBuyLink, modifier = Modifier.heightIn(min = 44.dp), contentPadding = PaddingValues(0.dp)) {
                Text(OutfitTryOnCopy.BUY_LINK, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = WearonColors.CandidatePink)
            }
        }
        Spacer(Modifier.height(12.dp))
        Text(
            if (mode == TryOnMode.AVATAR) OutfitTryOnCopy.AVATAR_RESULT_NOTICE else OutfitTryOnCopy.RESULT_NOTICE,
            fontSize = 12.sp,
            lineHeight = 18.sp,
            color = WearonColors.SubText
        )
        // FR-50: change how the outfit is worn and make it again (disabled until an option changes)
        Spacer(Modifier.height(20.dp))
        WearStyleSection(
            style = state.style,
            enabledGroups = state.enabledStyleGroups,
            onToggle = onToggleStyle,
            styleText = styleText
        )
        Spacer(Modifier.height(12.dp))
        GradientButton(onClick = onRestyle, enabled = state.canRestyle, modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Text(OutfitTryOnCopy.RESTYLE, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        }
        remaining?.let {
            Spacer(Modifier.height(6.dp))
            Text(
                FittingCopy.remainingLabel(it),
                fontSize = 12.sp,
                color = WearonColors.SubText,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Spacer(Modifier.height(20.dp))
        ResultButtons(
            retryLabel = OutfitTryOnCopy.retryLabel(remaining),
            retryEnabled = remaining != 0,
            onRetry = onRetry,
            onShare = onShare
        )
        if (mode == TryOnMode.AVATAR) {
            Spacer(Modifier.height(4.dp))
            TextButton(onClick = onOwnPhoto, modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp)) {
                Text(OutfitTryOnCopy.RESULT_OWN_PHOTO, fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = WearonColors.Ink)
            }
            remaining?.let {
                Text(
                    OutfitTryOnCopy.avatarWeeklyLine(it),
                    fontSize = 12.sp,
                    color = WearonColors.SubText,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

/**
 * "다시 만들기 · N회" and "공유 카드로" side by side; when a label does not fit its half on one line (large font
 * settings, narrow screens) the buttons stack instead of shrinking or cutting the text.
 */
@Composable
private fun ResultButtons(retryLabel: String, retryEnabled: Boolean, onRetry: () -> Unit, onShare: () -> Unit) {
    val labelStyle = TextStyle(fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
    val measurer = rememberTextMeasurer()
    val density = LocalDensity.current
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        val sideBySide = with(density) {
            val widest = listOf(retryLabel, OutfitTryOnCopy.RESULT_SHARE)
                .maxOf { measurer.measure(it, labelStyle, maxLines = 1).size.width }
            ResultButtonLayout.fitsSideBySide(
                labelWidthPx = widest,
                rowWidthPx = constraints.maxWidth,
                gapPx = RESULT_BUTTON_GAP.roundToPx(),
                paddingPx = (RESULT_BUTTON_PADDING * 2).roundToPx()
            )
        }
        val retry: @Composable (Modifier) -> Unit = { modifier ->
            OutlinedButton(
                onClick = onRetry,
                enabled = retryEnabled,
                modifier = modifier.heightIn(min = 52.dp),
                shape = WearonShapes.Card,
                border = BorderStroke(1.dp, WearonColors.Ink),
                contentPadding = PaddingValues(horizontal = RESULT_BUTTON_PADDING, vertical = 8.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = WearonColors.Ink)
            ) {
                Text(retryLabel, style = labelStyle, maxLines = 1, softWrap = false)
            }
        }
        val share: @Composable (Modifier) -> Unit = { modifier ->
            GradientButton(
                onClick = onShare,
                modifier = modifier.heightIn(min = 52.dp),
                contentPadding = PaddingValues(horizontal = RESULT_BUTTON_PADDING, vertical = 8.dp)
            ) {
                Text(OutfitTryOnCopy.RESULT_SHARE, style = labelStyle, maxLines = 1, softWrap = false)
            }
        }
        if (sideBySide) {
            Row(horizontalArrangement = Arrangement.spacedBy(RESULT_BUTTON_GAP)) {
                retry(Modifier.weight(1f))
                share(Modifier.weight(1f))
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(RESULT_BUTTON_GAP)) {
                retry(Modifier.fillMaxWidth())
                share(Modifier.fillMaxWidth())
            }
        }
    }
}

private val RESULT_BUTTON_GAP = 10.dp
private val RESULT_BUTTON_PADDING = 16.dp
