package com.wmt.app.domain.im

import com.wmt.app.domain.im.ImFixtures.ME
import com.wmt.app.domain.im.ImFixtures.T0
import com.wmt.app.domain.im.ImFixtures.attachment
import com.wmt.app.domain.im.ImFixtures.conversation
import com.wmt.app.domain.im.ImFixtures.message
import com.wmt.app.ui.messages.conversationTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertSame
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.util.Locale

class ConversationListTest {

    @Test
    fun `badge text hides at zero and caps at 99+`() {
        assertNull(imBadgeText(0))
        assertEquals("5", imBadgeText(5))
        assertEquals("99", imBadgeText(99))
        assertEquals("99+", imBadgeText(100))
    }

    @Test
    fun `a new message moves its conversation to the top`() {
        val list = sortConversations(
            listOf(
                conversation(id = 1, lastMessageAt = T0.plusSeconds(60)),
                conversation(id = 2, lastMessageAt = T0.plusSeconds(30)),
                conversation(id = 3, lastMessageAt = T0),
            ),
        )
        assertEquals(listOf(1L, 2L, 3L), list.map { it.id })

        val arrived = message(id = 900, conversationId = 3, createdAt = T0.plusSeconds(120))
        val after = withNewMessage(list, arrived)

        assertEquals(listOf(3L, 1L, 2L), after.map { it.id })
        assertEquals(900L, after.first().lastMessage?.id)
        assertEquals(T0.plusSeconds(120), after.first().lastMessageAt)
    }

    @Test
    fun `an older message does not replace the preview`() {
        val list = listOf(conversation(id = 3, lastMessage = message(id = 900, conversationId = 3)))
        assertSame(list, withNewMessage(list, message(id = 800, conversationId = 3)))
    }

    @Test
    fun `a message for a conversation not held changes nothing`() {
        val list = listOf(conversation(id = 1))
        assertSame(list, withNewMessage(list, message(id = 5, conversationId = 99)))
    }

    @Test
    fun `preview for each kind of message, markers removed`() {
        // Someone else, direct.
        assertEquals("Are you free?", messagePreview(message(body = "Are *you* _free_?"), false, ME))
        // Mine.
        assertEquals("You: on my way", messagePreview(message(senderId = ME, body = "~on~ my way"), false, ME))
        // Someone else in a group: first name.
        assertEquals("Ben: see code", messagePreview(message(body = "see `code`"), true, ME))
        // Deleted.
        assertEquals("Message deleted", messagePreview(message(body = null, deleted = true), false, ME))
        // Attachment only.
        assertEquals(
            "Ben: Sent an attachment",
            messagePreview(message(body = null, attachments = listOf(attachment())), true, ME),
        )
        // System notice: no sender prefix.
        assertEquals(
            "Ana added Ben",
            messagePreview(message(senderId = null, body = "Ana added Ben", type = ImMessageType.SYSTEM), true, ME),
        )
        // A code block and line breaks fold onto one line.
        assertEquals("look: val x = 1", messagePreview(message(body = "look:\n```\nval x = 1\n```"), false, ME))
    }

    @Test
    fun `list time is the time today, the weekday this week, the date otherwise`() {
        val zone = ZoneId.of("Asia/Manila")
        val now = Instant.parse("2026-11-30T06:00:00Z") // Monday 14:00 in Manila
        val locale = Locale.US

        // Newer JDKs put a narrow no-break space before AM; the words are what matter.
        assertEquals(
            "9:15 AM",
            conversationTime(Instant.parse("2026-11-30T01:15:00Z"), now, zone, locale).replace('\u202F', ' '),
        )
        assertEquals("Thu", conversationTime(Instant.parse("2026-11-26T01:15:00Z"), now, zone, locale))
        assertEquals("11/20/26", conversationTime(Instant.parse("2026-11-20T01:15:00Z"), now, zone, locale))
    }
}
