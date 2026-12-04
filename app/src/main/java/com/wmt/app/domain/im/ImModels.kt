package com.wmt.app.domain.im

import java.time.Instant

/**
 * Instant messaging, as the app holds it. Plain Kotlin with no Android in it, so the
 * merge, unread, receipt and typing rules in ImState.kt run in a unit test.
 */

/** Presence, as the server reports it. Anything it adds later reads as [OFFLINE]. */
enum class Presence(val wire: String, val label: String) {
    ONLINE("online", "Online"),
    AWAY("away", "Away"),
    DND("dnd", "Do not disturb"),
    OFFLINE("offline", "Offline"),
    ;

    companion object {
        fun from(raw: String?): Presence = entries.firstOrNull { it.wire == raw } ?: OFFLINE
    }
}

data class CustomStatus(val emoji: String?, val text: String?) {
    val isEmpty: Boolean get() = emoji.isNullOrBlank() && text.isNullOrBlank()

    companion object {
        /** Null when there is nothing to show, so callers test one thing. */
        fun of(emoji: String?, text: String?): CustomStatus? =
            CustomStatus(emoji?.takeIf { it.isNotBlank() }, text?.takeIf { it.isNotBlank() })
                .takeUnless { it.isEmpty }
    }
}

/** Every limit the app applies, as `GET /api/im/me` reports it. Never hardcoded. */
data class ImLimits(
    val maxAttachmentMb: Int,
    val maxAttachmentsPerMessage: Int,
    val maxBodyLength: Int,
    val allowedExtensions: List<String>,
    /** True when there is no edit window at all. */
    val editUnlimited: Boolean,
    val editWindowMinutes: Int,
    val heartbeatIntervalSeconds: Int,
    val groupMaxMembers: Int,
    val attachmentRetentionDays: Int,
    /** The reaction picker, in the server's order. */
    val reactions: List<String>,
)

data class ImMe(
    val id: Long,
    val name: String,
    /** What the person chose. */
    val status: Presence,
    /** What everyone else sees. */
    val effectiveStatus: Presence,
    val customStatus: CustomStatus?,
    val limits: ImLimits,
)

data class ImSender(val id: Long, val name: String, val avatarUrl: String?)

/** One emoji on a message: everyone holding it, in the order they first did. */
data class ImReaction(val emoji: String, val count: Int, val users: List<ImSender>)

/**
 * A short quote of the message this one answers. Never the whole original: [body] is at
 * most 200 characters, and null once the original was deleted or had no text.
 */
data class ImReplyQuote(
    val id: Long,
    val sender: ImSender?,
    val body: String?,
    /** The original was deleted since: show "Message deleted". */
    val deleted: Boolean,
    /** The original had files: show "Attachment" when there is no body. */
    val hasAttachments: Boolean,
)

data class ImAttachment(
    val id: Long,
    val name: String,
    val mimeType: String?,
    val size: Long,
    val isImage: Boolean,
    val expired: Boolean,
    val expiresAt: Instant?,
    val apiUrl: String?,
    val inlineUrl: String?,
)

enum class ImMessageType { TEXT, SYSTEM }

/** Where a message of mine stands on the way to the server. */
enum class SendState {
    /** The server has it: the message carries an id. */
    CONFIRMED,

    /** On its way, or waiting for an automatic retry. */
    PENDING,

    /** Gave up; the person may Retry (same client_uuid) or Discard. */
    FAILED,
}

/** A file picked for a message that has not reached the server yet. */
data class PendingFile(val uri: String, val name: String, val size: Long?)

data class ImMessage(
    /** Null until the server has the message. */
    val id: Long?,
    val conversationId: Long,
    val clientUuid: String?,
    val type: ImMessageType,
    val sender: ImSender?,
    val body: String?,
    val edited: Boolean,
    val deleted: Boolean,
    val createdAt: Instant?,
    val attachments: List<ImAttachment>,
    /** Grouped by emoji, in the order each was first used; empty when none or deleted. */
    val reactions: List<ImReaction> = emptyList(),
    /** The message this one answers; null when deleted or not a reply. */
    val replyTo: ImReplyQuote? = null,
    val canEdit: Boolean,
    val canDelete: Boolean,
    // --- Local only -------------------------------------------------------
    /** Orders pending messages among themselves; 0 for anything from the server. */
    val localSeq: Long = 0,
    val sendState: SendState = SendState.CONFIRMED,
    /** Why a send failed, in the server's words where it gave any. */
    val error: String? = null,
    /** Files still to upload with a pending message, kept so a retry resends them. */
    val pendingFiles: List<PendingFile> = emptyList(),
    /** 0..1 while the files of a pending message upload; null otherwise. */
    val uploadProgress: Float? = null,
) {
    val isSystem: Boolean get() = type == ImMessageType.SYSTEM
    val isConfirmed: Boolean get() = id != null
}

enum class ImRole { ADMIN, MEMBER }

data class ImMember(
    val id: Long,
    val name: String,
    val avatarUrl: String?,
    val status: Presence,
    val customStatus: CustomStatus?,
    val role: ImRole,
    val lastReadMessageId: Long?,
    val lastDeliveredMessageId: Long?,
)

enum class ConversationType { DIRECT, GROUP }

data class ImConversation(
    val id: Long,
    val type: ConversationType,
    val name: String,
    /** Direct: the other person's picture. Group: the group picture, or null. */
    val avatarUrl: String?,
    /** Direct only: the other person's presence. */
    val status: Presence?,
    /** Direct only. */
    val customStatus: CustomStatus?,
    /** Group admin: decided by the server, never on the phone. */
    val canManage: Boolean,
    val unread: Int,
    val lastMessageAt: Instant?,
    val lastMessage: ImMessage?,
    val myLastReadMessageId: Long?,
    val members: List<ImMember>,
    val memberCount: Int,
) {
    val isGroup: Boolean get() = type == ConversationType.GROUP

    /** The other person in a direct conversation. */
    fun otherMember(meId: Long): ImMember? = members.firstOrNull { it.id != meId }
}

data class ImContact(
    val id: Long,
    val name: String,
    val position: String?,
    val avatarUrl: String?,
    val status: Presence,
    val customStatus: CustomStatus?,
)
