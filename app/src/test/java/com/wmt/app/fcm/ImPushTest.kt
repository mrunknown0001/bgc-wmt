package com.wmt.app.fcm

import com.wmt.app.domain.model.NotificationTarget
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/**
 * Chat pushes are told apart from every other push before anything else happens: they
 * open a conversation and never reach the Notifications inbox.
 */
class ImPushTest {

    /** Verbatim from the server's FCM data block (all values are strings). */
    private val chat = mapOf(
        "type" to "im_message",
        "conversation_id" to "14",
        "message_id" to "812",
        "url" to "/messages/14",
        "click_action" to "OPEN_ACTIVITY",
        "task_id" to "",
        "project_id" to "",
        "notification_id" to "",
        "icon" to "https://wmt.test/icon.png",
    )

    @Test
    fun `an im_message routes to its conversation`() {
        val push = ImPush.from(chat, notificationTitle = "Ana Cruz in Site team", notificationBody = "Are you free?")

        assertEquals(ImPush(14, 812, "Ana Cruz in Site team", "Are you free?"), push)
        assertEquals("im_14", push?.tag)
        assertEquals(NotificationTarget.Conversation(14), PushPayload.targetOf(chat))
    }

    @Test
    fun `the url alone is enough`() {
        val data = mapOf("type" to "im_message", "url" to "/messages/21")
        assertEquals(21L, ImPush.from(data)?.conversationId)
        assertEquals(21L, conversationIdFromUrl("https://wmt.test/messages/21"))
        assertNull(conversationIdFromUrl("/messages/new"))
    }

    @Test
    fun `a non-chat push is left to the existing handler`() {
        val task = mapOf("type" to "task_assigned", "project_id" to "4", "task_id" to "17", "conversation_id" to "14")

        assertNull(ImPush.from(task))
        assertEquals(NotificationTarget.Task(projectId = 4, taskId = 17), PushPayload.targetOf(task))
    }

    @Test
    fun `a chat push without a conversation is not treated as one`() {
        assertNull(ImPush.from(mapOf("type" to "im_message", "message_id" to "812")))
    }
}
