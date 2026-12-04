package com.wmt.app.data.remote.dto

import com.squareup.moshi.Moshi
import com.wmt.app.domain.im.ConversationType
import com.wmt.app.domain.im.ImMessageType
import com.wmt.app.domain.im.ImRole
import com.wmt.app.domain.im.Presence
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant

/**
 * The IM shapes, decoded exactly as the server sends them. A field name off by a letter
 * decodes to its default silently, so each test reads back the fields that matter.
 */
class ImDtoParsingTest {

    private val moshi = Moshi.Builder().build()

    private inline fun <reified T> parse(json: String): T =
        requireNotNull(moshi.adapter(T::class.java).fromJson(json))

    private val messageJson = """
        {
          "id": 812, "conversation_id": 14, "client_uuid": "6f1c0000-0000-0000-0000-000000000000",
          "type": "text",
          "sender": { "id": 3, "name": "Ana Cruz", "avatar_url": "https://wmt.test/a.png" },
          "body": "Are you free?",
          "edited": false, "edited_at": null, "deleted": false,
          "created_at": "2026-11-30T09:15:02+08:00",
          "attachments": [],
          "reactions": [{"emoji": "❤️", "count": 1, "users": [{"id": 7, "name": "Ben Reyes"}]}],
          "reply_to": {"id": 805, "sender": {"id": 7, "name": "Ben Reyes"}, "body": "Can we move the 3pm?",
                       "deleted": false, "has_attachments": false},
          "can_edit": true, "can_delete": true
        }
    """.trimIndent()

    @Test
    fun `a message decodes every field`() {
        val message = parse<ImMessageDto>(messageJson).toDomain()

        assertEquals(812L, message.id)
        assertEquals(14L, message.conversationId)
        assertEquals("6f1c0000-0000-0000-0000-000000000000", message.clientUuid)
        assertEquals(ImMessageType.TEXT, message.type)
        assertEquals(3L, message.sender?.id)
        assertEquals("Ana Cruz", message.sender?.name)
        assertEquals("Are you free?", message.body)
        assertEquals(Instant.parse("2026-11-30T01:15:02Z"), message.createdAt)
        assertTrue(message.attachments.isEmpty())
        assertEquals(listOf("❤️"), message.reactions.map { it.emoji })
        assertEquals(7L, message.reactions.single().users.single().id)
        assertEquals(805L, message.replyTo?.id)
        assertEquals("Ben Reyes", message.replyTo?.sender?.name)
        assertEquals("Can we move the 3pm?", message.replyTo?.body)
        assertFalse(message.replyTo?.deleted ?: true)
        assertTrue(message.canEdit)
        assertTrue(message.canDelete)
    }

    @Test
    fun `a system message may have no sender and no body`() {
        val message = parse<ImMessageDto>(
            """{"id": 5, "conversation_id": 14, "type": "system", "sender": null, "body": "Ana added Ben",
               "edited": false, "deleted": false, "created_at": "2026-11-30T09:15:02+08:00", "attachments": []}""",
        ).toDomain()

        assertEquals(ImMessageType.SYSTEM, message.type)
        assertNull(message.sender)
        assertTrue(message.isSystem)
    }

    @Test
    fun `a deleted message has no body and no attachments`() {
        val message = parse<ImMessageDto>(
            """{"id": 9, "conversation_id": 14, "type": "text", "sender": {"id": 3, "name": "Ana"},
               "body": null, "deleted": true, "attachments": [], "created_at": "2026-11-30T09:15:02+08:00"}""",
        ).toDomain()

        assertTrue(message.deleted)
        assertNull(message.body)
        assertTrue(message.attachments.isEmpty())
    }

    @Test
    fun `an attachment decodes, including a null url once expired`() {
        val live = parse<ImAttachmentDto>(
            """{"id": 55, "name": "photo.png", "mime_type": "image/png", "size": 48213,
               "is_image": true, "expired": false, "expires_at": "2026-12-07T09:15:02+08:00",
               "api_url": "https://wmt.test/api/im/attachments/55",
               "inline_url": "https://wmt.test/api/im/attachments/55/inline"}""",
        ).toDomain()
        assertEquals(55L, live.id)
        assertEquals(48213L, live.size)
        assertTrue(live.isImage)
        assertEquals(Instant.parse("2026-12-07T01:15:02Z"), live.expiresAt)
        assertEquals("https://wmt.test/api/im/attachments/55/inline", live.inlineUrl)

        val expired = parse<ImAttachmentDto>(
            """{"id": 56, "name": "a.pdf", "mime_type": "application/pdf", "size": 1,
               "is_image": false, "expired": true, "expires_at": "2026-11-01T00:00:00+08:00",
               "api_url": null, "inline_url": null}""",
        ).toDomain()
        assertTrue(expired.expired)
        assertNull(expired.apiUrl)
        assertNull(expired.inlineUrl)
    }

