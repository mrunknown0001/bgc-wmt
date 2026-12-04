package com.wmt.app.data.remote.api

import com.squareup.moshi.Moshi
import com.wmt.app.data.remote.AttachmentPartFactory
import com.wmt.app.data.remote.dto.ImCreateConversationRequest
import com.wmt.app.data.remote.dto.ImReactionRequest
import com.wmt.app.data.remote.dto.ImReceiptRequest
import kotlinx.coroutines.test.runTest
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import retrofit2.Retrofit
import retrofit2.converter.moshi.MoshiConverterFactory

/**
 * The requests [ImApi] actually sends: verb, path, query and the body keys the server
 * reads. Built with validateEagerly, so a bad annotation fails here, not on a device.
 */
class ImApiContractTest {

    private val sent = mutableListOf<Request>()
    private lateinit var api: ImApi

    @Before
    fun setUp() {
        val recorder = Interceptor { chain ->
            val request = chain.request()
            sent += request
            Response.Builder()
                .request(request)
                .protocol(Protocol.HTTP_1_1)
                .code(200)
                .message("OK")
                .body("{}".toResponseBody("application/json".toMediaType()))
                .build()
        }
        api = Retrofit.Builder()
            .baseUrl(BASE)
            .client(OkHttpClient.Builder().addInterceptor(recorder).build())
            .addConverterFactory(MoshiConverterFactory.create(Moshi.Builder().build()))
            .validateEagerly(true)
            .build()
            .create(ImApi::class.java)
    }

    private val last: Request get() = sent.last()

    private fun assertSent(method: String, pathAndQuery: String) {
        assertEquals(method, last.method)
        assertEquals(BASE.dropLast(1) + pathAndQuery, last.url.toString())
    }

    private fun lastBodyText(): String {
        val buffer = Buffer()
        last.body?.writeTo(buffer)
        return buffer.readUtf8()
    }

    @Test
    fun `me and the conversation list`() = runTest {
        api.me()
        assertSent("GET", "/api/im/me")

        api.conversations()
        assertSent("GET", "/api/im/conversations")

        api.conversations(cursor = "eyJpZCI6MX0")
        assertSent("GET", "/api/im/conversations?cursor=eyJpZCI6MX0")
    }

    @Test
    fun `history asks in one direction at a time`() = runTest {
        api.messages(14, before = 800, limit = 30)
        assertSent("GET", "/api/im/conversations/14/messages?before=800&limit=30")

        api.messages(14, after = 812)
        assertSent("GET", "/api/im/conversations/14/messages?after=812")
    }

    @Test
    fun `starting a direct conversation sends only the person`() = runTest {
        api.createConversation(ImCreateConversationRequest(type = "direct", userId = 7))

        assertSent("POST", "/api/im/conversations")
        assertEquals("""{"type":"direct","user_id":7}""", lastBodyText())
    }

    @Test
    fun `a send is multipart with the client uuid, the body and the files`() = runTest {
        api.sendMessage(
            conversationId = 14,
            clientUuid = AttachmentPartFactory.textPart("6f1c"),
            body = AttachmentPartFactory.textPart("Hello"),
            attachments = emptyList(),
            replyToId = AttachmentPartFactory.textPart("805"),
        )

        assertSent("POST", "/api/im/conversations/14/messages")
        val body = lastBodyText()
        assertTrue(body.contains("""name="client_uuid""""))
        assertTrue(body.contains("""name="body""""))
        assertTrue(body.contains("""name="reply_to_id""""))
    }

    @Test
    fun `read with no id leaves message_id out`() = runTest {
        api.read(14, ImReceiptRequest())
        assertSent("POST", "/api/im/conversations/14/read")
        assertEquals("{}", lastBodyText())

        api.delivered(14, ImReceiptRequest(812))
        assertSent("POST", "/api/im/conversations/14/delivered")
        assertEquals("""{"message_id":812}""", lastBodyText())
    }

    @Test
    fun `a reaction is set and taken back on the message`() = runTest {
        api.setReaction(812, ImReactionRequest("❤️"))
        assertSent("PUT", "/api/im/messages/812/reaction")
        assertEquals("""{"emoji":"❤️"}""", lastBodyText())

        api.clearReaction(812)
        assertSent("DELETE", "/api/im/messages/812/reaction")
    }

    @Test
    fun `membership paths`() = runTest {
        api.removeMember(20, 9)
        assertSent("DELETE", "/api/im/conversations/20/members/9")

        api.leave(20)
        assertSent("POST", "/api/im/conversations/20/leave")

        api.removeGroupAvatar(20)
        assertSent("DELETE", "/api/im/conversations/20/avatar")
    }

    private companion object {
        const val BASE = "https://wmt.test/"
    }
}
