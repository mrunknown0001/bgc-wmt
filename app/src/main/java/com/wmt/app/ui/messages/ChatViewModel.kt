package com.wmt.app.ui.messages

import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wmt.app.data.repository.ImNotice
import com.wmt.app.data.repository.ImRepository
import com.wmt.app.domain.im.ImConversation
import com.wmt.app.domain.im.ImMe
import com.wmt.app.domain.im.ImMessage
import com.wmt.app.domain.im.canDelete
import com.wmt.app.domain.im.canEdit
import com.wmt.app.domain.im.wrapSelection
import com.wmt.app.util.AppError
import com.wmt.app.util.Resource
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.Instant
import javax.inject.Inject

data class ChatUiState(
    val conversationId: Long = 0,
    val conversation: ImConversation? = null,
    val me: ImMe? = null,
    /** Oldest first. */
    val messages: List<ImMessage> = emptyList(),
    val hasOlder: Boolean = true,
    val loading: Boolean = true,
    val loadingOlder: Boolean = false,
    /** A failure with nothing yet on screen. */
    val error: String? = null,
)

/** The composer: what is typed, and whether it is editing a sent message. */
data class ComposerState(
    val text: TextFieldValue = TextFieldValue(""),
    /** The message being edited, or null when composing a new one. */
    val editing: ImMessage? = null,
    val saving: Boolean = false,
)

/** What the long-press menu offers on a message. */
data class MessageActions(val copy: Boolean, val edit: Boolean, val delete: Boolean) {
    val any: Boolean get() = copy || edit || delete
}

sealed interface ChatEvent {
    data class Announce(val message: String) : ChatEvent

    /** The conversation is gone for me; the screen closes with [message]. */
    data class Close(val message: String) : ChatEvent
}

private data class LoadFlags(val loading: Boolean = true, val loadingOlder: Boolean = false, val error: String? = null)

@HiltViewModel
class ChatViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: ImRepository,
) : ViewModel() {

    val conversationId: Long = checkNotNull(savedStateHandle.get<Long>("conversationId"))

    private val flags = MutableStateFlow(LoadFlags())

    val uiState: StateFlow<ChatUiState> = combine(repository.state, flags) { im, f ->
        val held = im.messages[conversationId]
        ChatUiState(
            conversationId = conversationId,
            conversation = im.conversation(conversationId),
            me = im.me,
            messages = held?.items.orEmpty(),
            hasOlder = held?.hasOlder ?: true,
            loading = f.loading && held == null,
            loadingOlder = f.loadingOlder,
            error = f.error,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ChatUiState(conversationId = conversationId))

    private val _composer = MutableStateFlow(ComposerState())
    val composer: StateFlow<ComposerState> = _composer.asStateFlow()

    private val _events = Channel<ChatEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    init {
        viewModelScope.launch {
            repository.notices.collect { notice ->
                if (notice is ImNotice.ConversationGone && notice.conversationId == conversationId) {
                    _events.send(ChatEvent.Close(notice.message))
                }
            }
        }
        load()
    }

    fun load() {
        viewModelScope.launch {
            flags.update { it.copy(loading = true, error = null) }
            if (repository.state.value.conversation(conversationId) == null) {
                val result = repository.fetchConversation(conversationId)
                if (result is Resource.Error && result.error !is AppError.NotFound) {
                    flags.update { it.copy(loading = false, error = result.error.message) }
                    return@launch
                }
            }
            val result = repository.loadLatest(conversationId)
            flags.update {
                it.copy(
                    loading = false,
                    error = (result as? Resource.Error)?.error?.takeUnless { e -> e is AppError.NotFound }?.message,
                )
            }
        }
    }

    fun loadOlder() {
        val state = uiState.value
        if (flags.value.loadingOlder || !state.hasOlder || state.messages.isEmpty()) return
        viewModelScope.launch {
            flags.update { it.copy(loadingOlder = true) }
            val result = repository.loadOlder(conversationId)
            flags.update { it.copy(loadingOlder = false) }
            if (result is Resource.Error && result.error !is AppError.NotFound) {
                _events.send(ChatEvent.Announce(result.error.message))
            }
        }
    }

    // --- Composer ----------------------------------------------------------

    fun onTextChange(value: TextFieldValue) = _composer.update { it.copy(text = value) }

    /** Bold, Italic, Strikethrough or Code on the selection (or an empty pair at the cursor). */
    fun format(action: FormatAction) = _composer.update { state ->
        val value = state.text
        val wrapped = wrapSelection(value.text, value.selection.min, value.selection.max, action.marker)
        state.copy(text = TextFieldValue(wrapped.text, TextRange(wrapped.selectionStart, wrapped.selectionEnd)))
    }

    /** Sends what is typed as a new message, or saves the edit. */
    fun submit() {
        val state = _composer.value
        val editing = state.editing
        if (editing != null) {
            saveEdit(editing, state.text.text)
            return
        }
        val text = state.text.text
        if (text.isBlank()) return
        if (text.length > maxBodyLength()) return
        repository.send(conversationId, text)
        _composer.update { it.copy(text = TextFieldValue("")) }
    }

    fun maxBodyLength(): Int = repository.state.value.me?.limits?.maxBodyLength?.takeIf { it > 0 } ?: Int.MAX_VALUE

    // --- Message actions ---------------------------------------------------

    /** What the long-press menu offers, worked out now (the edit window moves). */
    fun actionsFor(message: ImMessage, now: Instant = Instant.now()): MessageActions {
        val me = repository.state.value.me
        return MessageActions(
            copy = !message.body.isNullOrEmpty() && !message.deleted,
            edit = me != null && canEdit(message, me.id, now, me.limits.editWindowMinutes),
            delete = canDelete(message, me?.id),
        )
    }

    fun startEdit(message: ImMessage) {
        val body = message.body ?: return
        _composer.value = ComposerState(text = TextFieldValue(body, TextRange(body.length)), editing = message)
    }

    fun cancelEdit() {
        _composer.value = ComposerState()
    }

    private fun saveEdit(message: ImMessage, body: String) {
        val id = message.id ?: return
        if (body.isBlank() || _composer.value.saving) return
        if (body == message.body) {
            cancelEdit()
            return
        }
        viewModelScope.launch {
            _composer.update { it.copy(saving = true) }
            val result = repository.edit(conversationId, id, body)
            // Either way the composer goes back to a new message: on success the bubble
            // shows the edit, on a refusal it keeps the text it had and the reason is said.
            _composer.value = ComposerState()
            if (result is Resource.Error && result.error !is AppError.NotFound) {
                _events.send(ChatEvent.Announce(result.error.message))
            }
        }
    }

    fun delete(message: ImMessage) {
        val id = message.id ?: return
        viewModelScope.launch {
            val result = repository.delete(conversationId, id)
            if (result is Resource.Error && result.error !is AppError.NotFound) {
                _events.send(ChatEvent.Announce(result.error.message))
            }
        }
    }

    fun retry(message: ImMessage) {
        message.clientUuid?.let { repository.retry(conversationId, it) }
    }

    fun discard(message: ImMessage) {
        message.clientUuid?.let { repository.discard(conversationId, it) }
    }
}
