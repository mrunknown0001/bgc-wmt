package com.wmt.app.domain.im

import java.time.Duration
import java.time.Instant

/**
 * Everything the app knows about instant messaging, held once for the whole app by
 * `ImRepository`. Every rule that changes it is a pure function in this file, so it can
 * be tested without Android, a socket or a server.
 */
data class ImStoreState(
    /** False until `GET /api/im/me` says yes, and again the moment the server says no. */
    val enabled: Boolean = false,
    val me: ImMe? = null,
    /** The badge: the latest total the server reported, adjusted locally between reports. */
    val unreadTotal: Int = 0,
    /** Newest activity first. */
    val conversations: List<ImConversation> = emptyList(),
    /** Null once the last page is in. */
    val nextCursor: String? = null,
    /** True once page one has loaded at least once. */
    val listLoaded: Boolean = false,
    /** Messages held per conversation id. Memory only. */
    val messages: Map<Long, ConversationMessages> = emptyMap(),
    /** Who is typing, per conversation. See ImReceipts.kt. */
    val typing: TypingMap = emptyMap(),
    /** Presence changes heard on the socket, by person: applied to contacts found earlier. */
    val presence: Map<Long, Presence> = emptyMap(),
    /** Custom status changes heard on the socket, by person (a null value means cleared). */
    val customStatuses: Map<Long, CustomStatus?> = emptyMap(),
) {
    fun conversation(id: Long): ImConversation? = conversations.firstOrNull { it.id == id }
}

/** The messages held for one conversation. */
data class ConversationMessages(
    /** Confirmed by id, then pending by local sequence. See [mergeMessages]. */
    val items: List<ImMessage> = emptyList(),
    /** Whether older history may exist; false once a `before=` page says has_more false. */
    val hasOlder: Boolean = true,
)

/** What everyone sees after sign-out or a revoke: no chat at all. */
fun ImStoreState.disabled(): ImStoreState = ImStoreState()

// --- Badge -------------------------------------------------------------------

/**
 * The Messages badge: null (hidden) at 0, "99+" above 99 -- the same rule as every other
 * badge in the app (`countBadgeLabel`), which lives in the UI layer.
 */
fun imBadgeText(count: Int): String? = when {
    count <= 0 -> null
    count > MAX_BADGE -> "$MAX_BADGE+"
    else -> count.toString()
}

private const val MAX_BADGE = 99

// --- Conversation list -------------------------------------------------------

/** Newest activity first; a conversation with no activity yet sorts last, newest id first. */
fun sortConversations(list: List<ImConversation>): List<ImConversation> =
    list.sortedWith(
        compareByDescending<ImConversation> { it.lastMessageAt ?: Instant.EPOCH }
            .thenByDescending { it.id },
    )

/** Puts [conversation] in the list, replacing the copy with the same id. */
fun upsertConversation(list: List<ImConversation>, conversation: ImConversation): List<ImConversation> =
    sortConversations(list.filterNot { it.id == conversation.id } + conversation)

/** Replaces or adds a page of conversations, keeping one copy of each. */
fun upsertConversations(list: List<ImConversation>, page: List<ImConversation>): List<ImConversation> {
    val ids = page.map { it.id }.toSet()
    return sortConversations(list.filterNot { it.id in ids } + page)
}

/**
 * A message arrived: it becomes the conversation's last message and the conversation
 * moves to the top. An older message (a history page, a late duplicate) changes nothing.
 */
fun withNewMessage(list: List<ImConversation>, message: ImMessage): List<ImConversation> {
    val target = list.firstOrNull { it.id == message.conversationId } ?: return list
    val current = target.lastMessage
    val newer = current == null || current.id == null ||
        (message.id != null && message.id >= current.id)
    if (!newer) return list
    val updated = target.copy(
        lastMessage = message,
        lastMessageAt = message.createdAt ?: target.lastMessageAt,
    )
    return upsertConversation(list, updated)
}

/**
 * The one-line preview under a conversation's name: formatting markers removed, "You: "
 * for my own, the sender's first name in a group, and fixed words for a deleted or
 * attachment-only message.
 */
fun messagePreview(message: ImMessage, isGroup: Boolean, meId: Long?): String {
    val text = when {
        message.deleted -> return "Message deleted"
        message.isSystem -> return oneLine(plainText(message.body.orEmpty()))
        message.body.isNullOrBlank() && message.attachments.isNotEmpty() -> "Sent an attachment"
        message.body.isNullOrBlank() && message.pendingFiles.isNotEmpty() -> "Sent an attachment"
        else -> oneLine(plainText(message.body.orEmpty()))
    }
    val sender = message.sender
    return when {
        sender != null && sender.id == meId -> "You: $text"
        isGroup && sender != null -> "${firstName(sender.name)}: $text"
        else -> text
    }
}

fun firstName(name: String): String = name.trim().substringBefore(' ').ifEmpty { name }

private fun oneLine(text: String): String = text.replace(Regex("\\s+"), " ").trim()

// --- Messages ----------------------------------------------------------------

