package com.fashionapp.ui.avatar

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import com.fashionapp.data.model.AvatarAgeGroup
import com.fashionapp.data.model.AvatarBelly
import com.fashionapp.data.model.AvatarFaceMood
import com.fashionapp.data.model.AvatarGender
import com.fashionapp.data.model.AvatarHair
import com.fashionapp.data.model.AvatarShoulder
import com.fashionapp.data.model.AvatarSkinTone
import com.fashionapp.ui.common.GradientButton
import com.fashionapp.ui.theme.WearonBrushes
import com.fashionapp.ui.theme.WearonColors
import com.fashionapp.ui.theme.WearonShapes

private val Chip = RoundedCornerShape(4.dp)

/** FR-46 내 아바타 만들기 (ui-spec): 1 체형 → 2 꾸미기 → 3 후보 고르기. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AvatarBuilderScreen(
    onBack: () -> Unit,
    onDone: () -> Unit,
    viewModel: AvatarBuilderViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val message by viewModel.message.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(message) {
        message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessage()
        }
    }
    BackHandler { if (!viewModel.back()) onBack() }

    Scaffold(
        containerColor = WearonColors.Ivory,
        topBar = {
            TopAppBar(
                title = { Text(AvatarBuilderViewModel.TITLE, fontSize = 17.sp, fontWeight = FontWeight.Black) },
                navigationIcon = {
                    IconButton(onClick = { if (!viewModel.back()) onBack() }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로가기")
                    }
                },
                actions = {
                    Text(
                        AvatarBuilderViewModel.progressLabel(state.step),
                        fontSize = 13.sp, color = WearonColors.SubText, modifier = Modifier.padding(end = 16.dp)
                    )
                },
                windowInsets = WindowInsets(0),
                colors = TopAppBarDefaults.topAppBarColors(containerColor = WearonColors.Ivory)
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            StepBar(state.step)
            when {
                state.isLoading -> CenterProgress(null)
                state.isGenerating -> CenterProgress(AvatarBuilderViewModel.GENERATING)
                else -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(20.dp)
                ) {
                    when (state.step) {
                        AvatarStep.BODY -> BodyStep(state, viewModel)
                        AvatarStep.STYLE -> StyleStep(state, viewModel)
                        AvatarStep.PICK -> PickStep(state, viewModel, onDone)
                    }
                }
            }
        }
    }
}

@Composable
private fun StepBar(step: AvatarStep) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        repeat(AvatarBuilderViewModel.STEP_COUNT) { i ->
            val done = i < step.number
            Box(
                Modifier.weight(1f).height(4.dp).clip(Chip)
                    .background(if (done) WearonColors.Primary else WearonColors.Line)
            )
        }
    }
}

@Composable
private fun CenterProgress(text: String?) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            CircularProgressIndicator(color = WearonColors.Primary, strokeWidth = 2.dp)
            text?.let {
                Spacer(Modifier.height(16.dp))
                Text(it, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = WearonColors.Ink)
            }
        }
    }
}

@Composable
private fun SectionTitle(text: String) {
    Text(text, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = WearonColors.Ink)
}

@Composable
private fun SelectChip(label: String, selected: Boolean, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(
        modifier = modifier
            .heightIn(min = 44.dp)
            .clip(Chip)
            .background(if (selected) WearonColors.Ink else WearonColors.White)
            .border(1.dp, if (selected) WearonColors.Ink else WearonColors.Line, Chip)
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp),
        contentAlignment = Alignment.Center
    ) {
        Text(label, fontSize = 14.sp, color = if (selected) WearonColors.White else WearonColors.Ink)
    }
}

@Composable
private fun <T> ChipRow(options: List<T>, selected: T?, label: (T) -> String, onSelect: (T) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        options.forEach { option ->
            SelectChip(label(option), option == selected, Modifier.weight(1f)) { onSelect(option) }
        }
    }
}

@Composable
private fun NumberSlider(
    title: String, value: Int, unit: String, range: IntRange, onChange: (Int) -> Unit
) {
    Column {
        Row(verticalAlignment = Alignment.Bottom) {
            Text(title, fontSize = 14.sp, fontWeight = FontWeight.Bold, color = WearonColors.Ink, modifier = Modifier.weight(1f))
            Text("$value", fontSize = 28.sp, fontWeight = FontWeight.Black, color = WearonColors.Ink)
            Text(unit, fontSize = 14.sp, color = WearonColors.SubText, modifier = Modifier.padding(start = 2.dp, bottom = 4.dp))
        }
        Slider(
            value = value.toFloat(),
            onValueChange = { onChange(Math.round(it)) },
            valueRange = range.first.toFloat()..range.last.toFloat(),
            colors = SliderDefaults.colors(
                thumbColor = WearonColors.Primary, activeTrackColor = WearonColors.Primary,
                inactiveTrackColor = WearonColors.Line
            ),
            modifier = Modifier.semantics { contentDescription = "$title $value$unit" }
        )
    }
}

@Composable
private fun ColumnScope.BodyStep(state: AvatarBuilderState, vm: AvatarBuilderViewModel) {
    val form = state.form
    SectionTitle("성별")
    ChipRow(AvatarGender.entries, form.gender, { it.label }, vm::setGender)
    SectionTitle("나이대")
    ChipRow(AvatarAgeGroup.entries, form.ageGroup, { it.label }, vm::setAgeGroup)
    NumberSlider("키", form.heightCm, "cm", AvatarForm.MIN_HEIGHT..AvatarForm.MAX_HEIGHT, vm::setHeight)
    NumberSlider("몸무게", form.weightKg, "kg", AvatarForm.MIN_WEIGHT..AvatarForm.MAX_WEIGHT, vm::setWeight)

    Column(
        Modifier.fillMaxWidth().clip(WearonShapes.Card).background(WearonColors.Beige).padding(16.dp)
    ) {
        Text(AvatarBuilderViewModel.PREVIEW_TITLE, fontSize = 12.sp, color = WearonColors.SubText)
        Spacer(Modifier.height(4.dp))
        Text(form.bodyDescription, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = WearonColors.Ink)
        Spacer(Modifier.height(4.dp))
        Text(AvatarBuilderViewModel.PREVIEW_NOTE, fontSize = 12.sp, color = WearonColors.SubText)
    }

    SectionTitle("조금 더 맞추기 (선택)")
    Text("어깨", fontSize = 13.sp, color = WearonColors.SubText)
    ChipRow(AvatarShoulder.entries, form.shoulder, { it.label }, vm::setShoulder)
    Text("배", fontSize = 13.sp, color = WearonColors.SubText)
    ChipRow(AvatarBelly.entries, form.belly, { it.label }, vm::setBelly)

    Text(AvatarBuilderViewModel.BODY_PRIVACY, fontSize = 12.sp, lineHeight = 18.sp, color = WearonColors.SubText)
    GradientButton(
        onClick = vm::next,
        enabled = form.bodyComplete,
        modifier = Modifier.fillMaxWidth().height(52.dp)
    ) { Text(AvatarBuilderViewModel.NEXT, fontSize = 16.sp, fontWeight = FontWeight.Bold) }
}

@Composable
private fun ColumnScope.StyleStep(state: AvatarBuilderState, vm: AvatarBuilderViewModel) {
    val form = state.form
    Box(
        Modifier.fillMaxWidth().height(160.dp).clip(WearonShapes.Card).background(WearonBrushes.Weather)
    ) {
        Text(
            "대략적인 미리보기", fontSize = 11.sp, color = WearonColors.SubText,
            modifier = Modifier.align(Alignment.TopEnd).padding(10.dp)
        )
        Column(Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(form.bodyDescription, fontSize = 15.sp, fontWeight = FontWeight.Bold, color = WearonColors.Ink)
            Text(
                "${form.hair.label} · ${form.faceMood.label} 얼굴 · ${form.skinTone.label}",
                fontSize = 13.sp, color = WearonColors.SubText
            )
        }
    }

    SectionTitle("헤어")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        AvatarHair.entries.forEach { hair ->
            val selected = hair == form.hair
            Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.width(60.dp)) {
                Box(
                    Modifier.size(56.dp).clip(WearonShapes.Card).background(WearonColors.White)
                        .border(if (selected) 2.dp else 1.dp, if (selected) WearonColors.Primary else WearonColors.Line, WearonShapes.Card)
                        .clickable { vm.setHair(hair) }
                        .semantics { contentDescription = hair.label },
                    contentAlignment = Alignment.Center
                ) {
                    Text(hair.label.take(1), fontSize = 18.sp, fontWeight = FontWeight.Bold, color = WearonColors.Ink)
                }
                Spacer(Modifier.height(4.dp))
                Text(hair.label, fontSize = 11.sp, color = WearonColors.SubText, textAlign = TextAlign.Center)
            }
        }
    }

    SectionTitle("얼굴 분위기")
    ChipRow(AvatarFaceMood.entries, form.faceMood, { it.label }, vm::setFaceMood)

    SectionTitle("피부톤")
    Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
        AvatarSkinTone.entries.forEach { tone ->
            val selected = tone == form.skinTone
            Box(
                Modifier.size(44.dp).clip(CircleShape).background(skinColor(tone))
                    .border(if (selected) 3.dp else 1.dp, if (selected) WearonColors.Primary else WearonColors.Line, CircleShape)
                    .clickable { vm.setSkinTone(tone) }
                    .semantics { contentDescription = tone.label }
            )
        }
    }

    Spacer(Modifier.height(4.dp))
    GradientButton(
        onClick = vm::create,
        enabled = state.canCreate,
        modifier = Modifier.fillMaxWidth().height(52.dp)
    ) { Text(AvatarBuilderViewModel.createLabel(state.remainingThisWeek), fontSize = 16.sp, fontWeight = FontWeight.Bold) }
    if (state.remainingThisWeek == 0) {
        Text(
            AvatarBuilderViewModel.LIMIT_NOTICE, fontSize = 12.sp, color = WearonColors.SubText,
            modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
        )
    }
}

private fun skinColor(tone: AvatarSkinTone): Color = when (tone) {
    AvatarSkinTone.LIGHT -> WearonColors.SkinLight
    AvatarSkinTone.MEDIUM -> WearonColors.SkinMedium
    AvatarSkinTone.DEEP -> WearonColors.SkinDeep
}

@Composable
private fun ColumnScope.PickStep(state: AvatarBuilderState, vm: AvatarBuilderViewModel, onDone: () -> Unit) {
    Text(AvatarBuilderViewModel.PICK_GUIDE, fontSize = 14.sp, lineHeight = 20.sp, color = WearonColors.Ink)
    state.serverBodyDescription?.let {
        Text(it, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = WearonColors.SubText)
    }
    state.chosen?.let { chosen ->
        Box(Modifier.fillMaxWidth().aspectRatio(4f / 5f)) {
            AsyncImage(
                model = chosen.imageUrl,
                contentDescription = "고른 아바타 후보",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize().clip(WearonShapes.Card).background(WearonColors.Beige)
                    .border(2.dp, WearonColors.Primary, WearonShapes.Card)
            )
            Text(
                "선택", fontSize = 12.sp, fontWeight = FontWeight.Bold, color = WearonColors.White,
                modifier = Modifier.align(Alignment.TopStart).padding(10.dp).clip(Chip)
                    .background(WearonColors.Primary).padding(horizontal = 8.dp, vertical = 3.dp)
            )
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        state.candidates.forEachIndexed { index, candidate ->
            if (index != state.chosenIndex) {
                AsyncImage(
                    model = candidate.imageUrl,
                    contentDescription = "아바타 후보 ${index + 1}",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.weight(1f).aspectRatio(4f / 5f).clip(WearonShapes.Image)
                        .background(WearonColors.Beige).border(1.dp, WearonColors.Line, WearonShapes.Image)
                        .clickable { vm.choose(index) }
                )
            }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedButton(
            onClick = vm::create,
            enabled = state.canCreate,
            shape = WearonShapes.Pill,
            modifier = Modifier.weight(1f).height(52.dp)
        ) { Text(AvatarBuilderViewModel.redrawLabel(state.remainingThisWeek), fontSize = 14.sp, color = WearonColors.Ink) }
        GradientButton(
            onClick = { vm.confirm(onDone) },
            enabled = state.chosen != null && !state.isSaving,
            modifier = Modifier.weight(1f).height(52.dp)
        ) { Text(AvatarBuilderViewModel.CONFIRM, fontSize = 14.sp, fontWeight = FontWeight.Bold) }
    }
    if (state.remainingThisWeek == 0) {
        Text(
            AvatarBuilderViewModel.LIMIT_NOTICE, fontSize = 12.sp, color = WearonColors.SubText,
            modifier = Modifier.fillMaxWidth(), textAlign = TextAlign.Center
        )
    }
}
