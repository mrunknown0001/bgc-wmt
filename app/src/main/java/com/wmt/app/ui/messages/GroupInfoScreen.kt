package com.wmt.app.ui.messages

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ExitToApp
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.PersonAdd
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wmt.app.domain.im.ImContact
import com.wmt.app.domain.im.ImMember
import com.wmt.app.domain.im.ImRole
import com.wmt.app.ui.components.WmtTopAppBar

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GroupInfoScreen(
    onBack: () -> Unit,
    onLeft: () -> Unit,
    viewModel: GroupInfoViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    var addingPeople by rememberSaveable { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is GroupInfoEvent.Announce -> snackbarHostState.showSnackbar(event.message)
                GroupInfoEvent.Left -> onLeft()
                is GroupInfoEvent.Gone -> {
                    Toast.makeText(context, event.message, Toast.LENGTH_LONG).show()
                    onLeft()
                }
                GroupInfoEvent.Added -> addingPeople = false
            }
        }
    }

    Scaffold(
        topBar = {
            WmtTopAppBar(
                title = "Group info",
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        val conversation = state.conversation
        val controls = state.controls
        if (conversation == null || controls == null) {
            Box(
                Modifier
                    .padding(padding)
                    .fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) { CircularProgressIndicator() }
            return@Scaffold
        }

        LazyColumn(
            Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            item(key = "header") { GroupHeader(state, viewModel) }
            item(key = "members-title") {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 8.dp, top = 16.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${conversation.memberCount} members",
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.weight(1f),
                    )
                    if (controls.addPeople) {
                        TextButton(onClick = {
                            viewModel.clearPickerError()
                            addingPeople = true
                        }) {
                            Icon(Icons.Default.PersonAdd, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text("Add people")
                        }
                    }
                }
            }
            items(state.members, key = { it.id }) { member ->
                MemberRow(
                    member = member,
                    isMe = member.id == state.meId,
                    canManage = controls.manageMembers && !state.busy,
                    onSetRole = { role -> viewModel.setRole(member, role) },
                    onRemove = { viewModel.remove(member) },
                )
            }
            if (controls.leave) {
                item(key = "leave") {
                    HorizontalDivider(Modifier.padding(top = 8.dp))
                    LeaveButton(enabled = !state.busy, onLeave = viewModel::leave)
                }
            }
        }
    }

    if (addingPeople) {
        AddPeopleDialog(
            viewModel = viewModel,
            exclude = state.members.map { it.id }.toSet(),
            roomFor = state.roomFor,
            busy = state.busy,
            error = state.pickerError,
            onDismiss = { addingPeople = false },
        )
    }
}

