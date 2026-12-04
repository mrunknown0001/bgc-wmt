package com.wmt.app.data.im

import android.net.Uri
import android.util.Log
import com.pusher.client.Pusher
import com.pusher.client.PusherOptions
import com.pusher.client.channel.PrivateChannelEventListener
import com.pusher.client.channel.PusherEvent
import com.pusher.client.connection.ConnectionEventListener
import com.pusher.client.connection.ConnectionState
import com.pusher.client.connection.ConnectionStateChange
import com.pusher.client.util.HttpChannelAuthorizer
import com.wmt.app.util.Constants
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The chat socket: one Pusher-protocol (Soketi) connection subscribed to
 * `private-im.user.{id}`, open only while the app is in the foreground.
 *
 * It is separate from the inbox socket in RealtimeClient on purpose. That one stays up
 * for the life of the process; this one must close when the app goes to the background,
 * because the server treats an open chat connection plus heartbeats as "live" and holds
 * back pushes. Same server settings as RealtimeClient: host from the configured server
 * URL, [Constants.WS_PORT], [Constants.WS_KEY], no TLS.
 */
@Singleton
class ImRealtime @Inject constructor() {

    interface Listener {
        /** Every time the connection comes up, the first time included. */
        fun onConnected()

        fun onEvent(name: String, data: String)

        /** `/api/broadcasting/auth` refused the channel: possibly a revoke. */
        fun onAuthenticationFailure()
    }

    private var pusher: Pusher? = null
    private var channelName: String? = null

    @Synchronized
    fun connect(baseUrl: String, token: String, userId: Long, listener: Listener) {
        val existing = pusher
        if (existing != null) {
            // Already set up: just make sure it is connected (after a network change).
            if (existing.connection.state == ConnectionState.DISCONNECTED) existing.connect()
            return
        }
        val host = Uri.parse(baseUrl).host ?: return

        val authorizer = HttpChannelAuthorizer(baseUrl.trimEnd('/') + "/api/broadcasting/auth").apply {
            setHeaders(mapOf("Authorization" to "Bearer $token", "Accept" to "application/json"))
        }
        val options = PusherOptions().apply {
            setHost(host)
            setWsPort(Constants.WS_PORT)
            setWssPort(Constants.WS_PORT)
            setUseTLS(false)
            setChannelAuthorizer(authorizer)
        }
        val client = Pusher(Constants.WS_KEY, options)
        val name = "private-im.user.$userId"

        val channelListener = object : PrivateChannelEventListener {
            override fun onEvent(event: PusherEvent) {
                val data = event.data ?: return
                runCatching { listener.onEvent(event.eventName, data) }
                    .onFailure { Log.w(TAG, "IM event ${event.eventName} not handled", it) }
            }

            override fun onSubscriptionSucceeded(channelName: String?) = Unit

            override fun onAuthenticationFailure(message: String?, e: Exception?) {
                Log.w(TAG, "IM channel auth failed: $message")
                listener.onAuthenticationFailure()
            }
        }

        client.connect(
            object : ConnectionEventListener {
                override fun onConnectionStateChange(change: ConnectionStateChange) {
                    if (change.currentState == ConnectionState.CONNECTED) listener.onConnected()
                }

                override fun onError(message: String?, code: String?, e: Exception?) {
                    Log.w(TAG, "IM socket error $code: $message")
                }
            },
            ConnectionState.ALL,
        )
        client.subscribePrivate(name, channelListener, *EVENTS.toTypedArray())
        pusher = client
        channelName = name
    }

    /** Back online: reconnect if the connection dropped. */
    @Synchronized
    fun reconnect() {
        val client = pusher ?: return
        if (client.connection.state == ConnectionState.DISCONNECTED) client.connect()
    }

    @Synchronized
    fun disconnect() {
        val client = pusher ?: return
        runCatching {
            channelName?.let(client::unsubscribe)
            client.disconnect()
        }
        pusher = null
        channelName = null
    }

    companion object {
        private const val TAG = "ImRealtime"

        /** Bound exactly as the server names them (raw Pusher: no leading dot). */
        val EVENTS = listOf(
            "im.message.sent",
            "im.message.updated",
            "im.message.deleted",
            "im.reaction.updated",
            "im.receipt.updated",
            "im.typing",
            "im.presence.changed",
            "im.custom_status.changed",
            "im.conversation.updated",
            "im.conversation.removed",
        )
    }
}
