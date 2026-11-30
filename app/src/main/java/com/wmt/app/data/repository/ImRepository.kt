package com.wmt.app.data.repository

import com.squareup.moshi.Moshi
import com.wmt.app.data.remote.api.ImApi
import com.wmt.app.data.remote.dto.toDomain
import com.wmt.app.data.remote.safeApiCall
import com.wmt.app.di.ApplicationScope
import com.wmt.app.domain.im.ImStoreState
import com.wmt.app.domain.im.disabled
import com.wmt.app.util.AppError
import com.wmt.app.util.Resource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import javax.inject.Inject
import javax.inject.Singleton

/**
 * The one IM store for the whole app: one copy of each conversation and its messages,
 * however many screens are open. Screens read [state]; they never call [ImApi] directly.
 *
 * The server decides, the app displays: whether chat exists at all comes from
 * `GET /api/im/me`, and every count comes from the server.
 */
@Singleton
class ImRepository @Inject constructor(
    private val api: ImApi,
    private val moshi: Moshi,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(ImStoreState())
    val state: StateFlow<ImStoreState> = _state.asStateFlow()

    /** Listeners told when IM switches off, so the socket and heartbeat stop with it. */
    private val disableListeners = mutableListOf<() -> Unit>()

    fun onDisabled(listener: () -> Unit) {
        synchronized(disableListeners) { disableListeners += listener }
    }

    /**
     * Asks the server whether this person has chat, and with what limits.
     *
     * `403 im_not_enabled` turns everything off. Any other failure also leaves chat
     * hidden (or as it was, if it was already on); the next foreground asks again, so a
     * grant or a revoke takes effect without a reinstall.
     *
     * @return true when chat is enabled.
     */
    suspend fun refreshMe(): Boolean {
        return when (val result = call { api.me() }) {
            is Resource.Success -> {
                val me = result.data
                _state.update {
                    it.copy(enabled = true, me = me.toDomain(), unreadTotal = me.unread)
                }
                true
            }
            else -> _state.value.enabled
        }
    }

    /** Sign-out: forget everything. */
    fun clear() {
        _state.update { it.disabled() }
    }

    /**
     * Every IM request goes through here, so an `im_not_enabled` anywhere -- not just on
     * `/me` -- switches chat off at once.
     */
    internal suspend fun <T> call(block: suspend () -> T): Resource<T> {
        val result = safeApiCall(moshi, block)
        if (result is Resource.Error && result.error.isImNotEnabled()) disable()
        return result
    }

    /** IM was revoked (or never granted): hide it, stop the socket and the heartbeat. */
    fun disable() {
        val wasEnabled = _state.value.enabled
        _state.update { it.disabled() }
        if (wasEnabled) {
            val listeners = synchronized(disableListeners) { disableListeners.toList() }
            listeners.forEach { runCatching(it) }
        }
    }
}

/** The one 403 that means "no chat for this person at all". */
fun AppError.isImNotEnabled(): Boolean =
    this is AppError.Forbidden && code == IM_NOT_ENABLED

const val IM_NOT_ENABLED = "im_not_enabled"
const val ATTACHMENT_EXPIRED = "attachment_expired"
