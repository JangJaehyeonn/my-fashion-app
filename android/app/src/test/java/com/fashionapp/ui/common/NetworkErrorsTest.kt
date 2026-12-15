package com.fashionapp.ui.common

import com.fashionapp.ui.purchase.PurchaseErrors
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException
import java.net.ConnectException
import java.net.SocketTimeoutException
import java.net.UnknownHostException

/** FR-39 (#173): connection, server and other failures get their own wording. */
class NetworkErrorsTest {

    private val fallback = "옷장을 불러오지 못했어요"

    @Test
    fun `a lost connection or a timeout asks to check the internet`() {
        listOf(
            IOException("closed"),
            ConnectException("refused"),
            UnknownHostException("offline"),
            SocketTimeoutException("timeout")
        ).forEach { e ->
            assertEquals(e.toString(), "인터넷 연결을 확인하고 다시 시도해 주세요.", NetworkErrors.messageOf(e, fallback))
        }
    }

    @Test
    fun `a 5xx answer says the server is unstable`() {
        listOf(500, 502, 503, 504).forEach { status ->
            assertEquals(
                "$status",
                "서버가 잠시 불안정해요. 잠시 후 다시 시도해 주세요.",
                NetworkErrors.messageOf(httpError(status, "내부 오류"), fallback)
            )
        }
    }

    @Test
    fun `other server answers keep the server message`() {
        assertEquals("다시 로그인해 주세요", NetworkErrors.messageOf(httpError(401, "다시 로그인해 주세요"), fallback))
        assertEquals("요청이 너무 많아요", NetworkErrors.messageOf(httpError(429, "요청이 너무 많아요"), fallback))
    }

    @Test
    fun `anything without its own message keeps the screen's wording`() {
        assertEquals(fallback, NetworkErrors.messageOf(RuntimeException("boom"), fallback))
        assertEquals(fallback, NetworkErrors.messageOf(httpError(404, null), fallback))
        assertEquals(fallback, NetworkErrors.messageOf(httpError(400, " "), fallback))
    }

    @Test
    fun `the connection wording alone does not read the body`() {
        assertEquals(NetworkErrors.MSG_NETWORK, NetworkErrors.connectionMessage(SocketTimeoutException("timeout")))
        assertEquals(NetworkErrors.MSG_SERVER, NetworkErrors.connectionMessage(httpError(500, "x")))
        assertNull(NetworkErrors.connectionMessage(httpError(429, "x")))
        assertNull(NetworkErrors.connectionMessage(RuntimeException("boom")))
    }

    @Test
    fun `the purchase check shares the connection line and maps other 5xx to the server line`() {
        assertEquals(NetworkErrors.MSG_NETWORK, PurchaseErrors.MSG_NETWORK)
        assertEquals(NetworkErrors.MSG_NETWORK, PurchaseErrors.messageOf(UnknownHostException("offline"), "x"))
        assertEquals(NetworkErrors.MSG_SERVER, PurchaseErrors.messageOf(httpError(500, "내부 오류"), "x"))
        assertEquals(NetworkErrors.MSG_SERVER, PurchaseErrors.messageOf(httpError(502, null), "x"))
        // Its own wordings stay
        assertEquals(PurchaseErrors.MSG_UNAVAILABLE, PurchaseErrors.messageOf(httpError(503, null), "x"))
        assertEquals(PurchaseErrors.MSG_TIMEOUT, PurchaseErrors.messageOf(httpError(504, null), "x"))
    }

    private fun httpError(status: Int, message: String?): HttpException {
        val messageJson = message?.let { ",\"message\":\"$it\"" }.orEmpty()
        val body = "{\"success\":false$messageJson}".toResponseBody("application/json".toMediaType())
        return HttpException(Response.error<Any>(status, body))
    }
}
