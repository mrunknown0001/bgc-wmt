package com.wmt.app.data.im

import com.squareup.moshi.Moshi
import com.wmt.app.data.remote.dto.ImConversationEventDto
import com.wmt.app.data.remote.dto.ImCustomStatusEventDto
import com.wmt.app.data.remote.dto.ImMessageDeletedEventDto
import com.wmt.app.data.remote.dto.ImMessageEventDto
import com.wmt.app.data.remote.dto.ImPresenceEventDto
import com.wmt.app.data.remote.dto.ImReactionEventDto
import com.wmt.app.data.remote.dto.ImReceiptEventDto
import com.wmt.app.data.remote.dto.ImTypingEventDto
import com.wmt.app.data.remote.dto.toDomain
import com.wmt.app.domain.im.ImEvent
import com.wmt.app.domain.im.Presence

/**
 * Turns a raw socket event into an [ImEvent], with the same Moshi DTOs as the HTTP
 * responses. An unknown event or a payload that does not parse is null: the caller logs
 * it and carries on.
 */
class ImEventParser(moshi: Moshi) {
    private val message = moshi.adapter(ImMessageEventDto::class.java)
    private val deleted = moshi.adapter(ImMessageDeletedEventDto::class.java)
    private val reaction = moshi.adapter(ImReactionEventDto::class.java)
    private val receipt = moshi.adapter(ImReceiptEventDto::class.java)
    private val typing = moshi.adapter(ImTypingEventDto::class.java)
    private val presence = moshi.adapter(ImPresenceEventDto::class.java)
    private val customStatus = moshi.adapter(ImCustomStatusEventDto::class.java)
    private val conversation = moshi.adapter(ImConversationEventDto::class.java)

    fun parse(name: String, json: String): ImEvent? = runCatching {
        when (name) {
            "im.message.sent" -> message.fromJson(json)?.let { dto ->
                dto.message?.let { ImEvent.MessageSent(dto.conversationId, it.toDomain().inConversation(dto.conversationId)) }
            }
            "im.message.updated" -> message.fromJson(json)?.let { dto ->
                dto.message?.let { ImEvent.MessageUpdated(dto.conversationId, it.toDomain().inConversation(dto.conversationId)) }
            }
            "im.message.deleted" -> deleted.fromJson(json)?.let { ImEvent.MessageDeleted(it.conversationId, it.messageId) }
            "im.reaction.updated" -> reaction.fromJson(json)?.let {
                ImEvent.ReactionUpdated(it.conversationId, it.messageId, it.reactions.map { r -> r.toDomain() })
            }
            "im.receipt.updated" -> receipt.fromJson(json)?.let {
                ImEvent.ReceiptUpdated(it.conversationId, it.userId, it.lastReadMessageId, it.lastDeliveredMessageId)
            }
            "im.typing" -> typing.fromJson(json)?.let { ImEvent.Typing(it.conversationId, it.userId, it.name) }
            "im.presence.changed" -> presence.fromJson(json)?.let { ImEvent.PresenceChanged(it.userId, Presence.from(it.status)) }
            "im.custom_status.changed" -> customStatus.fromJson(json)?.let {
                ImEvent.CustomStatusChanged(it.userId, it.customStatus.toDomain())
            }
            "im.conversation.updated" -> conversation.fromJson(json)?.let { ImEvent.ConversationUpdated(it.conversationId) }
            "im.conversation.removed" -> conversation.fromJson(json)?.let { ImEvent.ConversationRemoved(it.conversationId) }
            else -> null
        }
    }.getOrNull()

    /** The envelope's conversation id wins if the message itself left it out. */
    private fun com.wmt.app.domain.im.ImMessage.inConversation(id: Long) =
        if (conversationId == 0L) copy(conversationId = id) else this
}
