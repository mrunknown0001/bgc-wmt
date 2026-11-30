package com.wmt.app.ui.messages

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.EmojiEmotions
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.wmt.app.data.repository.ImRepository
import com.wmt.app.domain.im.CUSTOM_STATUS_MAX_TEXT
import com.wmt.app.domain.im.CUSTOM_STATUS_PRESETS
import com.wmt.app.domain.im.ImMe
import com.wmt.app.domain.im.Presence
import com.wmt.app.util.AppError
import com.wmt.app.util.Resource
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

data class StatusSheetState(
    val me: ImMe? = null,
    val busy: Boolean = false,
    val emojiError: String? = null,
    val textError: String? = null,
    /** A refusal with no field to sit under. */
    val error: String? = null,
)

private data class StatusFlags(
    val busy: Boolean = false,
    val emojiError: String? = null,
    val textError: String? = null,
    val error: String? = null,
)

@HiltViewModel
class StatusViewModel @Inject constructor(
    private val repository: ImRepository,
) : ViewModel() {

    private val flags = MutableStateFlow(StatusFlags())

    val uiState: StateFlow<StatusSheetState> = combine(repository.state.map { it.me }, flags) { me, f ->
        StatusSheetState(me, f.busy, f.emojiError, f.textError, f.error)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), StatusSheetState(repository.state.value.me))

    fun setStatus(status: Presence) {
        viewModelScope.launch {
            flags.update { it.copy(busy = true, error = null) }
            val result = repository.setStatus(status)
            flags.update { it.copy(busy = false, error = (result as? Resource.Error)?.error?.message) }
        }
    }

    /** Saves the custom status; both null (or blank) clears it. */
    fun saveCustomStatus(emoji: String?, text: String?, onSaved: () -> Unit = {}) {
        viewModelScope.launch {
            flags.update { StatusFlags(busy = true) }
            when (val result = repository.setCustomStatus(emoji, text)) {
                is Resource.Success -> {
                    flags.value = StatusFlags()
                    onSaved()
                }
                is Resource.Error -> {
                    val fields = (result.error as? AppError.Validation)?.fieldErrors.orEmpty()
                    val emojiError = fields["emoji"]?.firstOrNull()
                    val textError = fields["text"]?.firstOrNull()
                    flags.value = StatusFlags(
                        emojiError = emojiError,
                        textError = textError,
                        error = if (emojiError == null && textError == null) result.error.message else null,
                    )
                }
                is Resource.Loading -> Unit
            }
        }
    }

    fun clearErrors() = flags.update { it.copy(emojiError = null, textError = null, error = null) }
}

