package com.fashionapp.ui.avatar

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import coil.compose.AsyncImage
import com.fashionapp.ui.common.GradientButton
import com.fashionapp.ui.theme.WearonColors

private val AvatarShape = RoundedCornerShape(18.dp)

/** FR-46 내 아바타 화면: image, body sentence, '체형·얼굴 바꾸기', '아바타 지우기'. Without an avatar it opens the builder. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MyAvatarScreen(
    onBack: () -> Unit,
    onBuild: () -> Unit,
    viewModel: MyAvatarViewModel = hiltViewModel()
) {
    val state by viewModel.state.collectAsState()
    val message by viewModel.message.collectAsState()
    val snackbarHostState = remember { SnackbarHostState() }
    var confirmDelete by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) { viewModel.load() }
    LaunchedEffect(message) {
        message?.let {
            snackbarHostState.showSnackbar(it)
            viewModel.clearMessage()
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            text = { Text(MyAvatarViewModel.DELETE_CONFIRM, fontSize = 15.sp, color = WearonColors.Ink) },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    viewModel.delete(onBack)
                }) { Text("지우기", color = WearonColors.Error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) { Text("취소", color = WearonColors.Ink) }
            },
            containerColor = WearonColors.White
        )
    }

    Scaffold(
        containerColor = WearonColors.Ivory,
        topBar = {
            TopAppBar(
                title = { Text(MyAvatarViewModel.SCREEN_TITLE, fontSize = 17.sp, fontWeight = FontWeight.Black) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "뒤로가기")
                    }
                },
                windowInsets = WindowInsets(0),
                colors = TopAppBarDefaults.topAppBarColors(containerColor = WearonColors.Ivory)
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (val s = state) {
                MyAvatarState.Deleted -> Unit
                MyAvatarState.Loading -> CircularProgressIndicator(
                    color = WearonColors.Primary, strokeWidth = 2.dp, modifier = Modifier.align(Alignment.Center)
                )
                MyAvatarState.None -> LaunchedEffect(Unit) { onBuild() }
                MyAvatarState.Failed -> Column(
                    Modifier.align(Alignment.Center), horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Text("아바타를 불러오지 못했어요.", fontSize = 14.sp, color = WearonColors.SubText)
                    TextButton(onClick = viewModel::load) { Text("다시 시도", color = WearonColors.Accent) }
                }
                is MyAvatarState.Ready -> Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .verticalScroll(rememberScrollState())
                        .padding(start = 20.dp, end = 20.dp, top = 8.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    AsyncImage(
                        model = s.avatar.imageUrl,
                        contentDescription = "내 아바타",
                        contentScale = ContentScale.Crop,
                        modifier = Modifier.fillMaxWidth().aspectRatio(4f / 5f).clip(AvatarShape)
                            .background(WearonColors.Beige)
                    )
                    s.avatar.bodyDescription?.let {
                        Text(it, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = WearonColors.Ink)
                    }
                    GradientButton(onClick = onBuild, modifier = Modifier.fillMaxWidth().height(52.dp)) {
                        Text(MyAvatarViewModel.CHANGE, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                    }
                    TextButton(onClick = { confirmDelete = true }, modifier = Modifier.heightIn(min = 44.dp)) {
                        Text(MyAvatarViewModel.DELETE, fontSize = 13.sp, color = WearonColors.SubText)
                    }
                }
            }
        }
    }
}
