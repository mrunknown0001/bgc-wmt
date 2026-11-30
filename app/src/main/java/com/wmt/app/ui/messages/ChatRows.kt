package com.wmt.app.ui.messages

import com.wmt.app.domain.im.ImMessage
import java.time.LocalDate
import java.time.ZoneId

/** What the chat list shows, oldest first. */
sealed interface ChatRow {
    val key: String

    data class Day(val date: LocalDate) : ChatRow {
        override val key: String get() = "day-$date"
    }

    /** "New messages", after the last one I had read when the conversation opened. */
    data object UnreadDivider : ChatRow {
        override val key: String get() = "unread-divider"
    }

    data class Message(
        val message: ImMessage,
        /** In a group: the first of a run from one sender, so it carries their name and avatar. */
        val startsRun: Boolean,
    ) : ChatRow {
        override val key: String get() = messageKey(message)
    }
}

/** Stable across pending → confirmed, so the bubble does not jump when the server answers. */
fun messageKey(message: ImMessage): String =
    message.clientUuid?.let { "c-$it" } ?: "i-${message.id}"

/**
 * Lays the messages out: a separator between days, the unread divider after
 * [unreadAfterId] (when set and something newer follows it), and the start of each run
 * of messages from one sender. A system notice, or a new day, breaks a run.
 */
fun chatRows(
    messages: List<ImMessage>,
    zone: ZoneId = ZoneId.systemDefault(),
    unreadAfterId: Long? = null,
): List<ChatRow> {
    val rows = mutableListOf<ChatRow>()
    var lastDay: LocalDate? = null
    var previous: ImMessage? = null
    var dividerPlaced = unreadAfterId == null
    for (message in messages) {
        val day = message.createdAt?.atZone(zone)?.toLocalDate()
        // Days only move forward. A pending message stamped by a phone whose clock is
        // behind can look older than the last confirmed one; it joins the current day
        // rather than repeating an earlier separator (whose key would then clash).
        val newDay = day != null && (lastDay == null || day.isAfter(lastDay))
        if (day != null && newDay) {
            rows += ChatRow.Day(day)
            lastDay = day
        }
        val id = message.id
        val after = unreadAfterId
        if (!dividerPlaced && after != null && id != null && id > after && !message.isSystem) {
            rows += ChatRow.UnreadDivider
            dividerPlaced = true
        }
        val prev = previous
        val startsRun = newDay || prev == null || prev.isSystem || message.isSystem ||
            prev.sender?.id != message.sender?.id
        rows += ChatRow.Message(message, startsRun)
        previous = message
    }
    return rows
}