/** My avatar with my presence dot: the way into the status sheet. */
@Composable
fun MyStatusAction(me: ImMe?, onClick: () -> Unit) {
    if (me == null) return
    IconButton(
        onClick = onClick,
        modifier = Modifier.clearAndSetSemantics { contentDescription = "Your status: ${me.status.choiceLabel()}" },
    ) {
        PersonAvatar(me.id, me.name, avatarUrl = null, presence = me.effectiveStatus, size = 28.dp)
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun StatusSheet(onDismiss: () -> Unit, viewModel: StatusViewModel = hiltViewModel()) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val me = state.me ?: return

    // The fields start from the saved status, and follow it when another device changes it.
    var emoji by remember(me.customStatus) { mutableStateOf(me.customStatus?.emoji.orEmpty()) }
    var text by remember(me.customStatus) { mutableStateOf(me.customStatus?.text.orEmpty()) }
    var picking by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { viewModel.clearErrors() }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .verticalScroll(rememberScrollState())
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
        ) {
            Text(
                "Status",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 24.dp, vertical = 8.dp),
            )
            PRESENCE_CHOICES.forEach { choice ->
                Row(
                    Modifier
                        .fillMaxWidth()
                        .selectable(
                            selected = me.status == choice,
                            enabled = !state.busy,
                            role = Role.RadioButton,
                            onClick = { viewModel.setStatus(choice) },
                        )
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    RadioButton(selected = me.status == choice, onClick = null)
                    Spacer(Modifier.width(8.dp))
                    PresenceDot(choice)
                    Spacer(Modifier.width(10.dp))
                    Column {
                        Text(choice.choiceLabel(), style = MaterialTheme.typography.bodyLarge)
                        choice.hint()?.let {
                            Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }

            HorizontalDivider(Modifier.padding(vertical = 12.dp))

            Text(
                "Custom status",
                style = MaterialTheme.typography.titleSmall,
                modifier = Modifier.padding(horizontal = 24.dp),
            )
            Row(
                Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                verticalAlignment = Alignment.Top,
            ) {
                OutlinedButton(
                    onClick = { picking = !picking },
                    modifier = Modifier.size(56.dp),
                    contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp),
                ) {
                    if (emoji.isEmpty()) {
                        Icon(Icons.Outlined.EmojiEmotions, contentDescription = "Choose an emoji")
                    } else {
                        Text(emoji, fontSize = 22.sp, modifier = Modifier.clearAndSetSemantics { contentDescription = "Emoji $emoji" })
                    }
                }
                Spacer(Modifier.width(8.dp))
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= CUSTOM_STATUS_MAX_TEXT) text = it },
                    placeholder = { Text("What's your status?") },
                    singleLine = true,
                    isError = state.textError != null,
                    supportingText = { Text(state.textError ?: "${text.length} / $CUSTOM_STATUS_MAX_TEXT") },
                    modifier = Modifier.weight(1f),
                )
            }
            state.emojiError?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 24.dp),
                )
            }
            if (picking) {
                FlowRow(Modifier.padding(horizontal = 16.dp)) {
                    EMOJI_CHOICES.forEach { choice ->
                        TextButton(onClick = {
                            emoji = choice
                            picking = false
                        }) { Text(choice, fontSize = 22.sp) }
                    }
                    TextButton(onClick = {
                        emoji = ""
                        picking = false
                    }) { Text("None") }
                }
            }
            Row(
                Modifier.padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = { viewModel.saveCustomStatus(emoji, text) },
                    enabled = !state.busy,
                ) { Text("Save") }
                OutlinedButton(
                    onClick = { viewModel.saveCustomStatus(null, null) },
                    enabled = !state.busy && me.customStatus != null,
                ) { Text("Clear status") }
            }
            state.error?.let {
                Text(
                    it,
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.bodySmall,
                    modifier = Modifier.padding(horizontal = 24.dp, vertical = 4.dp),
                )
            }

            Spacer(Modifier.height(8.dp))
            FlowRow(
                Modifier.padding(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                CUSTOM_STATUS_PRESETS.forEach { preset ->
                    AssistChip(
                        onClick = { viewModel.saveCustomStatus(preset.emoji, preset.text) },
                        enabled = !state.busy,
                        label = { Text("${preset.emoji} ${preset.text}") },
                    )
                }
            }
        }
    }
}

private val PRESENCE_CHOICES = listOf(Presence.ONLINE, Presence.AWAY, Presence.DND, Presence.OFFLINE)

/** In the picker, offline is something you choose to look like. */
private fun Presence.choiceLabel(): String = if (this == Presence.OFFLINE) "Appear offline" else label

private fun Presence.hint(): String? = when (this) {
    Presence.DND -> "No push notifications for messages"
    Presence.OFFLINE -> "Others see you as offline"
    else -> null
}

/** A short, plain set; the keyboard's own emoji work in the text too. */
private val EMOJI_CHOICES = listOf(
    "😊", "😎", "🙂", "😴", "🤒", "🤔", "🎉", "🔥",
    "🌴", "🏠", "🏢", "🚗", "✈️", "📅", "📞", "💻",
    "🎯", "📚", "☕", "🍽️", "🏃", "🏖️", "🔕", "✅",
)
