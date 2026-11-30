package com.fashionapp.ui.mypage

/** FR-20 (ui-spec 마이 > 프로필): login method shown under the nickname instead of the email or login id. */
object LoginMethodLabel {
    const val LOCAL = "아이디 로그인"
    const val GOOGLE = "Google"
    const val KAKAO = "Kakao"

    /** Maps the server `provider` value (local / google / kakao) to the profile text. Unknown → empty. */
    fun of(provider: String?): String = when (provider?.trim()?.lowercase()) {
        "local" -> LOCAL
        "google" -> GOOGLE
        "kakao" -> KAKAO
        else -> ""
    }
}
