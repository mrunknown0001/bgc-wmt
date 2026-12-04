package com.wmt.app.ui.messages

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Reply
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.AttachFile
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wmt.app.domain.im.ImAttachment
import com.wmt.app.domain.im.ImConversation
import com.wmt.app.domain.im.PendingFile
import com.wmt.app.domain.im.ImMessage
import com.wmt.app.domain.im.ImReplyQuote
import com.wmt.app.domain.im.ReceiptStatus
import com.wmt.app.domain.im.SendState
import com.wmt.app.domain.im.firstName
import com.wmt.app.domain.im.myNewestMessageId
import com.wmt.app.domain.im.receiptStatus
import com.wmt.app.domain.im.seenBy
import com.wmt.app.ui.components.ErrorView
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ChatScreen(
    onBack: () -> Unit,
    onOpenGroupInfo: (Long) -> Unit = {},
    viewModel: ChatViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val composer by viewModel.composer.collectAsStateWithLifecycle()
    val snackbarHostState = remember { SnackbarHostState() }
    val context = LocalContext.current
    var viewing by remember { mutableStateOf<ImAttachment?>(null) }
    val pickFiles = rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
        viewModel.addFiles(uris)
    }
    viewing?.let { attachment ->
        ImageViewer(attachment, onSave = viewModel::saveAttachment, onDismiss = { viewing = null })
    }

    LaunchedEffect(Unit) {
        viewModel.events.collect { event ->
            when (event) {
                is ChatEvent.Announce -> snackbarHostState.showSnackbar(event.message)
                is ChatEvent.Close -> {
                    Toast.makeText(context, event.message, Toast.LENGTH_LONG).show()
                    onBack()
                }
                is ChatEvent.OpenFile -> runCatching { context.startActivity(event.intent) }
                    .onFailure { snackbarHostState.showSnackbar("No app on this phone can open that file.") }
            }
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { ChatHeader(state.conversation, onOpenGroupInfo) },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        bottomBar = {
            Composer(
                typing = state.typing,
                state = composer,
                maxLength = viewModel.maxBodyLength(),
                onTextChange = viewModel::onTextChange,
                onFormat = viewModel::format,
                onSubmit = viewModel::submit,
                onCancelEdit = viewModel::cancelEdit,
                onCancelReply = viewModel::cancelReply,
                onAttach = { pickFiles.launch(arrayOf("image/*", "application/*", "text/*")) },
                onRemoveFile = viewModel::removeFile,
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        Box(
            Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            when {
                state.loading && state.messages.isEmpty() ->
                    CircularProgressIndicator(Modifier.align(Alignment.Center))
                state.error != null && state.messages.isEmpty() ->
                    ErrorView(message = state.error.orEmpty(), onRetry = viewModel::load)
                else -> MessageList(state, viewModel, onViewImage = { viewing = it })
            }
        }
    }
}

@Composable
private fun ChatHeader(conversation: ImConversation?, onOpenGroupInfo: (Long) -> Unit) {
    if (conversation == null) {
        Text("")
        return
    }
    val modifier = if (conversation.isGroup) Modifier.clickable { onOpenGroupInfo(conversation.id) } else Modifier
    Row(modifier, verticalAlignment = Alignment.CenterVertically) {
        ConversationAvatar(conversation, size = 36.dp)
        Spacer(Modifier.width(10.dp))
        Column {
            Text(
                conversation.name,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (conversation.isGroup) {
                Text(
                    "${conversation.memberCount} members",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    conversation.status?.let { presence ->
                        Text(
                            presence.label,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    if (conversation.customStatus != null) {
                        Text(
                            " · ",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        CustomStatusLine(conversation.customStatus)
                    }
                }
            }
        }
    }
}

@Composable
private fun MessageList(state: ChatUiState, viewModel: ChatViewModel, onViewImage: (ImAttachment) -> Unit) {
    val rows = remember(state.messages, state.unreadAfterId) {
        chatRows(state.messages, unreadAfterId = state.unreadAfterId)
    }
    // Newest at the bottom: the list runs reversed, so index 0 is the newest row and
    // older pages are appended at the far end without moving what is on screen.
    val reversed = remember(rows) { rows.asReversed() }
    val listState = rememberLazyListState()
    val isGroup = state.conversation?.isGroup == true
    val meId = state.me?.id
    val conversation = state.conversation
    val reactions = state.me?.limits?.reactions.orEmpty()
    val scope = rememberCoroutineScope()
    // A quote jumps to the message it answers; the list runs reversed.
    val onJumpTo: (Long) -> Unit = remember(rows) {
        { messageId ->
            val index = rows.indexOfFirst { it is ChatRow.Message && it.message.id == messageId }
            if (index >= 0) scope.launch { listState.animateScrollToItem(rows.size - 1 - index) }
        }
    }
    val newestMine = remember(state.messages, meId) { meId?.let { myNewestMessageId(state.messages, it) } }

    // Opened with unread: land on "New messages" rather than the bottom, once.
    var positioned by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(reversed.isNotEmpty()) {
        if (reversed.isEmpty() || positioned) return@LaunchedEffect
        val divider = reversed.indexOfFirst { it is ChatRow.UnreadDivider }
        if (divider > 0) listState.scrollToItem(divider)
        positioned = true
    }

    // Read receipts: resumed and scrolled to the newest message.
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val resumed by lifecycle.currentStateFlow.collectAsStateWithLifecycle()
    val atNewest by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 } }
    LaunchedEffect(resumed, atNewest, positioned) {
        viewModel.setVisibility(resumed.isAtLeast(Lifecycle.State.RESUMED), atNewest && positioned)
    }

    LaunchedEffect(listState) {
        snapshotFlow {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = listState.layoutInfo.totalItemsCount
            total > 0 && last >= total - OLDER_PREFETCH
        }.collect { nearTop -> if (nearTop) viewModel.loadOlder() }
    }

    // A new message at the bottom: follow it if the list was at the bottom, or if it is mine.
    val newest = state.messages.lastOrNull()
    val newestKey = newest?.let(::messageKey)
    var lastNewestKey by remember { mutableStateOf(newestKey) }
    LaunchedEffect(newestKey) {
        val wasAtBottom = listState.firstVisibleItemIndex <= 1
        val mine = newest?.sender?.id == meId
        if (newestKey != lastNewestKey && (wasAtBottom || mine)) listState.animateScrollToItem(0)
        lastNewestKey = newestKey
    }

    LazyColumn(
        state = listState,
        reverseLayout = true,
        modifier = Modifier.fillMaxSize(),
        verticalArrangement = Arrangement.spacedBy(2.dp),
    ) {
        items(reversed, key = { it.key }) { row ->
            when (row) {
                is ChatRow.Day -> DaySeparatorRow(row)
                ChatRow.UnreadDivider -> UnreadDividerRow()
                is ChatRow.Message -> {
                    val mine = row.message.sender?.id == meId && meId != null
                    MessageRow(
                        row = row,
                        isGroup = isGroup,
                        mine = mine,
                        receipt = if (mine && conversation != null && meId != null) {
                            receiptStatus(row.message, conversation, meId)
                        } else {
                            null
                        },
                        onViewImage = onViewImage,
                        reactions = reactions,
                        onJumpTo = onJumpTo,
                        seenBy = if (isGroup && conversation != null && meId != null &&
                            row.message.id != null && row.message.id == newestMine
                        ) {
                            seenBy(conversation, row.message.id, meId)
                        } else {
                            emptyList()
                        },
                        viewModel = viewModel,
                    )
                }
            }
        }
        if (state.loadingOlder) {
            item(key = "older") {
                Box(Modifier.fillMaxWidth().padding(12.dp), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(Modifier.size(20.dp))
                }
            }
        }
    }
}

@Composable
private fun DaySeparatorRow(row: ChatRow.Day) {
    Text(
        daySeparator(row.date),
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
    )
}

@Composable
private fun UnreadDividerRow() {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
        Text(
            "New messages",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
            modifier = Modifier.padding(horizontal = 8.dp),
        )
        HorizontalDivider(Modifier.weight(1f), color = MaterialTheme.colorScheme.primary)
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun MessageRow(
    row: ChatRow.Message,
    isGroup: Boolean,
    mine: Boolean,
    receipt: ReceiptStatus?,
    onViewImage: (ImAttachment) -> Unit,
    reactions: List<String>,
    onJumpTo: (Long) -> Unit,
    seenBy: List<String>,
    viewModel: ChatViewModel,
) {
    val message = row.message
    if (message.isSystem) {
        Text(
            message.body.orEmpty(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 32.dp, vertical = 6.dp),
        )
        return
    }

    var menuOpen by remember { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    val clipboard = LocalClipboardManager.current
    val showSender = isGroup && !mine && row.startsRun

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 12.dp, end = 12.dp, top = if (row.startsRun) 6.dp else 0.dp),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start,
        verticalAlignment = Alignment.Top,
    ) {
        if (isGroup && !mine) {
            Box(Modifier.width(36.dp)) {
                if (showSender) {
                    message.sender?.let { PersonAvatar(it.id, it.name, it.avatarUrl, presence = null, size = 28.dp) }
                }
            }
        }
        Column(horizontalAlignment = if (mine) Alignment.End else Alignment.Start) {
            if (showSender) {
                Text(
                    message.sender?.name.orEmpty(),
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 4.dp, bottom = 2.dp),
                )
            }
            Box {
                Bubble(
                    message = message,
                    mine = mine,
                    onViewImage = onViewImage,
                    onOpenFile = viewModel::openAttachment,
                    onSaveFile = viewModel::saveAttachment,
                    onJumpTo = onJumpTo,
                    modifier = Modifier.combinedClickable(
                        onClick = {},
                        onLongClick = { if (viewModel.actionsFor(message).any) menuOpen = true },
                        onLongClickLabel = "Message actions",
                    ),
                )
                MessageMenu(
                    expanded = menuOpen,
                    actions = if (menuOpen) viewModel.actionsFor(message) else null,
                    reactions = reactions,
                    onDismiss = { menuOpen = false },
                    onCopy = { clipboard.setText(AnnotatedString(message.body.orEmpty())) },
                    onReact = { viewModel.toggleReaction(message, it) },
                    onReply = { viewModel.startReply(message) },
                    onEdit = { viewModel.startEdit(message) },
                    onDelete = { confirmDelete = true },
                )
            }
            if (message.reactions.isNotEmpty() && !message.deleted) {
                ReactionChips(
                    message = message,
                    mineId = viewModel.meId(),
                    onToggle = { viewModel.toggleReaction(message, it) },
                )
            }
            when {
                message.sendState == SendState.FAILED -> FailedRow(
                    error = message.error,
                    onRetry = { viewModel.retry(message) },
                    onDiscard = { viewModel.discard(message) },
                )
                receipt != null && !message.deleted -> ReceiptTicks(receipt)
            }
            if (seenBy.isNotEmpty()) {
                Text(
                    "Seen by ${seenBy.joinToString(", ")}",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.padding(end = 4.dp, top = 2.dp),
                )
            }
        }
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("Delete for everyone?") },
            text = { Text("The message will be removed for everyone in this conversation.") },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    viewModel.delete(message)
                }) { Text("Delete") }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("Cancel") } },
        )
    }
}

