package com.wmt.app.data.remote.dto

import com.wmt.app.domain.im.ConversationType
import com.wmt.app.domain.im.CustomStatus
import com.wmt.app.domain.im.ImAttachment
import com.wmt.app.domain.im.ImContact
import com.wmt.app.domain.im.ImConversation
import com.wmt.app.domain.im.ImLimits
import com.wmt.app.domain.im.ImMe
import com.wmt.app.domain.im.ImMember
import com.wmt.app.domain.im.ImMessage
import com.wmt.app.domain.im.ImMessageType
import com.wmt.app.domain.im.ImRole
import com.wmt.app.domain.im.ImSender
import com.wmt.app.domain.im.Presence
import java.time.Instant
import java.time.OffsetDateTime

/** ISO 8601 with an offset, as the server sends it; null when absent or unreadable. */
internal fun parseImInstant(raw: String?): Instant? {
    if (raw.isNullOrBlank()) return null
    return runCatching { OffsetDateTime.parse(raw).toInstant() }
        .recoverCatching { Instant.parse(raw) }
        .getOrNull()
}

fun ImCustomStatusDto?.toDomain(): CustomStatus? = this?.let { CustomStatus.of(it.emoji, it.text) }

fun ImLimitsDto.toDomain() = ImLimits(
    maxAttachmentMb = maxAttachmentMb,
    maxAttachmentsPerMessage = maxAttachmentsPerMessage,
    maxBodyLength = maxBodyLength,
    allowedExtensions = allowedExtensions.map { it.lowercase() },
    editWindowMinutes = editWindowMinutes,
    heartbeatIntervalSeconds = heartbeatIntervalSeconds,
    groupMaxMembers = groupMaxMembers,
    attachmentRetentionDays = attachmentRetentionDays,
)

fun ImMeDto.toDomain() = ImMe(
    id = id,
    name = name,
    status = Presence.from(status),
    effectiveStatus = Presence.from(effectiveStatus),
    customStatus = customStatus.toDomain(),
    limits = limits.toDomain(),
)

fun ImAttachmentDto.toDomain() = ImAttachment(
    id = id,
    name = name,
    mimeType = mimeType,
    size = size,
    isImage = isImage,
    expired = expired,
    expiresAt = parseImInstant(expiresAt),
    apiUrl = apiUrl,
    inlineUrl = inlineUrl,
)

fun ImMessageDto.toDomain() = ImMessage(
    id = id.takeIf { it > 0 },
    conversationId = conversationId,
    clientUuid = clientUuid?.takeIf { it.isNotBlank() },
    type = if (type == "system") ImMessageType.SYSTEM else ImMessageType.TEXT,
    sender = sender?.let { ImSender(it.id, it.name, it.avatarUrl) },
    body = body,
    edited = edited,
    deleted = deleted,
    createdAt = parseImInstant(createdAt),
    attachments = if (deleted) emptyList() else attachments.map { it.toDomain() },
    canEdit = canEdit,
    canDelete = canDelete,
)

fun ImMemberDto.toDomain() = ImMember(
    id = id,
    name = name,
    avatarUrl = avatarUrl,
    status = Presence.from(status),
    customStatus = customStatus.toDomain(),
    role = if (role == "admin") ImRole.ADMIN else ImRole.MEMBER,
    lastReadMessageId = lastReadMessageId,
    lastDeliveredMessageId = lastDeliveredMessageId,
)

fun ImConversationDto.toDomain(): ImConversation {
    val group = type == "group"
    return ImConversation(
        id = id,
        type = if (group) ConversationType.GROUP else ConversationType.DIRECT,
        name = name.orEmpty(),
        avatarUrl = avatarUrl,
        status = if (group) null else Presence.from(status),
        customStatus = if (group) null else customStatus.toDomain(),
        canManage = canManage,
        unread = unread,
        lastMessageAt = parseImInstant(lastMessageAt),
        lastMessage = lastMessage?.toDomain(),
        myLastReadMessageId = myLastReadMessageId,
        members = members.map { it.toDomain() },
        memberCount = memberCount.takeIf { it > 0 } ?: members.size,
    )
}

fun ImContactDto.toDomain() = ImContact(
    id = id,
    name = name,
    position = position,
    avatarUrl = avatarUrl,
    status = Presence.from(status),
    customStatus = customStatus.toDomain(),
)
