package com.fashionapp.ui.fitting

/** FR-37: user-facing virtual fitting texts (transfer notice, consent, weekly limit) and start-button rule. */
object FittingCopy {

    const val MSG_WEEKLY_LIMIT = "이번 주 가상 피팅을 다 썼어요. 다음 주 월요일에 다시 쓸 수 있어요."

    /** Always-visible notice under the start button. */
    const val TRANSFER_NOTICE =
        "전신 사진과 옷 사진은 합성을 위해 Google(Gemini API, 미국)로 전송돼요. " +
            "유료 API라 Google은 보낸 사진을 모델 학습에 쓰지 않고, Wearon은 원본 전신 사진을 저장하지 않아요. " +
            "마이 탭에서 동의를 철회할 수 있어요."

    const val CONSENT_TITLE = "사진 전송 동의"

    /** First-use (and re-consent) dialog body. */
    const val CONSENT_BODY =
        "가상 피팅은 전신 사진과 옷 사진을 Google(Gemini API, 미국)로 보내 합성해요.\n\n" +
            "• 유료 API라 Google은 보낸 사진을 모델 학습에 쓰지 않아요.\n" +
            "• Wearon은 원본 전신 사진을 저장하지 않고 합성 결과만 저장해요.\n" +
            "• 보낸 사진의 보관은 Google 정책을 따라요.\n" +
            "• 동의하지 않으면 가상 피팅만 쓸 수 없고 다른 기능은 그대로 쓸 수 있어요.\n" +
            "• 마이 탭에서 언제든 동의를 철회할 수 있어요."

    /** My tab consent item. */
    const val REVOKE_MENU_LABEL = "가상 피팅 사진 전송 동의 철회"
    const val REVOKE_MENU_DESCRIPTION = "Google(Gemini API, 미국)로 사진 전송"
    const val REVOKE_BODY =
        "철회하면 가상 피팅을 쓸 때 다시 동의해야 해요. 이미 Google(Gemini API, 미국)로 보낸 사진에는 영향이 없어요."

    // FR-49 fitting screen buttons
    const val KIND_LABEL = "이 옷은"
    const val WEAR_WITH_MINE = "내 옷이랑 같이 입혀보기"
    const val SINGLE_PIECE = "내 사진에 이 옷만 입혀보기"

    fun remainingLabel(remaining: Int): String = "이번 주 남은 피팅 ${remaining}회"

    /** Start is disabled while processing, without both photos, or when no fitting is left this week (null = unknown). */
    fun canStart(isProcessing: Boolean, hasGarment: Boolean, hasPerson: Boolean, remaining: Int?): Boolean =
        !isProcessing && hasGarment && hasPerson && remaining != 0
}
