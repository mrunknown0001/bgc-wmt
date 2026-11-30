package com.wmt.app.data.repository

import com.squareup.moshi.Moshi
import com.wmt.app.data.remote.api.ImApi
import com.wmt.app.data.remote.dto.ImCreateConversationRequest
import com.wmt.app.data.remote.dto.toDomain
import com.wmt.app.data.remote.safeApiCall
import com.wmt.app.di.ApplicationScope
import com.wmt.app.domain.im.ImContact
import com.wmt.app.domain.im.ImConversation
import com.wmt.app.domain.im.ImStoreState
import com.wmt.app.domain.im.disabled
import com.wmt.app.domain.im.sortConversations
import com.wmt.app.domain.im.upsertConversation
import com.wmt.app.domain.im.upsertConversations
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

    // --- Conversation list ---------------------------------------------------

    /** Page one, replacing what is held. Also corrects the badge from `unread_total`. */
    suspend fun refreshConversations(): Resource<Unit> {
        val result = call { api.conversations() }
        if (result is Resource.Success) {
            val page = result.data
            _state.update { state ->
                // Page one replaces the list. A conversation whose messages are held (one
                // that is open, or was) stays even if it is past page one, so its screen
                // keeps its header; paging further down merges it back in place.
                val fresh = page.data.map { it.toDomain() }
                val freshIds = fresh.map { it.id }.toSet()
                val kept = state.conversations.filter { it.id !in freshIds && it.id in state.messages }
                state.copy(
                    conversations = sortConversations(fresh + kept),
                    nextCursor = page.nextCursor,
                    listLoaded = true,
                    unreadTotal = page.unreadTotal,
                )
            }
        }
        return result.discard()
    }

    /** The next page, when there is one. */
    suspend fun loadMoreConversations(): Resource<Unit> {
        val cursor = _state.value.nextCursor ?: return Resource.Success(Unit)
        val result = call { api.conversations(cursor) }
        if (result is Resource.Success) {
            val page = result.data
            _state.update {
                it.copy(
                    conversations = upsertConversations(it.conversations, page.data.map { c -> c.toDomain() }),
                    nextCursor = page.nextCursor,
                    unreadTotal = page.unreadTotal,
                )
            }
        }
        return result.discard()
    }

    /** One conversation, fetched and stored. A 404 removes it locally. */
    suspend fun fetchConversation(id: Long): Resource<ImConversation> {
        val result = call { api.conversation(id) }
        when (result) {
            is Resource.Success -> store(result.data.toDomain())
            is Resource.Error -> if (result.error is AppError.NotFound) forget(id)
            is Resource.Loading -> Unit
        }
        return result.map { it.toDomain() }
    }

    // --- New chats ---------------------------------------------------------

    suspend fun searchContacts(query: String): Resource<List<ImContact>> =
        call { api.contacts(query.trim().ifEmpty { null }) }.map { page -> page.data.map { it.toDomain() } }

    /** The one direct conversation with [userId]: created now (201) or found (200). */
    suspend fun startDirect(userId: Long): Resource<ImConversation> =
        call { api.createConversation(ImCreateConversationRequest(type = "direct", userId = userId)) }
            .map { it.toDomain().also(::store) }

    suspend fun createGroup(name: String, userIds: List<Long>): Resource<ImConversation> =
        call {
            api.createConversation(
                ImCreateConversationRequest(type = "group", name = name.trim(), userIds = userIds),
            )
        }.map { it.toDomain().also(::store) }

    // --- Local state -------------------------------------------------------

    /** Replaces the stored copy of a conversation (or adds it). */
    fun store(conversation: ImConversation) {
        _state.update { it.copy(conversations = upsertConversation(it.conversations, conversation)) }
    }

    /** Drops a conversation and its messages: it is gone, or this person left it. */
    fun forget(conversationId: Long) {
        _state.update {
            it.copy(
                conversations = it.conversations.filterNot { c -> c.id == conversationId },
                messages = it.messages - conversationId,
            )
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

internal fun <T, R> Resource<T>.map(transform: (T) -> R): Resource<R> = when (this) {
    is Resource.Success -> Resource.Success(transform(data))
    is Resource.Error -> Resource.Error(error)
    is Resource.Loading -> Resource.Loading()
}

internal fun <T> Resource<T>.discard(): Resource<Unit> = map { }

/** The one 403 that means "no chat for this person at all". */
fun AppError.isImNotEnabled(): Boolean =
    this is AppError.Forbidden && code == IM_NOT_ENABLED

const val IM_NOT_ENABLED = "im_not_enabled"
const val ATTACHMENT_EXPIRED = "attachment_expired"
