package com.wmt.app.domain.im

import com.wmt.app.domain.im.ImFixtures.BEN
import com.wmt.app.domain.im.ImFixtures.ME
import com.wmt.app.domain.im.ImFixtures.T0
import com.wmt.app.domain.im.ImFixtures.limits
import com.wmt.app.domain.im.ImFixtures.message
import com.wmt.app.ui.messages.ChatRow
import com.wmt.app.ui.messages.chatRows
import com.wmt.app.util.AppError
import com.wmt.app.util.Resource
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId

class MessageMergeTest {

    private val pending = message(id = null, clientUuid = "u1", senderId = ME, body = "Hi", localSeq = 1)
    private val confirmed = message(id = 812, clientUuid = "u1", senderId = ME, body = "Hi")

    @Test
    fun `socket first, then the send response`() {
        var held = mergeMessages(emptyList(), listOf(pending))
        held = mergeMessages(held, listOf(confirmed)) // socket
        held = mergeMessages(held, listOf(confirmed)) // response (200 or 201)

        assertEquals(listOf(confirmed), held)
    }

    @Test
    fun `send response first, then the socket`() {
        var held = mergeMessages(emptyList(), listOf(pending))
        held = mergeMessages(held, listOf(confirmed))
        held = mergeMessages(held, listOf(confirmed.copy(canEdit = false, canDelete = false)))

        assertEquals(1, held.size)
        assertEquals(812L, held.single().id)
    }

    @Test
    fun `a duplicate history page adds nothing`() {
        val page = listOf(message(id = 1, clientUuid = "a"), message(id = 2, clientUuid = "b"))
        val held = mergeMessages(mergeMessages(emptyList(), page), page)

        assertEquals(listOf(1L, 2L), held.map { it.id })
    }

    @Test
    fun `a pending copy never overwrites a confirmed one`() {
        val held = mergeMessages(listOf(confirmed), listOf(pending))

        assertEquals(listOf(confirmed), held)
    }

    @Test
    fun `a message without a client uuid is matched by id`() {
        val held = mergeMessages(
            listOf(message(id = 5, clientUuid = null, body = "old")),
            listOf(message(id = 5, clientUuid = null, body = "new")),
        )
        assertEquals("new", held.single().body)
    }

    @Test
    fun `a deletion is final`() {
        val deleted = message(id = 9, clientUuid = "d").asDeleted()
        val stale = message(id = 9, clientUuid = "d", body = "still here")

        assertTrue(mergeMessages(listOf(deleted), listOf(stale)).single().deleted)
    }

    @Test
    fun `confirmed by id, then pending by local order`() {
        val held = mergeMessages(
            emptyList(),
            listOf(
                message(id = null, clientUuid = "p2", localSeq = 2),
                message(id = 30, clientUuid = "c30"),
                message(id = null, clientUuid = "p1", localSeq = 1),
                message(id = 10, clientUuid = "c10"),
            ),
        )
        assertEquals(listOf("c10", "c30", "p1", "p2"), held.map { it.clientUuid })
        assertEquals(30L, lastConfirmedId(held))
        assertEquals(10L, oldestConfirmedId(held))
    }

    // --- Rights ------------------------------------------------------------

    @Test
    fun `I may delete my own text message, not someone else's or a deleted one`() {
        assertTrue(canDelete(message(id = 1, senderId = ME), ME))
        assertFalse(canDelete(message(id = 1, senderId = BEN), ME))
        assertFalse(canDelete(message(id = 1, senderId = ME, deleted = true), ME))
        assertFalse(canDelete(message(id = 1, senderId = ME, type = ImMessageType.SYSTEM), ME))
        assertFalse(canDelete(message(id = null, senderId = ME), ME))
    }

    @Test
    fun `edit closes at the end of the window`() {
        val mine = message(id = 1, senderId = ME, createdAt = T0)

        assertTrue(canEdit(mine, ME, T0.plusSeconds(15 * 60 - 1), limits()))
        assertFalse(canEdit(mine, ME, T0.plusSeconds(15 * 60), limits()))
        assertFalse(canEdit(message(id = 1, senderId = BEN, createdAt = T0), ME, T0, limits()))
    }

    @Test
    fun `no window at all keeps editing open`() {
        val mine = message(id = 1, senderId = ME, createdAt = T0)

        assertTrue(canEdit(mine, ME, T0.plusSeconds(86_400), limits(editUnlimited = true)))
    }

    @Test
    fun `my reaction moves between emoji and is taken off the one I leave`() {
        val reacted = message(id = 1).withMyReaction(ImSender(ME, "Ana Cruz", null), "👍")
        assertEquals(listOf("👍"), reacted.reactions.map { it.emoji })
        assertEquals(1, reacted.reactions.single().count)

        val moved = reacted.withMyReaction(ImSender(ME, "Ana Cruz", null), "❤️")
        // The emoji I left has nobody on it, so its chip goes.
        assertEquals(listOf("❤️"), moved.reactions.map { it.emoji })
        assertEquals(listOf(ME), moved.reactions.single().users.map { it.id })

        assertEquals(emptyList<ImReaction>(), moved.withMyReaction(ImSender(ME, "Ana Cruz", null), null).reactions)
    }