/** Two copies of the same message: same client_uuid, or same id. */
private fun sameMessage(a: ImMessage, b: ImMessage): Boolean =
    (a.clientUuid != null && a.clientUuid == b.clientUuid) || (a.id != null && a.id == b.id)

/**
 * Merges [incoming] into [existing]. The same message arrives from the send response,
 * the socket and history pages, in any order, so:
 *
 * - copies are matched by client_uuid, else by id;
 * - a copy with an id always replaces a pending one;
 * - a pending copy never replaces a confirmed one;
 * - a deletion is final: a stale copy cannot bring a deleted message back.
 *
 * The result is sorted: confirmed by id, then pending by local sequence.
 */
fun mergeMessages(existing: List<ImMessage>, incoming: List<ImMessage>): List<ImMessage> {
    val result = existing.toMutableList()
    for (message in incoming) {
        val index = result.indexOfFirst { sameMessage(it, message) }
        if (index < 0) {
            result += message
            continue
        }
        val old = result[index]
        result[index] = when {
            old.isConfirmed && !message.isConfirmed -> old
            old.deleted && !message.deleted -> old
            else -> message
        }
    }
    return sortMessages(result)
}

fun sortMessages(messages: List<ImMessage>): List<ImMessage> =
    messages.sortedWith(
        compareBy<ImMessage> { if (it.isConfirmed) 0 else 1 }
            .thenBy { it.id ?: Long.MAX_VALUE }
            .thenBy { it.localSeq },
    )

/** The newest message the server has confirmed: where an `after=` resync starts. */
fun lastConfirmedId(messages: List<ImMessage>): Long? = messages.mapNotNull { it.id }.maxOrNull()

/** The oldest confirmed id: where a `before=` page starts. */
fun oldestConfirmedId(messages: List<ImMessage>): Long? = messages.mapNotNull { it.id }.minOrNull()

/** A message as it shows after "Delete for everyone". */
fun ImMessage.asDeleted(): ImMessage = copy(
    body = null,
    attachments = emptyList(),
    reactions = emptyList(),
    replyTo = null,
    deleted = true,
    canEdit = false,
    canDelete = false,
)

/** A reply quoting this message is marked deleted and loses its text, keeping its place. */
fun ImMessage.withQuoteOfDeleted(id: Long): ImMessage {
    val quote = replyTo ?: return this
    return if (quote.id == id) copy(replyTo = quote.copy(deleted = true, body = null)) else this
}

/**
 * The quote a reply to [message] carries: at most [REPLY_QUOTE_MAX] characters, with
 * "..." when cut. Null text when there is none, and "Attachment" comes from the flag.
 */
fun replyQuoteOf(message: ImMessage): ImReplyQuote? {
    val id = message.id ?: return null
    val body = message.body?.let { text ->
        if (text.length <= REPLY_QUOTE_MAX) text else text.take(REPLY_QUOTE_MAX) + "..."
    }
    return ImReplyQuote(
        id = id,
        sender = message.sender,
        body = body,
        deleted = false,
        hasAttachments = message.attachments.isNotEmpty(),
    )
}

/** A message that can be replied to: in the conversation, live, and not a notice. */
fun ImMessage.canBeReplyTarget(): Boolean = isConfirmed && !deleted && !isSystem

const val REPLY_QUOTE_MAX = 200

/** The emoji I hold on this message, if any. */
fun ImMessage.myReaction(meId: Long?): String? {
    if (meId == null) return null
    return reactions.firstOrNull { reaction -> reaction.users.any { it.id == meId } }?.emoji
}

/**
 * My reaction set locally before the server answers: taken off every emoji, then put on
 * [emoji] (appended when it is new to the message; a null only takes mine away).
 */
fun ImMessage.withMyReaction(me: ImSender, emoji: String?): ImMessage {
    val without = reactions.mapNotNull { reaction ->
        val users = reaction.users.filterNot { it.id == me.id }
        if (users.isEmpty()) null else reaction.copy(users = users, count = users.size)
    }
    val next = if (emoji == null) {
        without
    } else {
        val held = without.firstOrNull { it.emoji == emoji }
        if (held != null) {
            without.map {
                if (it.emoji == emoji) it.copy(users = it.users + me, count = it.users.size + 1) else it
            }
        } else {
            without + ImReaction(emoji, 1, listOf(me))
        }
    }
    return copy(reactions = next)
}

// --- Edit and delete rights --------------------------------------------------

/**
 * Socket payloads always say false (they are built with no viewer), so the app works the
 * rights out itself for its own messages. The server decides again on PATCH and DELETE.
 */
fun canDelete(message: ImMessage, meId: Long?): Boolean =
    meId != null && message.isConfirmed && message.sender?.id == meId &&
        !message.deleted && message.type == ImMessageType.TEXT

fun canEdit(message: ImMessage, meId: Long?, now: Instant, limits: ImLimits): Boolean {
    if (!canDelete(message, meId)) return false
    if (limits.editUnlimited) return true
    val created = message.createdAt ?: return false
    return Duration.between(created, now) < Duration.ofMinutes(limits.editWindowMinutes.toLong())
}
