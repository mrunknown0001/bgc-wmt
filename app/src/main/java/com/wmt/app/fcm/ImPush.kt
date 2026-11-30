package com.wmt.app.fcm

/**
 * A chat push (`data.type == "im_message"`), read out of FCM's string data.
 *
 * Chat pushes never go to the Notifications inbox: they have their own channel, one
 * notification per conversation, and a tap opens the conversation.
 */
data class ImPush(
    val conversationId: Long,
    val messageId: Long?,
    val title: String,
    val body: String,
) {
    /** The tag every notification for this conversation shares, so a new one replaces it. */
    val tag: String get() = notificationTag(conversationId)

    companion object {
        const val TYPE = "im_message"

        /** Null for anything that is not a chat push: it goes to the existing handler. */
        fun from(data: Map<String, String>, notificationTitle: String? = null, notificationBody: String? = null): ImPush? {
            if (data["type"] != TYPE) return null
            val conversationId = data.id("conversation_id") ?: conversationIdFromUrl(data["url"]) ?: return null
            return ImPush(
                conversationId = conversationId,
                messageId = data.id("message_id"),
                title = notificationTitle ?: data["title"] ?: "Messages",
                body = notificationBody ?: data["body"].orEmpty(),
            )
        }

        fun notificationTag(conversationId: Long): String = "im_$conversationId"

        private fun Map<String, String>.id(key: String): Long? =
            this[key]?.trim()?.toLongOrNull()?.takeIf { it > 0 }
    }
}

/** `/messages/14` (or a full URL ending so) → 14. */
fun conversationIdFromUrl(url: String?): Long? =
    url?.let { Regex("""/messages/(\d+)/?$""").find(it.trim())?.groupValues?.get(1)?.toLongOrNull() }
        ?.takeIf { it > 0 }
