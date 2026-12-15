package com.fashionapp.ui.outfittryon

import com.fashionapp.data.model.ClothesCategory

/** FR-45: user-facing texts of the outfit try-on flow (ui-spec '코디 통째로 입어보기'). */
object OutfitTryOnCopy {

    /** FR-37 weekly limit, shown as "N / 3회". */
    const val WEEKLY_LIMIT = 3

    const val ENTRY_BUTTON = "아바타에 입혀보기"
    const val PICK_FROM_CLOSET = "옷장에서 골라 입혀보기"

    const val PICK_TITLE = "입혀볼 옷 고르기"
    const val PICK_SUBTITLE = "종류마다 1벌씩, 최대 4벌까지 골라요"
    const val PICK_NOTICE = "모자·가방은 아직 못 입혀요. 옷이 많을수록 AI가 빠뜨릴 수 있어서 4벌까지만 받아요."
    const val SLOT_CHANGE = "바꾸기"
    const val SLOT_OPTIONAL = "안 골라도 돼요"
    const val SLOT_REMOVE = "이 종류는 빼기"
    const val SLOT_EMPTY_CLOSET = "옷장에 이 종류 옷이 없어요"

    const val SOURCE_CAMERA = "카메라로 찍기"
    const val SOURCE_GALLERY = "갤러리에서 고르기"

    const val CHIP_FRONTAL = "정면"
    const val CHIP_BRIGHTNESS = "밝기"
    const val CHIP_FULL_BODY = "전신"

    const val RESULT_TITLE = "입어본 모습"
    const val RESULT_WORN = "입힌 옷"
    const val RESULT_NOTICE = "AI가 만든 이미지라 실제 핏·색과 다를 수 있어요. 빠진 옷이 있으면 다시 만들어 보세요."
    const val RESULT_SHARE = "공유 카드로"
    const val PROCESSING = "가상 피팅 생성 중입니다. 최대 1~2분 정도 걸릴 수 있어요."

    const val MSG_CAMERA_DENIED = "카메라 권한이 없어 갤러리에서 사진을 골라 주세요. 설정에서 카메라 권한을 켜면 촬영 가이드를 쓸 수 있어요."
    const val MSG_CLOSET_FAILED = "옷장을 불러오지 못했어요"
    const val MSG_FAILED = "가상 피팅에 실패했어요."
    const val MSG_CONSENT_FAILED = "동의를 저장하지 못했어요. 다시 시도해 주세요."

    // ---- FR-47 아바타로 입어보기 ----

    /** WEARON_VTON_AVATAR_WEEKLY_LIMIT default, shown as "N / 20회". */
    const val AVATAR_WEEKLY_LIMIT = 20

    const val CHOICE_TITLE = "누구에게 입혀 볼까요?"
    const val CHOICE_BODY = "Wearon은 내 체형을 닮은 아바타에 입혀 봐요. 한 번 만들어 두면 계속 써요."
    const val CHOICE_MAKE_AVATAR = "아바타 만들기"
    const val CHOICE_OWN_PHOTO = "내 사진으로"
    const val RESULT_OWN_PHOTO = "내 사진으로 입어보기"
    const val AVATAR_RESULT_NOTICE = "아바타에 입혀 본 모습이에요. 실제 핏·색과 다를 수 있어요."
    const val PHOTO_SOURCE_HINT = "거울 셀카도 돼요. 몸 전체가 나오게 찍어 주세요."

    // ---- FR-49 살까 말까 옷 섞어 입혀보기 ----

    const val CANDIDATE_TITLE = "이 옷이랑 같이 입혀보기"
    const val CANDIDATE_SUBTITLE = "고민 중인 옷에 내 옷을 맞춰 봐요"
    const val CANDIDATE_BADGE = "살까 고민 중"
    const val CANDIDATE_REMOVE = "빼기"
    const val CANDIDATE_CLEANING = "사진 다듬는 중"
    const val PREFILLED_HINT = "이 옷으로 생기는 코디로 채워 뒀어요 · 바꿀 수 있어요"
    const val BUY_LINK = "이 코디가 마음에 들면 → 살래요"

    // ---- FR-50 입는 방식 옵션 ----

    const val STYLE_TITLE = "입는 방식"
    const val RESTYLE = "이 스타일로 다시 입혀보기"

    // ---- FR-51 말로 정하기 ----

    const val STYLE_TEXT_HINT = "말로 정하기 · 예: 셔츠는 넣고 소매는 걷어줘"
    const val STYLE_TEXT_APPLY = "적용"
    const val STYLE_TEXT_NOT_UNDERSTOOD = "이해하지 못했어요. 아래 칩에서 골라 주세요"
    const val STYLE_TEXT_FAILED = "지금은 말로 정할 수 없어요. 아래 칩에서 골라 주세요"
    const val STYLE_TEXT_MAX = 60

    /** Home card line under the buttons without an avatar: "이번 주 내 사진 입어보기 N / 3회 남음". */
    fun weeklyLine(remaining: Int): String = "이번 주 내 사진 입어보기 $remaining / ${WEEKLY_LIMIT}회 남음"

    /** FR-47: "이번 주 아바타 입혀보기 N / 20회 남음" (avatarRemainingThisWeek). */
    fun avatarWeeklyLine(remaining: Int): String = "이번 주 아바타 입혀보기 $remaining / ${AVATAR_WEEKLY_LIMIT}회 남음"

    /** "{N}벌 입혀보기" */
    fun startLabel(count: Int): String = "${count}벌 입혀보기"

    /** "+ {종류} 고르기" */
    fun slotPick(category: ClothesCategory): String = "+ ${category.label} 고르기"

    /** "다시 만들기 (N회 남음)"; without a known count just "다시 만들기". */
    /** One line on the result screen's outlined button (FR-45 bug fix: the longer label wrapped and was cut). */
    fun retryLabel(remaining: Int?): String = if (remaining == null) "다시 만들기" else "다시 만들기 · ${remaining}회"

    /** The start button works with one piece or more, while not processing and while fittings are left. */
    fun canStart(count: Int, isProcessing: Boolean, remaining: Int?): Boolean =
        count >= 1 && !isProcessing && remaining != 0
}
