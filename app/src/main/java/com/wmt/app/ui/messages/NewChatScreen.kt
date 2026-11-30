package com.wmt.app.ui.messages

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.GroupAdd
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material.icons.filled.Close
import com.wmt.app.data.repository.ImRepository
import com.wmt.app.domain.im.ImContact
import com.wmt.app.ui.common.refusalToAnnounce
import com.wmt.app.ui.components.WmtTopAppBar
import com.wmt.app.util.AppError
import com.wmt.app.util.Resource
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class NewChatUiState(
    val groupMode: Boolean = false,
    val selected: List<ImContact> = emptyList(),
    val groupName: String = "",
    /** At most this many others: the group holds [ImLimits.groupMaxMembers] with me. */
    val maxSelection: Int = 0,
    val busy: Boolean = false,
    /** A 422 on user_id / user_ids, shown under the picker. */
    val pickerError: String? = null,
    val nameError: String? = null,
)

@HiltViewModel
class NewChatViewModel @Inject constructor(
    private val repository: ImRepository,
) : ViewModel() {

    val search = ContactSearch(repository, viewModelScope)

    private val _state = MutableStateFlow(
        NewChatUiState(maxSelection = ((repository.state.value.me?.limits?.groupMaxMembers ?: 1) - 1).coerceAtLeast(0)),
    )
    val uiState: StateFlow<NewChatUiState> = _state.asStateFlow()

    private val _opened = Channel<Long>(Channel.BUFFERED)
    /** The conversation to open once it exists. */
    val opened = _opened.receiveAsFlow()

    private val _announcements = Channel<String>(Channel.BUFFERED)
    val announcements = _announcements.receiveAsFlow()

    fun setGroupMode(on: Boolean) = _state.update { it.copy(groupMode = on, pickerError = null, nameError = null) }

    fun setGroupName(value: String) = _state.update { it.copy(groupName = value, nameError = null) }

    fun toggle(contact: ImContact) = _state.update { state ->
        val already = state.selected.any { it.id == contact.id }
        when {
            already -> state.copy(selected = state.selected.filterNot { it.id == contact.id }, pickerError = null)
            state.selected.size >= state.maxSelection -> state
            else -> state.copy(selected = state.selected + contact, pickerError = null)
        }
    }

    /** Direct: one tap opens the one conversation with that person, new or existing. */
    fun startDirect(contact: ImContact) {
        if (_state.value.busy) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, pickerError = null) }
            handle(repository.startDirect(contact.id))
        }
    }

    fun createGroup() {
        val state = _state.value
        if (state.busy || state.selected.isEmpty() || state.groupName.isBlank()) return
        viewModelScope.launch {
            _state.update { it.copy(busy = true, pickerError = null, nameError = null) }
            handle(repository.createGroup(state.groupName, state.selected.map { it.id }))
        }
    }

    private suspend fun handle(result: Resource<com.wmt.app.domain.im.ImConversation>) {
        when (result) {
            is Resource.Success -> {
                _state.update { it.copy(busy = false) }
                _opened.send(result.data.id)
            }
            is Resource.Error -> {
                val error = result.error
                val fields = (error as? AppError.Validation)?.fieldErrors.orEmpty()
                val pickerKey = fields.keys.firstOrNull { it == "user_id" || it.startsWith("user_ids") }
                _state.update {
                    it.copy(
                        busy = false,
                        pickerError = pickerKey?.let { key -> fields[key]?.firstOrNull() },
                        nameError = fields["name"]?.firstOrNull(),
                    )
                }
                val shown = setOfNotNull(pickerKey, "name".takeIf { fields.containsKey("name") })
                refusalToAnnounce(error, shown)?.let { _announcements.send(it) }
            }
            is Resource.Loading -> Unit
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NewChatScreen(
    onBack: () -> Unit,
    onOpenConversation: (Long) -> Unit,
    viewModel: NewChatViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val search by viewModel.search.state.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(Unit) { viewModel.opened.collect(onOpenConversation) }
    LaunchedEffect(Unit) { viewModel.announcements.collect { snackbarHostState.showSnackbar(it) } }

    Scaffold(
        topBar = {
            WmtTopAppBar(
                title = if (state.groupMode) "New group" else "New chat",
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilterChip(
                    selected = !state.groupMode,
                    onClick = { viewModel.setGroupMode(false) },
                    label = { Text("Direct") },
                )
                FilterChip(
                    selected = state.groupMode,
                    onClick = { viewModel.setGroupMode(true) },
                    label = { Text("New group") },
                    leadingIcon = { Icon(Icons.Default.GroupAdd, contentDescription = null) },
                )
            }

            if (state.groupMode) {
                OutlinedTextField(
                    value = state.groupName,
                    onValueChange = viewModel::setGroupName,
                    label = { Text("Group name") },
                    singleLine = true,
                    isError = state.nameError != null,
                    supportingText = state.nameError?.let { { Text(it) } },
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                )
                if (state.selected.isNotEmpty()) {
                    Row(
                        Modifier
                            .horizontalScroll(rememberScrollState())
                            .padding(horizontal = 16.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        state.selected.forEach { contact ->
                            InputChip(
                                selected = true,
                                onClick = { viewModel.toggle(contact) },
                                label = { Text(contact.name) },
                                trailingIcon = {
                                    Icon(Icons.Default.Close, contentDescription = "Remove ${contact.name}")
                                },
                            )
                        }
                    }
                }
                Text(
                    "${state.selected.size} of ${state.maxSelection} people",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }

            ContactSearchField(
                query = search.query,
                onQueryChange = viewModel.search::setQuery,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
            )
            state.pickerError?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
            }

            Box(Modifier.weight(1f)) {
                when {
                    search.searching && search.results.isEmpty() ->
                        CircularProgressIndicator(Modifier.align(Alignment.Center))
                    search.error != null && search.results.isEmpty() -> Text(
                        search.error.orEmpty(),
                        color = MaterialTheme.colorScheme.error,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                    )
                    search.results.isEmpty() -> Text(
                        "No one matches.",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier
                            .align(Alignment.Center)
                            .padding(24.dp),
                    )
                    else -> LazyColumn(Modifier.fillMaxSize()) {
                        items(search.results, key = { it.id }) { contact ->
                            if (state.groupMode) {
                                val selected = state.selected.any { it.id == contact.id }
                                ContactRow(
                                    contact = contact,
                                    onClick = { viewModel.toggle(contact) },
                                    selected = selected,
                                    enabled = !state.busy && (selected || state.selected.size < state.maxSelection),
                                )
                            } else {
                                ContactRow(
                                    contact = contact,
                                    onClick = { viewModel.startDirect(contact) },
                                    enabled = !state.busy,
                                )
                            }
                        }
                    }
                }
            }

            if (state.groupMode) {
                Button(
                    onClick = viewModel::createGroup,
                    enabled = !state.busy && state.selected.isNotEmpty() && state.groupName.isNotBlank(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                ) {
                    Text(if (state.busy) "Creating…" else "Create group")
                }
            }
        }
    }
}
