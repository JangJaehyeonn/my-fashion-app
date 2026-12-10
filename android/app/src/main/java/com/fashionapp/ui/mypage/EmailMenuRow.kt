package com.fashionapp.ui.mypage

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.fashionapp.data.model.UserProfile
import com.fashionapp.ui.theme.WearonColors

/** FR-38 My tab row texts (ui-spec 마이 탭 설정 목록). */
object EmailMenuLabel {
    const val REGISTER = "이메일 등록"
    const val CHANGE = "이메일 변경"
    const val NOT_REGISTERED = "미등록"

    fun hasEmail(profile: UserProfile?): Boolean = profile?.emailVerifiedAt != null && !profile.email.isNullOrBlank()

    fun label(profile: UserProfile?): String = if (hasEmail(profile)) CHANGE else REGISTER

    /** The part before '@' of the registered email, or '미등록'. */
    fun value(profile: UserProfile?): String =
        if (hasEmail(profile)) profile!!.email!!.substringBefore('@') else NOT_REGISTERED
}

/** Id accounts only: label left, registered email prefix (or '미등록') right, then ›. */
@Composable
fun EmailMenuRow(profile: UserProfile?, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 15.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(EmailMenuLabel.label(profile), fontSize = 14.sp, color = WearonColors.Ink, modifier = Modifier.weight(1f))
        Text(
            EmailMenuLabel.value(profile),
            fontSize = 13.sp,
            color = WearonColors.SubText,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(start = 8.dp).weight(1f, fill = false)
        )
        Icon(Icons.Default.ChevronRight, contentDescription = null, tint = WearonColors.BeigeDeep, modifier = Modifier.size(20.dp))
    }
}
