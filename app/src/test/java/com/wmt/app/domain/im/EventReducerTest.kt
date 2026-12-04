package com.wmt.app.domain.im

import com.squareup.moshi.Moshi
import com.wmt.app.data.im.ImEventParser
import com.wmt.app.domain.im.ImFixtures.BEN
import com.wmt.app.domain.im.ImFixtures.CARA
import com.wmt.app.domain.im.ImFixtures.ME
import com.wmt.app.domain.im.ImFixtures.conversation
import com.wmt.app.domain.im.ImFixtures.me
import com.wmt.app.domain.im.ImFixtures.member
import com.wmt.app.domain.im.ImFixtures.message
import com.wmt.app.util.AppError
import com.wmt.app.util.Resource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** The socket reducer, run as a pure function on the store's state. */
class EventReducerTest {

    private val held = message(id = 100, clientUuid = "h", senderId = BEN, body = "earlier")

    private fun state(unread: Int = 0, messages: List<ImMessage> = listOf(held)) = ImStoreState(
        enabled = true,
        me = me(),
        unreadTotal = unread + 5,
        conversations = listOf(
            conversation(id = 14, unread = unread, lastMessage = held),
            conversation(id = 20, type = ConversationType.GROUP, name = "Site team", unread = 5,
                members = listOf(member(ME, "Ana Cruz"), member(BEN, "Ben Reyes"), member(CARA, "Cara Diaz"))),
        ),
        messages = mapOf(14L to ConversationMessages(messages)),
    )

    private fun reduce(state: ImStoreState, event: ImEvent, reading: Long? = null) =
        reduce(state, event, reading, now = 1_000)

    @Test
    fun `a message from someone else counts as unread and asks for delivered`() {
        val arrived = message(id = 101, clientUuid = "n", senderId = BEN, body = "new")
        val result = reduce(state(), ImEvent.MessageSent(14, arrived))

        assertEquals(listOf(100L, 101L), result.state.messages[14]?.items?.map { it.id })
        assertEquals(1, result.state.conversation(14)?.unread)
        assertEquals(6, result.state.unreadTotal)
        assertEquals(101L, result.state.conversation(14)?.lastMessage?.id)
        assertEquals(listOf(ImEffect.SendDelivered(14, 101)), result.effects)
    }

    @Test
    fun `a message where I am reading is read, not counted`() {
        val arrived = message(id = 101, clientUuid = "n", senderId = BEN)
        val result = reduce(state(), ImEvent.MessageSent(14, arrived), reading = 14)

        assertEquals(0, result.state.conversation(14)?.unread)
        assertTrue(ImEffect.MarkRead(14) in result.effects)
        assertTrue(ImEffect.SendDelivered(14, 101) in result.effects)
    }

    @Test
    fun `a system message is never unread`() {
        val notice = message(id = 101, senderId = BEN, body = "Ben added Cara", type = ImMessageType.SYSTEM)
        val result = reduce(state(), ImEvent.MessageSent(14, notice))

        assertEquals(0, result.state.conversation(14)?.unread)
        assertEquals(5, result.state.unreadTotal)
    }

    @Test
    fun `my own message from another device is not unread and merges with the pending copy`() {
        val pending = message(id = null, clientUuid = "mine", senderId = ME, localSeq = 1)
        val echo = message(id = 101, clientUuid = "mine", senderId = ME)
        val result = reduce(state(messages = listOf(held, pending)), ImEvent.MessageSent(14, echo))

        assertEquals(listOf(100L, 101L), result.state.messages[14]?.items?.map { it.id })
        assertEquals(0, result.state.conversation(14)?.unread)
        assertTrue(result.effects.isEmpty())
    }

    @Test
    fun `the same message twice counts once`() {
        val arrived = message(id = 101, clientUuid = "n", senderId = BEN)
        val once = reduce(state(), ImEvent.MessageSent(14, arrived)).state
        val twice = reduce(once, ImEvent.MessageSent(14, arrived))

        assertEquals(1, twice.state.conversation(14)?.unread)
        assertTrue(twice.effects.isEmpty())
    }