    @Test
    fun `a deleted message loses its reactions and quote, and replies to it lose the text`() {
        val quoteOf = message(id = 100, senderId = BEN, body = "Original")
        val reply = message(id = 101, senderId = ME, body = "Answer").copy(
            replyTo = replyQuoteOf(quoteOf),
            reactions = listOf(ImReaction("👍", 1, listOf(ImSender(ME, "Ana Cruz", null)))),
        )

        val deleted = reply.withQuoteOfDeleted(100)
        assertEquals(true, deleted.replyTo?.deleted)
        assertNull(deleted.replyTo?.body)
        assertEquals(100L, deleted.replyTo?.id)

        val own = reply.asDeleted()
        assertTrue(own.reactions.isEmpty())
        assertNull(own.replyTo)
        assertTrue(own.deleted)
    }

    @Test
    fun `a quote carries at most 200 characters plus an ellipsis`() {
        val long = message(id = 1, body = "a".repeat(250))
        val quote = requireNotNull(replyQuoteOf(long))

        assertEquals(203, quote.body?.length)
        assertTrue(quote.body.orEmpty().endsWith("..."))
        assertEquals(1L, quote.id)
    }

    // --- Sending -----------------------------------------------------------

    @Test
    fun `automatic retries reuse the client uuid and stop after three`() = runTest {
        val queued = message(id = null, clientUuid = "keep-me", senderId = ME)
        val sentUuids = mutableListOf<String?>()
        val waits = mutableListOf<Long>()

        val result = sendWithRetry(sleep = { waits += it }) {
            sentUuids += queued.clientUuid
            Resource.Error<ImMessage>(AppError.Timeout)
        }

        assertTrue(result is Resource.Error)
        assertEquals(List(4) { "keep-me" }, sentUuids)
        assertEquals(SEND_RETRY_DELAYS_MS, waits)
    }

    @Test
    fun `a refusal is not retried`() = runTest {
        var attempts = 0
        sendWithRetry(sleep = {}) {
            attempts++
            Resource.Error<ImMessage>(AppError.Validation(mapOf("body" to listOf("Too long.")), "Too long."))
        }
        assertEquals(1, attempts)
    }

    @Test
    fun `a retry after failing keeps the client uuid and the files`() {
        val failed = message(id = null, clientUuid = "keep-me", sendState = SendState.FAILED)
            .copy(error = "Not sent.", pendingFiles = listOf(PendingFile("content://x", "a.pdf", 10)))
        val again = failed.forRetry()

        assertEquals("keep-me", again.clientUuid)
        assertEquals(SendState.PENDING, again.sendState)
        assertEquals(failed.pendingFiles, again.pendingFiles)
    }

    @Test
    fun `failure text is the server's field message`() {
        assertEquals(
            "Ben is not enabled for instant messaging.",
            sendFailureText(
                AppError.Validation(mapOf("recipient" to listOf("Ben is not enabled for instant messaging.")), "x"),
            ),
        )
        assertEquals(
            "That file type cannot be sent.",
            sendFailureText(AppError.Validation(mapOf("attachments.0" to listOf("That file type cannot be sent.")), "x")),
        )
        assertEquals("Not sent. Check your connection.", sendFailureText(AppError.NoConnection))
    }

    // --- Layout ------------------------------------------------------------

    @Test
    fun `rows put a separator per day, a run per sender, and system notices break runs`() {
        val zone = ZoneId.of("UTC")
        val rows = chatRows(
            listOf(
                message(id = 1, senderId = BEN, createdAt = T0),
                message(id = 2, senderId = BEN, createdAt = T0.plusSeconds(10)),
                message(id = 3, senderId = null, type = ImMessageType.SYSTEM, createdAt = T0.plusSeconds(20)),
                message(id = 4, senderId = BEN, createdAt = T0.plusSeconds(30)),
                message(id = 5, senderId = BEN, createdAt = T0.plusSeconds(86_400)),
            ),
            zone,
        )
        val shape = rows.map {
            when (it) {
                is ChatRow.Day -> "day"
                ChatRow.UnreadDivider -> "new"
                is ChatRow.Message -> "${it.message.id}${if (it.startsRun) "*" else ""}"
            }
        }
        assertEquals(listOf("day", "1*", "2", "3*", "4*", "day", "5*"), shape)
    }

    @Test
    fun `a pending message dated before the last day does not repeat a separator`() {
        val rows = chatRows(
            listOf(
                message(id = 1, senderId = BEN, createdAt = T0),
                message(id = 2, senderId = BEN, createdAt = T0.plusSeconds(86_400)),
                message(id = null, clientUuid = "p", senderId = ME, createdAt = T0.plusSeconds(60), localSeq = 1),
            ),
            ZoneId.of("UTC"),
        )
        val days = rows.filterIsInstance<ChatRow.Day>()
        assertEquals(2, days.size)
        assertEquals(rows.size, rows.map { it.key }.toSet().size)
    }
}
