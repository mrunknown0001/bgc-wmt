package com.wmt.app.data.im

import android.app.NotificationManager
import android.content.Context
import androidx.lifecycle.DefaultLifecycleObserver
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.ProcessLifecycleOwner
import com.wmt.app.data.remote.SessionManager
import com.wmt.app.data.repository.ImRepository
import com.wmt.app.di.ApplicationScope
import com.wmt.app.domain.repository.AuthRepository
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Starts and stops chat with the app: signed in and in the foreground means live,
 * anything else means not.
 *
 * - Every time the app comes to the foreground (including the cold start and the moment
 *   after sign-in) it asks `GET /api/im/me` again, so a grant or a revoke shows up
 *   without a reinstall.
 * - Sign-out forgets everything and takes the notifications with it.
 */
@Singleton
class ImSession @Inject constructor(
    @ApplicationContext private val context: Context,
    private val repository: ImRepository,
    private val authRepository: AuthRepository,
    private val sessionManager: SessionManager,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val foreground = MutableStateFlow(false)
    private var started = false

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
        scope.launch {
            var wasLoggedIn = false
            combine(authRepository.isLoggedIn.distinctUntilChanged(), foreground) { loggedIn, fg ->
                loggedIn to fg
            }.collectLatest { (loggedIn, fg) ->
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
    }

    private suspend fun onForeground() {
        // The login flow flips a moment before the interceptor's copy of the token is
        // written; a request sent in between would go out unauthenticated.
        withTimeoutOrNull(TOKEN_WAIT_MS) {
            while (sessionManager.token.isNullOrBlank()) delay(TOKEN_POLL_MS)
        }
        if (repository.refreshMe()) repository.refreshConversations()
    }

    private fun onBackground() = Unit

    private fun signedOut() {
        repository.clear()
        cancelImNotifications(context)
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