@Composable
private fun Bubble(
    message: ImMessage,
    mine: Boolean,
    onViewImage: (ImAttachment) -> Unit,
    onOpenFile: (ImAttachment) -> Unit,
    onSaveFile: (ImAttachment) -> Unit,
    onJumpTo: (Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val container = if (mine) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.surfaceContainerHigh
    val content = if (mine) MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurface
    Surface(
        color = container,
        contentColor = content,
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.widthIn(max = 300.dp),
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            message.replyTo?.let { quote ->
                QuoteBlock(quote, content, onJump = { onJumpTo(quote.id) })
                Spacer(Modifier.height(4.dp))
            }
            // A deleted message has no attachments.
            if (!message.deleted) {
                if (message.attachments.isNotEmpty()) {
                    AttachmentList(message.attachments, content, onViewImage, onOpenFile, onSaveFile)
                } else if (message.pendingFiles.isNotEmpty()) {
                    PendingFilesList(message.pendingFiles, content)
                }
            }
            when {
                message.deleted -> Text(
                    "Message deleted",
                    fontStyle = FontStyle.Italic,
                    color = content.copy(alpha = MUTED),
                    style = MaterialTheme.typography.bodyLarge,
                )
                !message.body.isNullOrEmpty() -> MessageText(
                    body = message.body,
                    color = content,
                    linkColor = if (mine) content else MaterialTheme.colorScheme.primary,
                )
            }
            message.uploadProgress?.let { progress ->
                LinearProgressIndicator(
                    progress = { progress },
                    color = content,
                    trackColor = content.copy(alpha = 0.2f),
                    modifier = Modifier
                        .padding(top = 6.dp)
                        .widthIn(min = 120.dp),
                )
            }
            Spacer(Modifier.height(2.dp))
            BubbleFooter(message, content)
        }
    }
}