@Composable
private fun GroupHeader(state: GroupInfoUiState, viewModel: GroupInfoViewModel) {
    val conversation = state.conversation ?: return
    val controls = state.controls ?: return
    var renaming by rememberSaveable { mutableStateOf(false) }
    var confirmRemovePicture by rememberSaveable { mutableStateOf(false) }
    val pickPicture = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        uri?.let { viewModel.setPicture(it.toString()) }
    }

    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 24.dp, start = 16.dp, end = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        ConversationAvatar(conversation, size = 96.dp)
        Spacer(Modifier.height(12.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                conversation.name,
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
            )
            if (controls.rename) {
                IconButton(onClick = { renaming = true }) {
                    Icon(Icons.Default.Edit, contentDescription = "Rename group")
                }
            }
        }
        if (controls.changePicture) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { pickPicture.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
                    enabled = !state.busy,
                ) { Text("Change picture") }
                if (controls.removePicture) {
                    TextButton(onClick = { confirmRemovePicture = true }, enabled = !state.busy) {
                        Text("Remove picture")
                    }
                }
            }
        }
        state.avatarError?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        state.nameError?.takeIf { !renaming }?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
    }

    if (renaming) {
        var name by rememberSaveable { mutableStateOf(conversation.name) }
        AlertDialog(
            onDismissRequest = { renaming = false },
            title = { Text("Rename group") },
            text = {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    singleLine = true,
                    isError = state.nameError != null,
                    supportingText = state.nameError?.let { { Text(it) } },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        viewModel.rename(name)
                        renaming = false
                    },
                    enabled = name.isNotBlank() && name.trim() != conversation.name,
                ) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { renaming = false }) { Text("Cancel") } },
        )
    }

    if (confirmRemovePicture) {
        AlertDialog(
            onDismissRequest = { confirmRemovePicture = false },
            title = { Text("Remove the group picture?") },
            text = { Text("The group will show its initials instead.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemovePicture = false
                    viewModel.removePicture()
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { confirmRemovePicture = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun MemberRow(
    member: ImMember,
    isMe: Boolean,
    canManage: Boolean,
    onSetRole: (ImRole) -> Unit,
    onRemove: () -> Unit,
) {
    var menuOpen by remember { mutableStateOf(false) }
    var confirmRemove by rememberSaveable { mutableStateOf(false) }
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 4.dp, top = 8.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        PersonAvatar(member.id, member.name, member.avatarUrl, member.status)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    if (isMe) "${member.name} (you)" else member.name,
                    style = MaterialTheme.typography.bodyLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (member.role == ImRole.ADMIN) {
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Admin",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onPrimaryContainer,
                        modifier = Modifier
                            .background(MaterialTheme.colorScheme.primaryContainer, RoundedCornerShape(50))
                            .padding(horizontal = 8.dp, vertical = 2.dp),
                    )
                }
            }
            CustomStatusLine(member.customStatus)
        }
        if (canManage) {
            Box {
                IconButton(onClick = { menuOpen = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "Manage ${member.name}")
                }
                DropdownMenu(expanded = menuOpen, onDismissRequest = { menuOpen = false }) {
                    if (member.role == ImRole.ADMIN) {
                        DropdownMenuItem(text = { Text("Remove admin") }, onClick = {
                            menuOpen = false
                            onSetRole(ImRole.MEMBER)
                        })
                    } else {
                        DropdownMenuItem(text = { Text("Make admin") }, onClick = {
                            menuOpen = false
                            onSetRole(ImRole.ADMIN)
                        })
                    }
                    DropdownMenuItem(text = { Text("Remove from group") }, onClick = {
                        menuOpen = false
                        confirmRemove = true
                    })
                }
            }
        }
    }

    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text(if (isMe) "Remove yourself?" else "Remove ${member.name}?") },
            text = { Text("They will no longer see this group's messages.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = false
                    onRemove()
                }) { Text("Remove") }
            },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun LeaveButton(enabled: Boolean, onLeave: () -> Unit) {
    var confirm by rememberSaveable { mutableStateOf(false) }
    TextButton(
        onClick = { confirm = true },
        enabled = enabled,
        modifier = Modifier.padding(8.dp),
    ) {
        Icon(Icons.AutoMirrored.Filled.ExitToApp, contentDescription = null, tint = MaterialTheme.colorScheme.error)
        Spacer(Modifier.width(8.dp))
        Text("Leave group", color = MaterialTheme.colorScheme.error)
    }
    if (confirm) {
        AlertDialog(
            onDismissRequest = { confirm = false },
            title = { Text("Leave this group?") },
            text = { Text("You will stop getting its messages. Someone will need to add you back.") },
            confirmButton = {
                TextButton(onClick = {
                    confirm = false
                    onLeave()
                }) { Text("Leave") }
            },
            dismissButton = { TextButton(onClick = { confirm = false }) { Text("Cancel") } },
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddPeopleDialog(
    viewModel: GroupInfoViewModel,
    exclude: Set<Long>,
    roomFor: Int,
    busy: Boolean,
    error: String?,
    onDismiss: () -> Unit,
) {
    val search by viewModel.search.state.collectAsStateWithLifecycle()
    var selected by remember { mutableStateOf(listOf<ImContact>()) }
    val candidates = search.results.filterNot { it.id in exclude }

    Dialog(onDismissRequest = onDismiss, properties = DialogProperties(usePlatformDefaultWidth = false)) {
        Scaffold(
            topBar = {
                WmtTopAppBar(
                    title = "Add people",
                    navigationIcon = {
                        IconButton(onClick = onDismiss) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Close")
                        }
                    },
                )
            },
        ) { padding ->
            Column(
                Modifier
                    .padding(padding)
                    .fillMaxSize(),
            ) {
                ContactSearchField(
                    query = search.query,
                    onQueryChange = viewModel.search::setQuery,
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                )
                Text(
                    "${selected.size} of $roomFor people",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(horizontal = 16.dp),
                )
                error?.let {
                    Text(
                        it,
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
                LazyColumn(Modifier.weight(1f)) {
                    items(candidates, key = { it.id }) { contact ->
                        val isSelected = selected.any { it.id == contact.id }
                        ContactRow(
                            contact = contact,
                            selected = isSelected,
                            enabled = !busy && (isSelected || selected.size < roomFor),
                            onClick = {
                                selected = if (isSelected) selected.filterNot { it.id == contact.id } else selected + contact
                            },
                        )
                    }
                }
                Button(
                    onClick = { viewModel.addPeople(selected) },
                    enabled = !busy && selected.isNotEmpty(),
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                ) { Text(if (busy) "Adding…" else "Add") }
            }
        }
    }
}
