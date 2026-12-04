package com.wmt.app.data.remote.dto

import com.squareup.moshi.Json
import com.squareup.moshi.JsonClass

// ---------------------------------------------------------------------------
// Instant messaging (/api/im). Field names follow the server exactly; every
// shape here is the one the web widget reads too, so a mismatch shows up as a
// difference between the phone and the browser.
//
// Everything defaults, so a field the server leaves out (a direct-only field on
// a group, say) decodes instead of failing the whole response.
// ---------------------------------------------------------------------------

@JsonClass(generateAdapter = true)
data class ImSenderDto(
    @Json(name = "id") val id: Long = 0,
    @Json(name = "name") val name: String = "",
    @Json(name = "avatar_url") val avatarUrl: String? = null,
)

@JsonClass(generateAdapter = true)
data class ImAttachmentDto(
    @Json(name = "id") val id: Long = 0,
    @Json(name = "name") val name: String = "",
    @Json(name = "mime_type") val mimeType: String? = null,
    @Json(name = "size") val size: Long = 0,
    @Json(name = "is_image") val isImage: Boolean = false,
    @Json(name = "expired") val expired: Boolean = false,
    @Json(name = "expires_at") val expiresAt: String? = null,
    /** Null once the file has expired. */
    @Json(name = "api_url") val apiUrl: String? = null,
    /** Null unless the file can be shown inline. */
    @Json(name = "inline_url") val inlineUrl: String? = null,
)

@JsonClass(generateAdapter = true)
data class ImReactionDto(
    @Json(name = "emoji") val emoji: String = "",
    @Json(name = "count") val count: Int = 0,
    @Json(name = "users") val users: List<ImSenderDto> = emptyList(),
)

