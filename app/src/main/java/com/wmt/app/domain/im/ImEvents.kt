package com.wmt.app.domain.im

import com.wmt.app.util.Resource

/** A realtime event from `private-im.user.{id}`, parsed. */
sealed interface ImEvent {
    data class MessageSent(val conversationId: Long, val message: ImMessage) : ImEvent
    data class MessageUpdated(val conversationId: Long, val message: ImMessage) : ImEvent
    data class MessageDeleted(val conversationId: Long, val messageId: Long) : ImEvent
    /** The whole reaction list of one message, not a delta. */
    data class ReactionUpdated(
        val conversationId: Long,
        val messageId: Long,
        val reactions: List<ImReaction>,
    ) : ImEvent
    data class ReceiptUpdated(
        val conversationId: Long,
        val userId: Long,
        val lastReadMessageId: Long?,
        val lastDeliveredMessageId: Long?,
    ) : ImEvent
    data class Typing(val conversationId: Long, val userId: Long, val name: String) : ImEvent
    data class PresenceChanged(val userId: Long, val status: Presence) : ImEvent
    data class CustomStatusChanged(val userId: Long, val customStatus: CustomStatus?) : ImEvent
    data class ConversationUpdated(val conversationId: Long) : ImEvent
    data class ConversationRemoved(val conversationId: Long) : ImEvent
}

/** Work an event asks for beyond the state change: network calls and screen notices. */
sealed interface ImEffect {
    data class SendDelivered(val conversationId: Long, val messageId: Long) : ImEffect
    data class MarkRead(val conversationId: Long) : ImEffect
    data class FetchConversation(val conversationId: Long) : ImEffect
    data class ConversationGone(val conversationId: Long, val message: String) : ImEffect
    data class CancelNotification(val conversationId: Long) : ImEffect
}

data class Reduced(val state: ImStoreState, val effects: List<ImEffect> = emptyList())

/**
 * Applies one realtime event to the store.
 *
 * @param readingConversationId the conversation open, resumed and at its newest message:
 *   a message arriving there is read at once instead of counted as unread.
 * @param now epoch millis, for typing expiry.
 */
fun reduce(state: ImStoreState, event: ImEvent, readingConversationId: Long?, now: Long): Reduced {
    val meId = state.me?.id
    return when (event) {
        is ImEvent.MessageSent -> messageSent(state, event, meId, readingConversationId)

        is ImEvent.MessageUpdated -> Reduced(
            state.withHeldMessages(event.conversationId) { mergeMessages(it, listOf(event.message)) }
                .withLastMessage(event.conversationId, event.message.id) { event.message },
        )

        is ImEvent.MessageDeleted -> Reduced(
            state.withHeldMessages(event.conversationId) { items ->
                items.map { if (it.id == event.messageId) it.asDeleted() else it.withQuoteOfDeleted(event.messageId) }
            }.withLastMessage(event.conversationId, event.messageId) { it.asDeleted() },
        )

        is ImEvent.ReactionUpdated -> Reduced(
            state.withHeldMessages(event.conversationId) { items ->
                items.map { if (it.id == event.messageId) it.copy(reactions = event.reactions) else it }
            }.withLastMessage(event.conversationId, event.messageId) { it.copy(reactions = event.reactions) },
        )

        is ImEvent.ReceiptUpdated -> {
            val withCursors = state.copy(
                conversations = state.conversations.map {
                    if (it.id == event.conversationId) {
                        it.withReceipt(event.userId, event.lastReadMessageId, event.lastDeliveredMessageId)
                    } else {
                        it
                    }
                },
            )
            if (event.userId == meId) {
                // I read it on another device.
                Reduced(
                    withCursors.markedRead(event.conversationId, event.lastReadMessageId),
                    listOf(ImEffect.CancelNotification(event.conversationId)),
                )
            } else {
                Reduced(withCursors)
            }
        }

        is ImEvent.Typing -> if (event.userId == meId) {
            Reduced(state)
        } else {
            Reduced(state.copy(typing = state.typing.recordTyping(event.conversationId, event.userId, event.name, now)))
        }

        is ImEvent.PresenceChanged -> Reduced(state.withPresence(event.userId, event.status))

        is ImEvent.CustomStatusChanged -> Reduced(state.withCustomStatus(event.userId, event.customStatus))

        is ImEvent.ConversationUpdated ->
            Reduced(state, listOf(ImEffect.FetchConversation(event.conversationId)))

        is ImEvent.ConversationRemoved -> {
            val removed = state.conversation(event.conversationId)
            Reduced(
                state.copy(
                    conversations = state.conversations.filterNot { it.id == event.conversationId },
                    messages = state.messages - event.conversationId,
                    typing = state.typing - event.conversationId,
                    unreadTotal = (state.unreadTotal - (removed?.unread ?: 0)).coerceAtLeast(0),
                ),
                listOf(
                    ImEffect.ConversationGone(event.conversationId, "You are no longer in this conversation"),
                    ImEffect.CancelNotification(event.conversationId),
                ),
            )
        }
    }
}

