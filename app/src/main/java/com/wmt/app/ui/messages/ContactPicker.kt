package com.wmt.app.ui.messages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.wmt.app.data.repository.ImRepository
import com.wmt.app.domain.im.ImContact
import com.wmt.app.domain.im.live
import com.wmt.app.util.Resource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class ContactSearchState(
    val query: String = "",
    val results: List<ImContact> = emptyList(),
    val searching: Boolean = true,
    val error: String? = null,
)

/**
 * The contact search behind every picker: `GET /api/im/contacts?q=…`, debounced by
 * [DEBOUNCE_MS] so a word typed quickly is one request. At most 20 come back, active
 * IM-enabled people other than me, matched by name or email.
 */
@OptIn(FlowPreview::class)
class ContactSearch(private val repository: ImRepository, scope: CoroutineScope) {
    private val query = MutableStateFlow("")
    private val _state = MutableStateFlow(ContactSearchState())

    /** Results as they are now: presence and custom status changes since the search apply. */
    val state: StateFlow<ContactSearchState> = combine(_state, repository.state) { search, im ->
        search.copy(results = search.results.map { it.live(im) })
    }.stateIn(scope, SharingStarted.Eagerly, ContactSearchState())

    init {
        scope.launch {
            query.debounce(DEBOUNCE_MS).distinctUntilChanged().collectLatest { q ->
                _state.update { it.copy(searching = true) }
                when (val result = repository.searchContacts(q)) {
                    is Resource.Success -> _state.update {
                        it.copy(results = result.data, searching = false, error = null)
                    }
                    is Resource.Error -> _state.update {
                        it.copy(searching = false, error = result.error.message)
                    }
                    is Resource.Loading -> Unit
                }
            }
        }
    }

    fun setQuery(value: String) {
        _state.update { it.copy(query = value) }
        query.value = value
    }

    private companion object {
        const val DEBOUNCE_MS = 300L
    }
}

@Composable
fun ContactSearchField(query: String, onQueryChange: (String) -> Unit, modifier: Modifier = Modifier) {
    OutlinedTextField(
        value = query,
        onValueChange = onQueryChange,
        placeholder = { Text("Search by name or email") },
        leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
        singleLine = true,
        modifier = modifier.fillMaxWidth(),
    )
}

/** One person in a picker; [selected] non-null shows a checkbox (multi-select). */
@Composable
fun ContactRow(
    contact: ImContact,
    onClick: () -> Unit,
    selected: Boolean? = null,
    enabled: Boolean = true,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PersonAvatar(contact.id, contact.name, contact.avatarUrl, contact.status)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Text(contact.name, style = MaterialTheme.typography.bodyLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            contact.position?.takeIf { it.isNotBlank() }?.let {
                Text(
                    it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            CustomStatusLine(contact.customStatus)
        }
        if (selected != null) {
            Checkbox(checked = selected, onCheckedChange = { onClick() }, enabled = enabled)
        }
    }
}
