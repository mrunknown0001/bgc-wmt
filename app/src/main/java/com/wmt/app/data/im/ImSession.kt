package com.wmt.app.data.im

import android.app.NotificationManager
import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.wmt.app.data.remote.SessionManager
import com.wmt.app.data.repository.ImRepository
import com.wmt.app.di.ApplicationScope
import com.wmt.app.fcm.ImNotifications
import com.wmt.app.domain.im.LifecycleSignal
import com.wmt.app.domain.im.Liveness
import com.wmt.app.domain.im.beatsUntilNext
import com.wmt.app.domain.repository.AuthRepository
import com.wmt.app.util.AppError
import com.wmt.app.util.NetworkMonitor
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import java.util.concurrent.atomic.AtomicBoolean
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Starts and stops chat with the app: signed in and in the foreground means live,
 * anything else means not.
 *
 * - **Foreground:** `GET /api/im/me` (so a grant or a revoke shows up without a
 *   reinstall), `GET /api/im/conversations`, connect and subscribe.
 * - **Every reconnect, not the first connect:** reload the list and fetch everything
 *   newer than what is held (see [ImRepository.resync]).
 * - **Background:** unsubscribe and disconnect. Within 90 seconds the server treats the
 *   person as not live and starts sending pushes.
 * - **Back online:** reconnect, which counts as a reconnect.
 * - **Sign-out or revoke:** disconnect, forget everything, clear chat notifications.
 */
@Singleton
class ImSession @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: ImRepository,
    private val realtime: ImRealtime,
    private val authRepository: AuthRepository,
    private val sessionManager: SessionManager,
    private val networkMonitor: NetworkMonitor,
    private val imNotifications: ImNotifications,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val foreground = MutableStateFlow(false)
    private var started = false

    /** Whether the app is in the foreground now. */
    val isForeground: Boolean get() = foreground.value

    /** Whether the socket has connected since chat was last switched on. */
    private val connectedBefore = AtomicBoolean(false)

    /** Signed in, foreground and enabled: the heartbeat runs exactly while this is live. */
    private var liveness = Liveness()
    private var heartbeatJob: Job? = null

    @Synchronized
    private fun signal(signal: LifecycleSignal) {
        val wasLive = liveness.live
        liveness = liveness.on(signal)
        val live = liveness.live
        if (live && !wasLive) startHeartbeat()
        if (!live && wasLive) stopHeartbeat()
    }

    /**
     * `POST /api/im/heartbeat` once straight away, then every
     * `limits.heartbeat_interval_seconds`. A 429 skips one beat.
     */
    private fun startHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = scope.launch {
            while (isActive) {
                val interval = repository.state.value.me?.limits?.heartbeatIntervalSeconds ?: 0
                // The server sets the interval; without one there is nothing to keep time by.
                if (interval <= 0) break
                val error = repository.heartbeat()
                delay(interval * 1_000L * beatsUntilNext(rateLimited = error is AppError.RateLimited))
            }
        }
    }

    private fun stopHeartbeat() {
        heartbeatJob?.cancel()
        heartbeatJob = null
    }

    /** Call once, from Application.onCreate (main thread). */
    fun start() {
        if (started) return
        started = true
        ProcessLifecycleOwner.get().lifecycle.addObserver(
            object : DefaultLifecycleObserver {
                override fun onStart(owner: LifecycleOwner) { foreground.value = true }
                override fun onStop(owner: LifecycleOwner) { foreground.value = false }
            },
        )
        imNotifications.createChannel()
        // Read here or on another device: that conversation's notification goes.
        repository.onConversationRead(imNotifications::cancel)
        repository.onDisabled {
            signal(LifecycleSignal.DISABLED)
            stopLive(forget = true)
        }

        scope.launch {
            var wasLoggedIn = false
            combine(authRepository.isLoggedIn.distinctUntilChanged(), foreground) { loggedIn, fg ->
                loggedIn to fg
            }.collectLatest { (loggedIn, fg) ->
                signal(if (loggedIn) LifecycleSignal.SIGNED_IN else LifecycleSignal.SIGNED_OUT)
                signal(if (fg) LifecycleSignal.FOREGROUND else LifecycleSignal.BACKGROUND)
                when {
                    !loggedIn -> {
                        if (wasLoggedIn) signedOut()
                        wasLoggedIn = false
                    }
                    fg -> {
                        wasLoggedIn = true
                        onForeground()
                    }
                    else -> {
                        wasLoggedIn = true
                        onBackground()
                    }
                }
            }
        }

        // Back online after a drop: reconnect (and so resync).
        scope.launch {
            networkMonitor.isOnline.drop(1).collect { online ->
                if (online && foreground.value && repository.state.value.enabled) realtime.reconnect()
            }
        }
    }

    private suspend fun onForeground() {
        // The login flow flips a moment before the interceptor's copy of the token is
        // written; a request sent in between would go out unauthenticated.
        withTimeoutOrNull(TOKEN_WAIT_MS) {
            while (sessionManager.token.isNullOrBlank()) delay(TOKEN_POLL_MS)
        }
        if (!repository.refreshMe()) return
        signal(LifecycleSignal.ENABLED)
        repository.refreshConversations()
        connect()
    }

    private fun connect() {
        val me = repository.state.value.me ?: return
        val token = sessionManager.token ?: return
        val baseUrl = sessionManager.serverUrl ?: return
        realtime.connect(baseUrl, token, me.id, listener)
    }

    private val listener = object : ImRealtime.Listener {
        override fun onConnected() {
            // The first connect follows the list load in onForeground; every later one
            // (a dropped connection coming back, or the next foreground) catches up.
            if (connectedBefore.getAndSet(true)) scope.launch { repository.resync() }
        }

        override fun onEvent(name: String, data: String) = repository.onSocketEvent(name, data)

        override fun onAuthenticationFailure() {
            // A 403 here means chat was revoked. Ask the server rather than assume: a
            // revoke comes back as im_not_enabled and switches everything off.
            scope.launch { repository.refreshMe() }
        }
    }

    private fun onBackground() {
        realtime.disconnect()
    }

    /** Chat switched off (revoke): no socket, nothing held. */
    private fun stopLive(forget: Boolean) {
        realtime.disconnect()
        connectedBefore.set(false)
        if (forget) cancelImNotifications(context)
    }

    private fun signedOut() {
        stopLive(forget = true)
        repository.clear()
    }

    private companion object {
        const val TOKEN_WAIT_MS = 2_000L
        const val TOKEN_POLL_MS = 25L
    }
}

/** Every chat notification carries the tag `im_<conversation id>`. */
fun cancelImNotifications(context: Context) {
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    runCatching {
        manager.activeNotifications
            .filter { it.tag?.startsWith(IM_NOTIFICATION_TAG_PREFIX) == true }
            .forEach { manager.cancel(it.tag, it.id) }
    }
}

const val IM_NOTIFICATION_TAG_PREFIX = "im_"
