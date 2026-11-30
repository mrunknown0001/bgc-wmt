package com.wmt.app.domain.im

import com.wmt.app.domain.im.ImFixtures.BEN
import com.wmt.app.domain.im.ImFixtures.CARA
import com.wmt.app.domain.im.ImFixtures.ME
import com.wmt.app.domain.im.ImFixtures.conversation
import com.wmt.app.domain.im.ImFixtures.me
import com.wmt.app.domain.im.ImFixtures.member
import com.wmt.app.domain.im.ImFixtures.message
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReceiptsAndTypingTest {

    private val mine = message(id = 100, clientUuid = "m", senderId = ME)

    private fun direct(read: Long? = null, delivered: Long? = null) = conversation(
        members = listOf(member(ME, "Ana Cruz"), member(BEN, "Ben Reyes", read = read, delivered = delivered)),
    )

    private fun group(benRead: Long?, benDelivered: Long?, caraRead: Long?, caraDelivered: Long?) = conversation(
        type = ConversationType.GROUP,
        name = "Site team",
        members = listOf(
            member(ME, "Ana Cruz"),
            member(BEN, "Ben Reyes", read = benRead, delivered = benDelivered),
            member(CARA, "Cara Diaz", read = caraRead, delivered = caraDelivered),
        ),
    )

    @Test
    fun `direct - sending, failed, sent, delivered, read`() {
        assertEquals(ReceiptStatus.SENDING, receiptStatus(message(id = null, senderId = ME), direct(), ME))
        assertEquals(
            ReceiptStatus.FAILED,
            receiptStatus(message(id = null, senderId = ME, sendState = SendState.FAILED), direct(), ME),
        )
        assertEquals(ReceiptStatus.SENT, receiptStatus(mine, direct(read = 99, delivered = 99), ME))
        assertEquals(ReceiptStatus.DELIVERED, receiptStatus(mine, direct(read = 90, delivered = 100), ME))
        assertEquals(ReceiptStatus.READ, receiptStatus(mine, direct(read = 100, delivered = 100), ME))
    }

    @Test
    fun `group - delivered when anyone has it, read only when everyone has read it`() {
        assertEquals(ReceiptStatus.SENT, receiptStatus(mine, group(null, null, null, null), ME))
        assertEquals(ReceiptStatus.DELIVERED, receiptStatus(mine, group(null, 100, null, null), ME))
        // Read by one counts as delivered, not read.
        assertEquals(ReceiptStatus.DELIVERED, receiptStatus(mine, group(100, 100, null, null), ME))
        assertEquals(ReceiptStatus.READ, receiptStatus(mine, group(100, 100, 120, 120), ME))
    }

    @Test
    fun `seen by lists the others whose read cursor reached the message`() {
        val conversation = group(benRead = 100, benDelivered = 100, caraRead = 99, caraDelivered = 100)
        assertEquals(listOf("Ben"), seenBy(conversation, 100, ME))
        assertEquals(listOf("Ben", "Cara"), seenBy(conversation, 99, ME))
        assertEquals(emptyList<String>(), seenBy(conversation, 101, ME))
    }

    @Test
    fun `a receipt never moves a cursor back`() {
        val start = direct(read = 50, delivered = 60)
        val stale = start.withReceipt(BEN, read = 40, delivered = 45)
        val ben = stale.members.first { it.id == BEN }
        assertEquals(50L, ben.lastReadMessageId)
        assertEquals(60L, ben.lastDeliveredMessageId)

        val newer = start.withReceipt(BEN, read = 70, delivered = null).members.first { it.id == BEN }
        assertEquals(70L, newer.lastReadMessageId)
        // Read implies delivered.
        assertEquals(70L, newer.lastDeliveredMessageId)
    }

    @Test
    fun `marking read clears the conversation and lowers the badge`() {
        val state = ImStoreState(
            enabled = true,
            me = me(),
            unreadTotal = 7,
            conversations = listOf(conversation(id = 1, unread = 3), conversation(id = 2, unread = 4)),
        )
        val after = state.markedRead(1, readUpTo = 500)

        assertEquals(0, after.conversation(1)?.unread)
        assertEquals(4, after.conversation(2)?.unread)
        assertEquals(4, after.unreadTotal)
        assertEquals(500L, after.conversation(1)?.myLastReadMessageId)
    }

    @Test
    fun `typing shows for five seconds and clears when their message arrives`() {
        var typing: TypingMap = emptyMap()
        typing = typing.recordTyping(14, BEN, "Ben Reyes", now = 1_000)

        assertEquals(listOf("Ben"), typing.activeTypers(14, now = 5_999))
        assertEquals(emptyList<String>(), typing.activeTypers(14, now = 6_000))

        typing = typing.recordTyping(14, BEN, "Ben Reyes", now = 7_000)
        typing = typing.clearTyper(14, BEN)
        assertEquals(emptyList<String>(), typing.activeTypers(14, now = 7_001))
        assertTrue(typing.isEmpty())
    }

    @Test
    fun `the three typing labels`() {
        assertNull(typingLabel(emptyList()))
        assertEquals("Ana is typing…", typingLabel(listOf("Ana")))
        assertEquals("Ana and Ben are typing…", typingLabel(listOf("Ana", "Ben")))
        assertEquals("Several people are typing…", typingLabel(listOf("Ana", "Ben", "Cara")))
    }

    @Test
    fun `typing goes out at most every four seconds`() {
        assertTrue(shouldSendTyping(null, 10_000))
        assertFalse(shouldSendTyping(10_000, 13_999))
        assertTrue(shouldSendTyping(10_000, 14_000))
    }

    @Test
    fun `the unread divider sits after my read cursor only when there is unread`() {
        assertEquals(805L, unreadDividerAfter(conversation(unread = 2, myLastReadMessageId = 805)))
        assertEquals(0L, unreadDividerAfter(conversation(unread = 2, myLastReadMessageId = null)))
        assertNull(unreadDividerAfter(conversation(unread = 0, myLastReadMessageId = 805)))
    }
}