private fun messageSent(
    state: ImStoreState,
    event: ImEvent.MessageSent,
    meId: Long?,
    readingConversationId: Long?,
): Reduced {
    val message = event.message
    val conversationId = event.conversationId
    val id = message.id
    val senderId = message.sender?.id
    val fromOther = senderId != null && senderId != meId
    val known = state.conversation(conversationId)

    // The same message can come twice (socket, then a resync page): count it once.
    val duplicate = id != null && (
        state.messages[conversationId]?.items?.any { it.id == id } == true ||
            (known?.lastMessage?.id ?: 0) >= id
        )

    var next = state
        .withHeldMessages(conversationId) { mergeMessages(it, listOf(message)) }
        .copy(conversations = withNewMessage(state.conversations, message))
    if (senderId != null && senderId != meId) {
        next = next.copy(typing = next.typing.clearTyper(conversationId, senderId))
    }

    val effects = mutableListOf<ImEffect>()
    if (known == null) effects += ImEffect.FetchConversation(conversationId)
    if (fromOther && id != null && !duplicate) effects += ImEffect.SendDelivered(conversationId, id)

    val counts = fromOther && !message.isSystem && !duplicate
    when {
        readingConversationId == conversationId -> effects += ImEffect.MarkRead(conversationId)
        counts -> next = next.copy(
            conversations = next.conversations.map { if (it.id == conversationId) it.copy(unread = it.unread + 1) else it },
            unreadTotal = next.unreadTotal + 1,
        )
    }
    return Reduced(next, effects)
}

/** Changes the messages held for a conversation; one not held stays not held. */
private fun ImStoreState.withHeldMessages(
    conversationId: Long,
    transform: (List<ImMessage>) -> List<ImMessage>,
): ImStoreState {
    val held = messages[conversationId] ?: return this
    return copy(messages = messages + (conversationId to held.copy(items = transform(held.items))))
}

private fun ImStoreState.withLastMessage(
    conversationId: Long,
    messageId: Long?,
    transform: (ImMessage) -> ImMessage,
): ImStoreState = copy(
    conversations = conversations.map { c ->
        val last = c.lastMessage
        if (c.id == conversationId && last != null && messageId != null && last.id == messageId) {
            c.copy(lastMessage = transform(last))
        } else {
            c
        }
    },
)

/** A person's presence, everywhere they appear: my own picker, direct headers and rows, members. */
fun ImStoreState.withPresence(userId: Long, status: Presence): ImStoreState = copy(
    me = me?.let { if (it.id == userId) it.copy(effectiveStatus = status) else it },
    conversations = conversations.map { c ->
        val isOther = !c.isGroup && c.members.any { it.id == userId } && userId != me?.id
        c.copy(
            status = if (isOther) status else c.status,
            members = c.members.map { if (it.id == userId) it.copy(status = status) else it },
        )
    },
    presence = presence + (userId to status),
)

/** A person's custom status, everywhere they appear. Words only: presence is untouched. */
fun ImStoreState.withCustomStatus(userId: Long, status: CustomStatus?): ImStoreState = copy(
    me = me?.let { if (it.id == userId) it.copy(customStatus = status) else it },
    conversations = conversations.map { c ->
        val isOther = !c.isGroup && c.members.any { it.id == userId } && userId != me?.id
        c.copy(
            customStatus = if (isOther) status else c.customStatus,
            members = c.members.map { if (it.id == userId) it.copy(customStatus = status) else it },
        )
    },
    customStatuses = customStatuses + (userId to status),
)

/** A contact as it is now: presence and status changes since the search came back. */
fun ImContact.live(state: ImStoreState): ImContact = copy(
    status = state.presence[id] ?: status,
    customStatus = if (state.customStatuses.containsKey(id)) state.customStatuses[id] else customStatus,
)

// --- Resync ------------------------------------------------------------------

/** A history page, reduced to what the resync loop needs. */
data class HistoryPage(val messages: List<ImMessage>, val hasMore: Boolean)

/**
 * Everything newer than [afterId]: pages `?after=` until the server says there is no
 * more. The socket only speeds delivery up; this is what guarantees nothing is lost
 * while it was down. Stops at the first failure and returns what it has.
 */
suspend fun resyncAfter(afterId: Long, fetch: suspend (Long) -> Resource<HistoryPage>): List<ImMessage> {
    val collected = mutableListOf<ImMessage>()
    var after = afterId
    while (true) {
        val page = (fetch(after) as? Resource.Success)?.data ?: break
        collected += page.messages
        val newest = lastConfirmedId(page.messages) ?: break
        if (!page.hasMore || newest <= after) break
        after = newest
    }
    return collected
}
