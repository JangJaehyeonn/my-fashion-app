package com.fashionapp.ui.account

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import com.fashionapp.ui.theme.WearonColors
import com.fashionapp.ui.theme.WearonShapes

/** FR-38: once after login, id accounts without an email — black "이메일 등록" / text "나중에 하기". */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EmailPromptSheet(onRegister: () -> Unit, viewModel: EmailPromptViewModel = hiltViewModel()) {
    val visible by viewModel.visible.collectAsState()
    if (!visible) return
    ModalBottomSheet(onDismissRequest = viewModel::onLater, containerColor = WearonColors.White) {
        Column(
            modifier = Modifier.fillMaxWidth().padding(start = 24.dp, end = 24.dp, bottom = 24.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Text(EMAIL_PROMPT_TITLE, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = WearonColors.Ink)
            Text(EMAIL_PROMPT_BODY, fontSize = 13.sp, color = WearonColors.SubText)
            Button(
                onClick = { viewModel.onRegister(onRegister) },
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = WearonShapes.Card,
                colors = ButtonDefaults.buttonColors(containerColor = WearonColors.Ink)
            ) {
                Text(EMAIL_PROMPT_REGISTER, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
            }
            TextButton(onClick = viewModel::onLater, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                Text(EMAIL_PROMPT_LATER, fontSize = 14.sp, color = WearonColors.SubText)
            }
        }
    }
}