/** The short quote above a reply: who and what, or what became of it. */
@Composable
private fun QuoteBlock(quote: ImReplyQuote, content: androidx.compose.ui.graphics.Color, onJump: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(content.copy(alpha = 0.12f))
            .clickable(onClick = onJump)
            .padding(horizontal = 8.dp, vertical = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Box(
            Modifier
                .width(3.dp)
                .height(28.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(content.copy(alpha = 0.6f)),
        )
        Spacer(Modifier.width(8.dp))
        Column {
            Text(
                quote.sender?.name?.let(::firstName) ?: "Unknown",
                style = MaterialTheme.typography.labelSmall,
                fontWeight = FontWeight.Bold,
                color = content,
            )
            Text(
                when {
                    quote.deleted -> "Message deleted"
                    quote.body != null -> quote.body
                    quote.hasAttachments -> "Attachment"
                    else -> "Message deleted"
                },
                style = MaterialTheme.typography.bodySmall,
                color = content.copy(alpha = MUTED),
                fontStyle = if (quote.deleted) FontStyle.Italic else FontStyle.Normal,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

/** The chips under a bubble: each emoji, how many hold it, mine picked out. */
@Composable
private fun ReactionChips(message: ImMessage, mineId: Long?, onToggle: (String) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(4.dp),
        modifier = Modifier.padding(top = 2.dp),
    ) {
        for (reaction in message.reactions) {
            ReactionChip(
                emoji = reaction.emoji,
                count = reaction.count,
                mine = mineId != null && reaction.users.any { it.id == mineId },
                onClick = { onToggle(reaction.emoji) },
            )
        }
    }
}

@Composable
private fun ReactionChip(emoji: String, count: Int, mine: Boolean, onClick: () -> Unit) {
    val scheme = MaterialTheme.colorScheme
    Surface(
        color = if (mine) scheme.primaryContainer else scheme.surfaceContainerHigh,
        contentColor = if (mine) scheme.onPrimaryContainer else scheme.onSurfaceVariant,
        shape = RoundedCornerShape(12.dp),
        border = if (mine) BorderStroke(1.dp, scheme.primary) else null,
        modifier = Modifier.clickable(onClickLabel = "React $emoji", onClick = onClick),
    ) {
        Row(
            Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(emoji, style = MaterialTheme.typography.bodySmall)
            if (count > 1) {
                Spacer(Modifier.width(4.dp))
                Text(count.toString(), style = MaterialTheme.typography.labelSmall)
            }
        }
    }
}

@Composable
private fun ColumnScope.BubbleFooter(message: ImMessage, content: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.align(Alignment.End)) {
        if (message.edited && !message.deleted) {
            Text("edited", style = MaterialTheme.typography.labelSmall, color = content.copy(alpha = MUTED))
            Spacer(Modifier.width(6.dp))
        }
        val time = when {
            message.sendState == SendState.PENDING -> "Sending…"
            message.createdAt != null -> timeOfDay(message.createdAt)
            else -> ""
        }
        Text(time, style = MaterialTheme.typography.labelSmall, color = content.copy(alpha = MUTED))
    }
}

/**
 * One tick for sent, two for delivered, two in the accent colour for read. Under the
 * bubble rather than inside it: on my own (accent-coloured) bubble the read colour
 * would not show.
 */
@Composable
private fun ReceiptTicks(status: ReceiptStatus) {
    val (icon, tint) = when (status) {
        ReceiptStatus.SENDING -> Icons.Default.Schedule to MaterialTheme.colorScheme.onSurfaceVariant
        ReceiptStatus.FAILED -> Icons.Default.ErrorOutline to MaterialTheme.colorScheme.error
        ReceiptStatus.SENT -> Icons.Default.Done to MaterialTheme.colorScheme.onSurfaceVariant
        ReceiptStatus.DELIVERED -> Icons.Default.DoneAll to MaterialTheme.colorScheme.onSurfaceVariant
        ReceiptStatus.READ -> Icons.Default.DoneAll to MaterialTheme.colorScheme.primary
    }
    Icon(
        icon,
        contentDescription = status.label,
        tint = tint,
        modifier = Modifier
            .padding(end = 4.dp, top = 2.dp)
            .size(14.dp),
    )
}

@Composable
private fun FailedRow(error: String?, onRetry: () -> Unit, onDiscard: () -> Unit) {
    Column(horizontalAlignment = Alignment.End) {
        Text(
            error ?: "Not sent.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.error,
        )
        Row {
            TextButton(onClick = onRetry) { Text("Retry") }
            TextButton(onClick = onDiscard) { Text("Discard") }
        }
    }
}

@Composable
private fun MessageMenu(
    expanded: Boolean,
    actions: MessageActions?,
    reactions: List<String>,
    onDismiss: () -> Unit,
    onCopy: () -> Unit,
    onReact: (String) -> Unit,
    onReply: () -> Unit,
    onEdit: () -> Unit,
    onDelete: () -> Unit,
) {
    DropdownMenu(expanded = expanded && actions != null, onDismissRequest = onDismiss) {
        if (actions == null) return@DropdownMenu
        if (actions.react && reactions.isNotEmpty()) {
            Row(Modifier.padding(horizontal = 12.dp, vertical = 4.dp)) {
                for (emoji in reactions) {
                    Text(
                        emoji,
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier
                            .clip(RoundedCornerShape(8.dp))
                            .clickable(onClickLabel = "React $emoji") { onDismiss(); onReact(emoji) }
                            .padding(horizontal = 6.dp, vertical = 2.dp),
                    )
                }
            }
            HorizontalDivider()
        }
        if (actions.react) {
            DropdownMenuItem(
                text = { Text("Reply") },
                leadingIcon = { Icon(Icons.AutoMirrored.Filled.Reply, contentDescription = null) },
                onClick = { onDismiss(); onReply() },
            )
        }
        if (actions.copy) {
            DropdownMenuItem(
                text = { Text("Copy text") },
                leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                onClick = { onDismiss(); onCopy() },
            )
        }
        if (actions.edit) {
            DropdownMenuItem(
                text = { Text("Edit") },
                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                onClick = { onDismiss(); onEdit() },
            )
        }
        if (actions.delete) {
            DropdownMenuItem(
                text = { Text("Delete for everyone") },
                leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                onClick = { onDismiss(); onDelete() },
            )
        }
    }
}

@Composable
private fun ComposerReplyBar(target: ImMessage, onCancel: () -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .padding(start = 16.dp, end = 4.dp, top = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(Icons.AutoMirrored.Filled.Reply, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
        Spacer(Modifier.width(8.dp))
        Column(Modifier.weight(1f)) {
            Text(
                "Replying to ${target.sender?.name?.let(::firstName) ?: "Unknown"}",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
            )
            Text(
                target.body?.replace(Regex("\\s+"), " ")?.take(80) ?: "Attachment",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        IconButton(onClick = onCancel) {
            Icon(Icons.Default.Close, contentDescription = "Cancel reply")
        }
    }
}

@Composable
private fun Composer(
    typing: String?,
    state: ComposerState,
    maxLength: Int,
    onTextChange: (androidx.compose.ui.text.input.TextFieldValue) -> Unit,
    onFormat: (FormatAction) -> Unit,
    onSubmit: () -> Unit,
    onCancelEdit: () -> Unit,
    onCancelReply: () -> Unit,
    onAttach: () -> Unit,
    onRemoveFile: (PendingFile) -> Unit,
) {
    val length = state.text.text.length
    val overLimit = length > maxLength
    val hasContent = state.text.text.isNotBlank() || (state.editing == null && state.files.isNotEmpty())
    val canSubmit = hasContent && !overLimit && !state.saving
    Surface(tonalElevation = 2.dp, modifier = Modifier.navigationBarsPadding().imePadding()) {
        Column(Modifier.fillMaxWidth()) {
            if (typing != null) {
                Text(
                    typing,
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.primary,
                    modifier = Modifier.padding(start = 20.dp, top = 6.dp),
                )
            }
            if (state.editing != null) {
                Row(
                    Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 4.dp, top = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(Icons.Default.Edit, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Spacer(Modifier.width(8.dp))
                    Text(
                        "Editing message",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.weight(1f),
                    )
                    IconButton(onClick = onCancelEdit) {
                        Icon(Icons.Default.Close, contentDescription = "Cancel editing")
                    }
                }
            }
            if (state.editing == null) state.replyTo?.let { target ->
                ComposerReplyBar(target, onCancelReply)
            }
            if (state.editing == null) ComposerFileChips(state.files, onRemoveFile)
            Row(
                Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.Bottom,
            ) {
                if (state.editing == null) {
                    IconButton(onClick = onAttach) {
                        Icon(Icons.Default.AttachFile, contentDescription = "Attach files")
                    }
                }
                FormattingToolbarProvider(onFormat = onFormat) {
                    OutlinedTextField(
                        value = state.text,
                        onValueChange = onTextChange,
                        placeholder = { Text("Message") },
                        maxLines = 6,
                        isError = overLimit,
                        supportingText = if (length >= maxLength * COUNTER_FROM) {
                            { Text("$length / $maxLength") }
                        } else {
                            null
                        },
                        shape = RoundedCornerShape(24.dp),
                        modifier = Modifier.weight(1f),
                    )
                }
                IconButton(onClick = onSubmit, enabled = canSubmit) {
                    if (state.editing != null) {
                        Icon(Icons.Default.Check, contentDescription = "Save edit")
                    } else {
                        Icon(Icons.AutoMirrored.Filled.Send, contentDescription = "Send")
                    }
                }
            }
        }
    }
}

private const val OLDER_PREFETCH = 5
private const val MUTED = 0.7f
private const val COUNTER_FROM = 0.9