    @Test
    fun `their message clears their typing`() {
        val typing = reduce(state(), ImEvent.Typing(14, BEN, "Ben Reyes")).state
        assertEquals(listOf("Ben"), typing.typing.activeTypers(14, now = 1_000))

        val after = reduce(typing, ImEvent.MessageSent(14, message(id = 101, senderId = BEN))).state
        assertEquals(emptyList<String>(), after.typing.activeTypers(14, now = 1_000))
    }

    @Test
    fun `my own typing echo is ignored`() {
        assertTrue(reduce(state(), ImEvent.Typing(14, ME, "Ana Cruz")).state.typing.isEmpty())
    }

    @Test
    fun `a message in an unknown conversation fetches it`() {
        val result = reduce(state(), ImEvent.MessageSent(99, message(id = 5, conversationId = 99, senderId = BEN)))

        assertTrue(ImEffect.FetchConversation(99) in result.effects)
        assertNull(result.state.messages[99])
    }

    @Test
    fun `an update replaces by id`() {
        val edited = held.copy(body = "edited", edited = true)
        val result = reduce(state(), ImEvent.MessageUpdated(14, edited))

        assertEquals("edited", result.state.messages[14]?.items?.single()?.body)
        assertEquals("edited", result.state.conversation(14)?.lastMessage?.body)
    }

    @Test
    fun `a deletion empties the message and the preview`() {
        val result = reduce(state(), ImEvent.MessageDeleted(14, 100))

        val message = result.state.messages[14]?.items?.single()
        assertTrue(message?.deleted == true)
        assertNull(message?.body)
        assertTrue(result.state.conversation(14)?.lastMessage?.deleted == true)
    }

    @Test
    fun `a deletion clears the text of replies quoting it, but keeps their place`() {
        val reply = message(id = 101, senderId = ME, body = "Answer", replyTo = replyQuoteOf(held))
        val result = reduce(state(messages = listOf(held, reply)), ImEvent.MessageDeleted(14, 100))

        val quote = result.state.messages[14]?.items?.last()?.replyTo
        assertEquals(100L, quote?.id)
        assertEquals(true, quote?.deleted)
        assertNull(quote?.body)
        assertEquals("Answer", result.state.messages[14]?.items?.last()?.body)
    }

    @Test
    fun `a reaction event replaces the whole list and never counts as unread`() {
        val reacted = listOf(ImReaction("👍", 1, listOf(ImSender(BEN, "Ben Reyes", null))))
        val result = reduce(state(unread = 2), ImEvent.ReactionUpdated(14, 100, reacted))

        assertEquals(reacted, result.state.messages[14]?.items?.single()?.reactions)
        assertEquals(reacted, result.state.conversation(14)?.lastMessage?.reactions)
        assertEquals(2, result.state.conversation(14)?.unread)
        assertTrue(result.effects.isEmpty())
    }

    @Test
    fun `a receipt for me means I read it elsewhere - unread clears and the notification goes`() {
        val result = reduce(state(unread = 3), ImEvent.ReceiptUpdated(14, ME, 100, 100))

        assertEquals(0, result.state.conversation(14)?.unread)
        assertEquals(5, result.state.unreadTotal)
        assertEquals(listOf(ImEffect.CancelNotification(14)), result.effects)
    }

    @Test
    fun `a receipt for someone else moves only their cursors, never back`() {
        val first = reduce(state(), ImEvent.ReceiptUpdated(14, BEN, 100, 100)).state
        val stale = reduce(first, ImEvent.ReceiptUpdated(14, BEN, 90, 95)).state

        val ben = stale.conversation(14)?.members?.first { it.id == BEN }
        assertEquals(100L, ben?.lastReadMessageId)
        assertEquals(100L, ben?.lastDeliveredMessageId)
    }

