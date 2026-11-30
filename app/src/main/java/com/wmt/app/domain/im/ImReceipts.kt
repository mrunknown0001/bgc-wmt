package com.wmt.app.domain.im

/** Where one of my messages stands with the other members. */
enum class ReceiptStatus(val label: String) {
    SENDING("Sending"),
    FAILED("Not sent"),
    SENT("Sent"),
    DELIVERED("Delivered"),
    READ("Read"),
}

/**
 * The ticks on my own message:
 * - sending / failed until the server has it (no id);
 * - read once every other member's read cursor has reached it;
 * - delivered once any other member's delivered (or read) cursor has;
 * - sent otherwise.
 */
fun receiptStatus(message: ImMessage, conversation: ImConversation, meId: Long): ReceiptStatus {
    val id = message.id ?: return if (message.sendState == SendState.FAILED) ReceiptStatus.FAILED else ReceiptStatus.SENDING
    val others = conversation.members.filter { it.id != meId }
    if (others.isEmpty()) return ReceiptStatus.SENT
    if (others.all { (it.lastReadMessageId ?: 0) >= id }) return ReceiptStatus.READ
    val reached = others.any {
        (it.lastDeliveredMessageId ?: 0) >= id || (it.lastReadMessageId ?: 0) >= id
    }
    return if (reached) ReceiptStatus.DELIVERED else ReceiptStatus.SENT
}

/** "Seen by Ana, Ben": the other members whose read cursor has reached [messageId]. */
fun seenBy(conversation: ImConversation, messageId: Long, meId: Long): List<String> =
    conversation.members
        .filter { it.id != meId && (it.lastReadMessageId ?: 0) >= messageId }
        .map { firstName(it.name) }

/** My newest confirmed message: the one "Seen by" sits under. */
fun myNewestMessageId(messages: List<ImMessage>, meId: Long): Long? =
    messages.lastOrNull { it.isConfirmed && it.sender?.id == meId && !it.isSystem }?.id

/** A cursor only moves forward: an older value (a late event, a stale page) never undoes a newer one. */
fun maxCursor(old: Long?, new: Long?): Long? = when {
    old == null -> new
    new == null -> old
    else -> maxOf(old, new)
}

/**
 * Applies a receipt for [userId] to the conversation's member cursors, each the max of
 * what was held and what arrived. Read implies delivered.
 */
fun ImConversation.withReceipt(userId: Long, read: Long?, delivered: Long?): ImConversation = copy(
    members = members.map { member ->
        if (member.id != userId) {
            member
        } else {
            val newRead = maxCursor(member.lastReadMessageId, read)
            member.copy(
                lastReadMessageId = newRead,
                lastDeliveredMessageId = maxCursor(maxCursor(member.lastDeliveredMessageId, delivered), newRead),
            )
        }
    },
)

/**
 * I read [conversationId] (here, or on another device): its unread goes to 0 and the
 * badge drops by what it held.
 */
fun ImStoreState.markedRead(conversationId: Long, readUpTo: Long? = null): ImStoreState {
    val conversation = conversation(conversationId) ?: return this
    val updated = conversation.copy(
        unread = 0,
        myLastReadMessageId = maxCursor(conversation.myLastReadMessageId, readUpTo),
    ).let { c -> me?.let { me -> c.withReceipt(me.id, readUpTo, readUpTo) } ?: c }
    return copy(
        conversations = conversations.map { if (it.id == conversationId) updated else it },
        unreadTotal = (unreadTotal - conversation.unread).coerceAtLeast(0),
    )
}

// --- Typing --------------------------------------------------------------------

/** Someone typing, and when their last signal arrived (epoch millis). */
data class Typer(val name: String, val at: Long)

/** How long a typing signal shows for after it arrives. */
const val TYPING_SHOWN_MS = 5_000L

/** At most one "I am typing" signal per conversation in this long. */
const val TYPING_SEND_INTERVAL_MS = 4_000L

/** Per conversation, who is typing. */
typealias TypingMap = Map<Long, Map<Long, Typer>>

fun TypingMap.recordTyping(conversationId: Long, userId: Long, name: String, now: Long): TypingMap {
    val inConversation = this[conversationId].orEmpty() + (userId to Typer(name, now))
    return this + (conversationId to inConversation)
}

/** Their message arrived: they are no longer typing. */
fun TypingMap.clearTyper(conversationId: Long, userId: Long): TypingMap {
    val inConversation = this[conversationId] ?: return this
    val left = inConversation - userId
    return if (left.isEmpty()) this - conversationId else this + (conversationId to left)
}

/** Who is still typing in [conversationId] at [now], oldest signal first. */
fun TypingMap.activeTypers(conversationId: Long, now: Long): List<String> =
    this[conversationId].orEmpty().values
        .filter { now - it.at < TYPING_SHOWN_MS }
        .sortedBy { it.at }
        .map { firstName(it.name) }

/** "Ana is typing…", "Ana and Ben are typing…", "Several people are typing…". */
fun typingLabel(names: List<String>): String? = when (names.size) {
    0 -> null
    1 -> "${names[0]} is typing…"
    2 -> "${names[0]} and ${names[1]} are typing…"
    else -> "Several people are typing…"
}

/** Whether a typing signal may go out now, given when the last one did. */
fun shouldSendTyping(lastSentAt: Long?, now: Long): Boolean =
    lastSentAt == null || now - lastSentAt >= TYPING_SEND_INTERVAL_MS

/** Where the "New messages" divider goes: after my read cursor, when there is unread. */
fun unreadDividerAfter(conversation: ImConversation): Long? =
    if (conversation.unread > 0) conversation.myLastReadMessageId ?: 0L else null