    @Test
    fun `a direct conversation carries the other person's presence and status`() {
        val conversation = parse<ImConversationDto>(
            """
            {
              "id": 14, "type": "direct", "name": "Ben Reyes",
              "avatar_url": "https://wmt.test/b.png", "status": "online",
              "custom_status": { "emoji": "🌴", "text": "On vacation" },
              "can_manage": false, "unread": 2,
              "last_message_at": "2026-11-30T09:15:02+08:00", "last_message": $messageJson,
              "my_last_read_message_id": 805,
              "members": [
                { "id": 3, "name": "Ana Cruz", "avatar_url": null, "status": "away",
                  "custom_status": null, "role": "member",
                  "last_read_message_id": 812, "last_delivered_message_id": 812 }
              ],
              "member_count": 2, "created_at": "2026-11-01T09:00:00+08:00"
            }
            """.trimIndent(),
        ).toDomain()

        assertEquals(ConversationType.DIRECT, conversation.type)
        assertEquals("Ben Reyes", conversation.name)
        assertEquals(Presence.ONLINE, conversation.status)
        assertEquals("🌴", conversation.customStatus?.emoji)
        assertEquals("On vacation", conversation.customStatus?.text)
        assertEquals(2, conversation.unread)
        assertEquals(805L, conversation.myLastReadMessageId)
        assertEquals(812L, conversation.lastMessage?.id)
        assertEquals(2, conversation.memberCount)

        val member = conversation.members.single()
        assertEquals(Presence.AWAY, member.status)
        assertNull(member.customStatus)
        assertEquals(ImRole.MEMBER, member.role)
        assertEquals(812L, member.lastReadMessageId)
        assertEquals(812L, member.lastDeliveredMessageId)
    }

    @Test
    fun `a group with no last message, no picture and null cursors`() {
        val conversation = parse<ImConversationDto>(
            """
            {
              "id": 20, "type": "group", "name": "Site team", "avatar_url": null,
              "can_manage": true, "unread": 0, "last_message_at": null, "last_message": null,
              "my_last_read_message_id": null,
              "members": [
                { "id": 3, "name": "Ana Cruz", "status": "dnd", "custom_status": null,
                  "role": "admin", "last_read_message_id": null, "last_delivered_message_id": null }
              ],
              "member_count": 3
            }
            """.trimIndent(),
        ).toDomain()

        assertEquals(ConversationType.GROUP, conversation.type)
        assertTrue(conversation.canManage)
        assertNull(conversation.lastMessage)
        assertNull(conversation.avatarUrl)
        assertNull(conversation.status)
        assertNull(conversation.myLastReadMessageId)
        assertEquals(ImRole.ADMIN, conversation.members.single().role)
        assertNull(conversation.members.single().lastReadMessageId)
    }

    @Test
    fun `me decodes the limits`() {
        val me = parse<ImMeDto>(
            """
            {
              "id": 3, "name": "Ana Cruz",
              "status": "away", "effective_status": "away",
              "custom_status": null, "unread": 4,
              "limits": {
                "max_attachment_mb": 10, "max_attachments_per_message": 5,
                "max_body_length": 5000,
                "allowed_extensions": ["jpg","PNG","pdf"],
                "edit_unlimited": true,
                "edit_window_minutes": 15, "heartbeat_interval_seconds": 45,
                "group_max_members": 100, "attachment_retention_days": 7,
                "reactions": ["👍", "❤️"]
              }
            }
            """.trimIndent(),
        )
        assertEquals(4, me.unread)

        val domain = me.toDomain()
        assertEquals(3L, domain.id)
        assertEquals(Presence.AWAY, domain.status)
        assertNull(domain.customStatus)
        with(domain.limits) {
            assertEquals(10, maxAttachmentMb)
            assertEquals(5, maxAttachmentsPerMessage)
            assertEquals(5000, maxBodyLength)
            assertEquals(listOf("jpg", "png", "pdf"), allowedExtensions)
            assertTrue(editUnlimited)
            assertEquals(15, editWindowMinutes)
            assertEquals(listOf("👍", "❤️"), reactions)
            assertEquals(45, heartbeatIntervalSeconds)
            assertEquals(100, groupMaxMembers)
            assertEquals(7, attachmentRetentionDays)
        }
    }

    @Test
    fun `pages and contacts decode`() {
        val page = parse<ImConversationPageDto>("""{"data": [], "next_cursor": "abc", "unread_total": 7}""")
        assertEquals("abc", page.nextCursor)
        assertEquals(7, page.unreadTotal)

        val history = parse<ImMessagePageDto>("""{"data": [$messageJson], "has_more": true}""")
        assertTrue(history.hasMore)
        assertEquals(812L, history.data.single().id)

        val contacts = parse<ImContactsDto>(
            """{"data": [{"id": 7, "name": "Ben", "position": "Engineer", "avatar_url": null,
               "status": "offline", "custom_status": {"emoji": null, "text": "Commuting"}}], "total": 1}""",
        )
        val contact = contacts.data.single().toDomain()
        assertEquals(7L, contact.id)
        assertEquals(Presence.OFFLINE, contact.status)
        assertNull(contact.customStatus?.emoji)
        assertEquals("Commuting", contact.customStatus?.text)
    }

    @Test
    fun `an unknown presence reads as offline and an empty custom status as none`() {
        assertEquals(Presence.OFFLINE, Presence.from("busy"))
        assertNull(ImCustomStatusDto(emoji = null, text = " ").toDomain())
    }

    @Test
    fun `socket payloads decode`() {
        val sent = parse<ImMessageEventDto>("""{"conversation_id": 14, "message": $messageJson}""")
        assertEquals(14L, sent.conversationId)
        assertNotNull(sent.message)

        val receipt = parse<ImReceiptEventDto>(
            """{"conversation_id": 14, "user_id": 7, "last_read_message_id": 810, "last_delivered_message_id": 812}""",
        )
        assertEquals(810L, receipt.lastReadMessageId)

        val status = parse<ImCustomStatusEventDto>("""{"user_id": 7, "custom_status": null}""")
        assertNull(status.customStatus)
        assertFalse(parse<ImSuccessDto>("{}").success)
    }
}
