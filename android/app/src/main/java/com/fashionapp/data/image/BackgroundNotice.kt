package com.fashionapp.data.image

/** FR-39: the one-time notice after a registration in which some photos went up without background removal. */
object BackgroundNotice {
    const val SINGLE = "배경을 지우지 못해 원본 사진으로 등록했어요"
    private const val MULTIPLE = "%d벌은 원본 사진으로 등록했어요"

    /**
     * [registered] pieces were registered in this run and [originals] of them kept the original photo because
     * background removal failed. Null when nothing needs to be said.
     */
    fun message(registered: Int, originals: Int): String? = when {
        originals <= 0 || registered <= 0 -> null
        registered == 1 -> SINGLE
        else -> MULTIPLE.format(originals)
    }

    /** Appends the notice to the registration result message, if there is one. */
    fun append(result: String?, registered: Int, originals: Int): String? {
        val notice = message(registered, originals) ?: return result
        return if (result.isNullOrBlank()) notice else "${result.trimEnd('.')}. $notice"
    }
}
