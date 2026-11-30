package com.wmt.app.ui.messages

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wmt.app.data.repository.ImRepository
import com.wmt.app.domain.im.ImConversation
import com.wmt.app.domain.im.ImMe
import com.wmt.app.domain.im.activeTypers
import com.wmt.app.domain.im.typingLabel
import com.wmt.app.util.Resource
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class MessagesUiState(
    val me: ImMe? = null,
    val conversations: List<ImConversation> = emptyList(),
    /** First load, before anything is on screen. */
    val loading: Boolean = true,
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val hasMore: Boolean = false,
    val error: String? = null,
    /** "Ana is typing…" per conversation id, shown in place of the preview. */
    val typing: Map<Long, String> = emptyMap(),
)

private data class ListFlags(
    val refreshing: Boolean = false,
    val loadingMore: Boolean = false,
    val error: String? = null,
)

private const val CLOCK_MS = 1_000L

@HiltViewModel
class MessagesViewModel @Inject constructor(
    private val repository: ImRepository,
) : ViewModel() {

    private val flags = MutableStateFlow(ListFlags())

    private val clock = flow {
        while (true) {
            emit(System.currentTimeMillis())
            delay(CLOCK_MS)
        }
    }

    val uiState: StateFlow<MessagesUiState> = combine(repository.state, flags, clock) { im, f, now ->
        MessagesUiState(
            typing = im.typing.keys.mapNotNull { id ->
                typingLabel(im.typing.activeTypers(id, now))?.let { id to it }
            }.toMap(),
            me = im.me,
            conversations = im.conversations,
            loading = !im.listLoaded && f.error == null,
            refreshing = f.refreshing,
            loadingMore = f.loadingMore,
            hasMore = im.nextCursor != null,
            error = f.error,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MessagesUiState())

    init {
        // The session already loaded page one on foreground; this covers opening the
        // screen before that finished, or after it failed.
        if (!repository.state.value.listLoaded) load(refreshing = false)
    }

    fun refresh() = load(refreshing = true)

    private fun load(refreshing: Boolean) {
        viewModelScope.launch {
            flags.update { it.copy(refreshing = refreshing, error = null) }
            val result = repository.refreshConversations()
            flags.update {
                it.copy(
                    refreshing = false,
                    error = (result as? Resource.Error)?.error?.message,
                )
            }
        }
    }

    fun loadMore() {
        val current = flags.value
        if (current.loadingMore || repository.state.value.nextCursor == null) return
        viewModelScope.launch {
            flags.update { it.copy(loadingMore = true) }
            val result = repository.loadMoreConversations()
            flags.update {
                it.copy(loadingMore = false, error = (result as? Resource.Error)?.error?.message)
            }
        }
    }

    fun dismissError() = flags.update { it.copy(error = null) }
}
