package com.wmt.app.fcm

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.wmt.app.R
import com.wmt.app.domain.im.plainText
import com.wmt.app.domain.model.NotificationTarget
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Chat notifications: their own channel, "Messages" (`wmt_im`), separate from task
 * alerts so people can silence one without the other. One notification per
 * conversation, tagged `im_<id>`, which a newer message replaces and reading clears.
 */
@Singleton
class ImNotifications @Inject constructor(
    @ApplicationContext private val context: Context,
) {

    /** Call at app start. Creating a channel that exists is a no-op. */
    fun createChannel() {
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, CHANNEL_NAME, NotificationManager.IMPORTANCE_HIGH).apply {
                description = "Chat messages from WMT"
            },
        )
    }

    /** Posts or replaces the conversation's notification. [unread] feeds the launcher badge. */
    @SuppressLint("MissingPermission") // areNotificationsEnabled covers the runtime permission.
    fun show(push: ImPush, unread: Int?) {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return

        val target = PushPayload(
            title = push.title,
            body = push.body,
            type = ImPush.TYPE,
            target = NotificationTarget.Conversation(push.conversationId),
            notificationId = null,
        )
        val pendingIntent = PendingIntent.getActivity(
            context,
            push.conversationId.hashCode(),
            tapIntent(context, target),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
        // The server sends the body as typed; show it without the formatting markers.
        val body = plainText(push.body)
        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_notification)
            .setContentTitle(push.title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setCategory(NotificationCompat.CATEGORY_MESSAGE)
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .setShowWhen(true)
            .setWhen(System.currentTimeMillis())
            .setContentIntent(pendingIntent)
            .apply { unread?.takeIf { it > 0 }?.let(::setNumber) }
            .build()
        manager.notify(push.tag, NOTIFICATION_ID, notification)
    }

    /** The conversation was read, here or elsewhere: its notification goes. */
    fun cancel(conversationId: Long) {
        NotificationManagerCompat.from(context).cancel(ImPush.notificationTag(conversationId), NOTIFICATION_ID)
    }

    companion object {
        const val CHANNEL_ID = "wmt_im"
        const val CHANNEL_NAME = "Messages"

        /**
         * With the tag, the id names the notification. 0 is also what FCM uses when it
         * shows the push itself (app in the background), so the two replace each other.
         */
        const val NOTIFICATION_ID = 0
    }
}