/** A short quote of the message a reply answers. */
@JsonClass(generateAdapter = true)
data class ImReplyQuoteDto(
    @Json(name = "id") val id: Long = 0,
    /** Null if that account is gone. */
    @Json(name = "sender") val sender: ImSenderDto? = null,
    /** At most 200 characters plus "..."; null when deleted or attachment-only. */
    @Json(name = "body") val body: String? = null,
    /** The original was deleted since. */
    @Json(name = "deleted") val deleted: Boolean = false,
    @Json(name = "has_attachments") val hasAttachments: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class ImMessageDto(
    @Json(name = "id") val id: Long = 0,
    @Json(name = "conversation_id") val conversationId: Long = 0,
    @Json(name = "client_uuid") val clientUuid: String? = null,
    /** `text` or `system`. */
    @Json(name = "type") val type: String = "text",
    /** Null on some system messages. */
    @Json(name = "sender") val sender: ImSenderDto? = null,
    /** Null when deleted or attachment-only. */
    @Json(name = "body") val body: String? = null,
    @Json(name = "edited") val edited: Boolean = false,
    @Json(name = "edited_at") val editedAt: String? = null,
    @Json(name = "deleted") val deleted: Boolean = false,
    @Json(name = "created_at") val createdAt: String? = null,
    @Json(name = "attachments") val attachments: List<ImAttachmentDto> = emptyList(),
    @Json(name = "reactions") val reactions: List<ImReactionDto> = emptyList(),
    /** Null when deleted or not a reply. */
    @Json(name = "reply_to") val replyTo: ImReplyQuoteDto? = null,
    /** Computed for the caller over HTTP; always false in socket payloads. */
    @Json(name = "can_edit") val canEdit: Boolean = false,
    @Json(name = "can_delete") val canDelete: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class ImCustomStatusDto(
    @Json(name = "emoji") val emoji: String? = null,
    @Json(name = "text") val text: String? = null,
)

@JsonClass(generateAdapter = true)
data class ImMemberDto(
    @Json(name = "id") val id: Long = 0,
    @Json(name = "name") val name: String = "",
    @Json(name = "avatar_url") val avatarUrl: String? = null,
    @Json(name = "status") val status: String? = null,
    @Json(name = "custom_status") val customStatus: ImCustomStatusDto? = null,
    /** `admin` or `member`. */
    @Json(name = "role") val role: String = "member",
    @Json(name = "last_read_message_id") val lastReadMessageId: Long? = null,
    @Json(name = "last_delivered_message_id") val lastDeliveredMessageId: Long? = null,
)

@JsonClass(generateAdapter = true)
data class ImConversationDto(
    @Json(name = "id") val id: Long = 0,
    /** `direct` or `group`. */
    @Json(name = "type") val type: String = "direct",
    @Json(name = "name") val name: String? = null,
    @Json(name = "avatar_url") val avatarUrl: String? = null,
    /** Direct only: the other person's effective status. */
    @Json(name = "status") val status: String? = null,
    /** Direct only: the other person's custom status. */
    @Json(name = "custom_status") val customStatus: ImCustomStatusDto? = null,
    /** Group admin. */
    @Json(name = "can_manage") val canManage: Boolean = false,
    @Json(name = "unread") val unread: Int = 0,
    @Json(name = "last_message_at") val lastMessageAt: String? = null,
    @Json(name = "last_message") val lastMessage: ImMessageDto? = null,
    @Json(name = "my_last_read_message_id") val myLastReadMessageId: Long? = null,
    @Json(name = "members") val members: List<ImMemberDto> = emptyList(),
    @Json(name = "member_count") val memberCount: Int = 0,
    @Json(name = "created_at") val createdAt: String? = null,
)

@JsonClass(generateAdapter = true)
data class ImLimitsDto(
    @Json(name = "max_attachment_mb") val maxAttachmentMb: Int = 0,
    @Json(name = "max_attachments_per_message") val maxAttachmentsPerMessage: Int = 0,
    @Json(name = "max_body_length") val maxBodyLength: Int = 0,
    @Json(name = "allowed_extensions") val allowedExtensions: List<String> = emptyList(),
    @Json(name = "edit_unlimited") val editUnlimited: Boolean = false,
    @Json(name = "edit_window_minutes") val editWindowMinutes: Int = 0,
    @Json(name = "heartbeat_interval_seconds") val heartbeatIntervalSeconds: Int = 0,
    @Json(name = "group_max_members") val groupMaxMembers: Int = 0,
    @Json(name = "attachment_retention_days") val attachmentRetentionDays: Int = 0,
    /** The picker, in order. */
    @Json(name = "reactions") val reactions: List<String> = emptyList(),
)

/** `GET /api/im/me`. */
@JsonClass(generateAdapter = true)
data class ImMeDto(
    @Json(name = "id") val id: Long = 0,
    @Json(name = "name") val name: String = "",
    /** What the person chose. */
    @Json(name = "status") val status: String = "online",
    /** What everyone else sees. */
    @Json(name = "effective_status") val effectiveStatus: String = "online",
    @Json(name = "custom_status") val customStatus: ImCustomStatusDto? = null,
    @Json(name = "unread") val unread: Int = 0,
    @Json(name = "limits") val limits: ImLimitsDto = ImLimitsDto(),
)

@JsonClass(generateAdapter = true)
data class ImConversationPageDto(
    @Json(name = "data") val data: List<ImConversationDto> = emptyList(),
    @Json(name = "next_cursor") val nextCursor: String? = null,
    @Json(name = "unread_total") val unreadTotal: Int = 0,
)

/** History page: always oldest first; [hasMore] refers to the direction asked. */
@JsonClass(generateAdapter = true)
data class ImMessagePageDto(
    @Json(name = "data") val data: List<ImMessageDto> = emptyList(),
    @Json(name = "has_more") val hasMore: Boolean = false,
)

@JsonClass(generateAdapter = true)
data class ImContactDto(
    @Json(name = "id") val id: Long = 0,
    @Json(name = "name") val name: String = "",
    @Json(name = "position") val position: String? = null,
    @Json(name = "avatar_url") val avatarUrl: String? = null,
    @Json(name = "status") val status: String? = null,
    @Json(name = "custom_status") val customStatus: ImCustomStatusDto? = null,
)

@JsonClass(generateAdapter = true)
data class ImContactsDto(
    @Json(name = "data") val data: List<ImContactDto> = emptyList(),
    @Json(name = "total") val total: Int = 0,
)

@JsonClass(generateAdapter = true)
data class ImReceiptDto(
    @Json(name = "conversation_id") val conversationId: Long = 0,
    @Json(name = "last_read_message_id") val lastReadMessageId: Long? = null,
    @Json(name = "last_delivered_message_id") val lastDeliveredMessageId: Long? = null,
)

@JsonClass(generateAdapter = true)
data class ImHeartbeatDto(
    @Json(name = "effective_status") val effectiveStatus: String = "online",
    @Json(name = "unread") val unread: Int = 0,
)

@JsonClass(generateAdapter = true)
data class ImUnreadDto(
    @Json(name = "unread") val unread: Int = 0,
)

@JsonClass(generateAdapter = true)
data class ImStatusDto(
    @Json(name = "status") val status: String = "online",
    @Json(name = "effective_status") val effectiveStatus: String = "online",
)

@JsonClass(generateAdapter = true)
data class ImCustomStatusResponseDto(
    @Json(name = "custom_status") val customStatus: ImCustomStatusDto? = null,
)

@JsonClass(generateAdapter = true)
data class ImSuccessDto(
    @Json(name = "success") val success: Boolean = false,
)

// --- Requests --------------------------------------------------------------

@JsonClass(generateAdapter = true)
data class ImCreateConversationRequest(
    @Json(name = "type") val type: String,
    @Json(name = "user_id") val userId: Long? = null,
    @Json(name = "name") val name: String? = null,
    @Json(name = "user_ids") val userIds: List<Long>? = null,
)

@JsonClass(generateAdapter = true)
data class ImRenameRequest(@Json(name = "name") val name: String)

@JsonClass(generateAdapter = true)
data class ImAddMembersRequest(@Json(name = "user_ids") val userIds: List<Long>)

@JsonClass(generateAdapter = true)
data class ImRoleRequest(@Json(name = "role") val role: String)

@JsonClass(generateAdapter = true)
data class ImEditMessageRequest(@Json(name = "body") val body: String)

@JsonClass(generateAdapter = true)
data class ImReactionRequest(@Json(name = "emoji") val emoji: String)

/** A null [messageId] is left out of the JSON, which the server reads as "up to the newest". */
@JsonClass(generateAdapter = true)
data class ImReceiptRequest(@Json(name = "message_id") val messageId: Long? = null)

@JsonClass(generateAdapter = true)
data class ImStatusRequest(@Json(name = "status") val status: String)

/**
 * Both fields are sent even when null (see `ImRepository`'s serializeNulls adapter): a
 * null is how a half, or all, of the status is cleared.
 */
@JsonClass(generateAdapter = true)
data class ImCustomStatusRequest(
    @Json(name = "emoji") val emoji: String?,
    @Json(name = "text") val text: String?,
)

// --- Socket payloads (private-im.user.{id}) --------------------------------

@JsonClass(generateAdapter = true)
data class ImMessageEventDto(
    @Json(name = "conversation_id") val conversationId: Long = 0,
    @Json(name = "message") val message: ImMessageDto? = null,
)

@JsonClass(generateAdapter = true)
data class ImMessageDeletedEventDto(
    @Json(name = "conversation_id") val conversationId: Long = 0,
    @Json(name = "message_id") val messageId: Long = 0,
)

/** The whole reaction list of one message, not a delta. */
@JsonClass(generateAdapter = true)
data class ImReactionEventDto(
    @Json(name = "conversation_id") val conversationId: Long = 0,
    @Json(name = "message_id") val messageId: Long = 0,
    @Json(name = "reactions") val reactions: List<ImReactionDto> = emptyList(),
)

@JsonClass(generateAdapter = true)
data class ImReceiptEventDto(
    @Json(name = "conversation_id") val conversationId: Long = 0,
    @Json(name = "user_id") val userId: Long = 0,
    @Json(name = "last_read_message_id") val lastReadMessageId: Long? = null,
    @Json(name = "last_delivered_message_id") val lastDeliveredMessageId: Long? = null,
)

@JsonClass(generateAdapter = true)
data class ImTypingEventDto(
    @Json(name = "conversation_id") val conversationId: Long = 0,
    @Json(name = "user_id") val userId: Long = 0,
    @Json(name = "name") val name: String = "",
)

@JsonClass(generateAdapter = true)
data class ImPresenceEventDto(
    @Json(name = "user_id") val userId: Long = 0,
    @Json(name = "status") val status: String = "offline",
)

@JsonClass(generateAdapter = true)
data class ImCustomStatusEventDto(
    @Json(name = "user_id") val userId: Long = 0,
    @Json(name = "custom_status") val customStatus: ImCustomStatusDto? = null,
)

@JsonClass(generateAdapter = true)
data class ImConversationEventDto(
    @Json(name = "conversation_id") val conversationId: Long = 0,
)