    @Test
    fun `presence and custom status follow the person everywhere`() {
        val away = reduce(state(), ImEvent.PresenceChanged(BEN, Presence.AWAY)).state
        assertEquals(Presence.AWAY, away.conversation(14)?.status)
        assertEquals(Presence.AWAY, away.conversation(20)?.members?.first { it.id == BEN }?.status)
        assertEquals(Presence.AWAY, away.presence[BEN])

        val status = CustomStatus("🌴", "On vacation")
        val withStatus = reduce(away, ImEvent.CustomStatusChanged(BEN, status)).state
        assertEquals(status, withStatus.conversation(14)?.customStatus)
        // Words only: presence is untouched.
        assertEquals(Presence.AWAY, withStatus.conversation(14)?.status)

        val mine = reduce(withStatus, ImEvent.CustomStatusChanged(ME, CustomStatus("📅", "In a meeting"))).state
        assertEquals("In a meeting", mine.me?.customStatus?.text)
    }

    @Test
    fun `a conversation update refetches it`() {
        assertEquals(listOf(ImEffect.FetchConversation(20)), reduce(state(), ImEvent.ConversationUpdated(20)).effects)
    }

    @Test
    fun `removal drops the conversation and closes it`() {
        val result = reduce(state(), ImEvent.ConversationRemoved(20))

        assertNull(result.state.conversation(20))
        assertEquals(0, result.state.unreadTotal)
        assertTrue(result.effects.any { it is ImEffect.ConversationGone && it.conversationId == 20L })
        assertTrue(ImEffect.CancelNotification(20) in result.effects)
    }

    @Test
    fun `resync pages after the last id until has_more is false`() = runTest {
        val asked = mutableListOf<Long>()
        val pages = mapOf(
            812L to HistoryPage(listOf(message(id = 813), message(id = 814)), hasMore = true),
            814L to HistoryPage(listOf(message(id = 815)), hasMore = false),
        )
        val fresh = resyncAfter(812) { after ->
            asked += after
            Resource.Success(pages.getValue(after))
        }

        assertEquals(listOf(812L, 814L), asked)
        assertEquals(listOf(813L, 814L, 815L), fresh.map { it.id })
    }

    @Test
    fun `resync stops at a failure and keeps what it has`() = runTest {
        var calls = 0
        val fresh = resyncAfter(812) {
            calls++
            if (calls == 1) Resource.Success(HistoryPage(listOf(message(id = 813)), hasMore = true))
            else Resource.Error(AppError.NoConnection)
        }
        assertEquals(listOf(813L), fresh.map { it.id })
    }

    @Test
    fun `socket payloads parse into events, unknown ones into nothing`() {
        val parser = ImEventParser(Moshi.Builder().build())

        val sent = parser.parse(
            "im.message.sent",
            """{"conversation_id":14,"message":{"id":812,"conversation_id":14,"client_uuid":"u","type":"text",
               "sender":{"id":7,"name":"Ben"},"body":"Hi","created_at":"2026-11-30T09:15:02+08:00","attachments":[]}}""",
        )
        assertTrue(sent is ImEvent.MessageSent)
        assertEquals(812L, (sent as ImEvent.MessageSent).message.id)

        assertEquals(
            ImEvent.ReceiptUpdated(14, 7, 810, 812),
            parser.parse(
                "im.receipt.updated",
                """{"conversation_id":14,"user_id":7,"last_read_message_id":810,"last_delivered_message_id":812}""",
            ),
        )
        val reacted = parser.parse(
            "im.reaction.updated",
            """{"conversation_id":14,"message_id":812,"reactions":[{"emoji":"❤️","count":1,"users":[{"id":7,"name":"Ben"}]}]}""",
        )
        assertEquals(ImEvent.ReactionUpdated(14, 812, listOf(ImReaction("❤️", 1, listOf(ImSender(7, "Ben", null))))), reacted)

        assertEquals(ImEvent.ConversationRemoved(14), parser.parse("im.conversation.removed", """{"conversation_id":14}"""))
        assertNull(parser.parse("im.something.new", "{}"))
        assertNull(parser.parse("im.typing", "not json"))
    }
}
