package com.wmt.app.domain.im

import java.time.Instant

/** Small builders for IM tests: only the fields a test cares about need naming. */
object ImFixtures {
    const val ME = 3L
    const val ANA = 3L
    const val BEN = 7L
    const val CARA = 9L

    val T0: Instant = Instant.parse("2026-11-30T01:00:00Z")

    fun message(
        id: Long? = null,
        conversationId: Long = 14,
        clientUuid: String? = null,
        senderId: Long? = BEN,
        senderName: String = "Ben Reyes",
        body: String? = "Hello",
        type: ImMessageType = ImMessageType.TEXT,
        deleted: Boolean = false,
        createdAt: Instant? = T0,
        attachments: List<ImAttachment> = emptyList(),
        reactions: List<ImReaction> = emptyList(),
        replyTo: ImReplyQuote? = null,
        localSeq: Long = 0,
        sendState: SendState = if (id == null) SendState.PENDING else SendState.CONFIRMED,
    ) = ImMessage(
        id = id,
        conversationId = conversationId,
        clientUuid = clientUuid,
        type = type,
        sender = senderId?.let { ImSender(it, senderName, null) },
        body = body,
        edited = false,
        deleted = deleted,
        createdAt = createdAt,
        attachments = attachments,
        reactions = reactions,
        replyTo = replyTo,
        canEdit = false,
        canDelete = false,
        localSeq = localSeq,
        sendState = sendState,
    )

    fun attachment(id: Long = 55, name: String = "photo.png", expired: Boolean = false, expiresAt: Instant? = null) =
        ImAttachment(
            id = id,
            name = name,
            mimeType = "image/png",
            size = 1000,
            isImage = true,
            expired = expired,
            expiresAt = expiresAt,
            apiUrl = if (expired) null else "https://wmt.test/api/im/attachments/$id",
            inlineUrl = null,
        )

    fun member(
        id: Long,
        name: String = "Member $id",
        read: Long? = null,
        delivered: Long? = null,
        role: ImRole = ImRole.MEMBER,
        status: Presence = Presence.OFFLINE,
    ) = ImMember(
        id = id,
        name = name,
        avatarUrl = null,
        status = status,
        customStatus = null,
        role = role,
        lastReadMessageId = read,
        lastDeliveredMessageId = delivered,
    )

    fun conversation(
        id: Long = 14,
        type: ConversationType = ConversationType.DIRECT,
        name: String = "Ben Reyes",
        lastMessageAt: Instant? = T0,
        lastMessage: ImMessage? = null,
        unread: Int = 0,
        members: List<ImMember> = listOf(member(ME, "Ana Cruz"), member(BEN, "Ben Reyes")),
        canManage: Boolean = false,
        avatarUrl: String? = null,
        myLastReadMessageId: Long? = null,
    ) = ImConversation(
        id = id,
        type = type,
        name = name,
        avatarUrl = avatarUrl,
        status = if (type == ConversationType.DIRECT) Presence.ONLINE else null,
        customStatus = null,
        canManage = canManage,
        unread = unread,
        lastMessageAt = lastMessageAt,
        lastMessage = lastMessage,
        myLastReadMessageId = myLastReadMessageId,
        members = members,
        memberCount = members.size,
    )

    fun limits(editWindowMinutes: Int = 15, editUnlimited: Boolean = false) = ImLimits(
        maxAttachmentMb = 10,
        maxAttachmentsPerMessage = 5,
        maxBodyLength = 5000,
        allowedExtensions = listOf("jpg", "png", "pdf"),
        editUnlimited = editUnlimited,
        editWindowMinutes = editWindowMinutes,
        heartbeatIntervalSeconds = 45,
        groupMaxMembers = 100,
        attachmentRetentionDays = 7,
        reactions = listOf("👍", "❤️", "😂"),
    )

    fun me(id: Long = ME) = ImMe(
        id = id,
        name = "Ana Cruz",
        status = Presence.ONLINE,
        effectiveStatus = Presence.ONLINE,
        customStatus = null,
        limits = limits(),
    )
}
