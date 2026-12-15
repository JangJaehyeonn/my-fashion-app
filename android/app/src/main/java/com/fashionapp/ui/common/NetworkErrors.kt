package com.fashionapp.ui.common

import com.fashionapp.data.api.serverError
import retrofit2.HttpException
import java.io.IOException

/**
 * FR-39: one wording for "the server or the connection is down" across the tabs.
 * A lost connection or a timeout asks to check the internet, a 5xx says the server is unstable,
 * and anything else keeps the server's own message (401, 429, ...) or the screen's [fallback].
 */
object NetworkErrors {

    const val MSG_NETWORK = "인터넷 연결을 확인하고 다시 시도해 주세요."
    const val MSG_SERVER = "서버가 잠시 불안정해요. 잠시 후 다시 시도해 주세요."

    /** Maps a failure to a message; [fallback] covers anything without its own message. */
    fun messageOf(e: Throwable, fallback: String): String =
        connectionMessage(e) ?: e.serverError()?.message?.takeIf { it.isNotBlank() } ?: fallback

    /**
     * The connection or server wording only, without reading the error body (it can be read once,
     * so callers that read it themselves use this). Null for anything else.
     */
    fun connectionMessage(e: Throwable): String? = when {
        // SocketTimeoutException and other timeouts are IOExceptions too
        e is IOException -> MSG_NETWORK
        isServerError(e) -> MSG_SERVER
        else -> null
    }

    /** True for an HTTP 5xx answer. */
    fun isServerError(e: Throwable): Boolean = (e as? HttpException)?.code() in SERVER_ERRORS

    private val SERVER_ERRORS = 500..599
}
