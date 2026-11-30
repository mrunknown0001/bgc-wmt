package com.wmt.app.ui.messages

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Chat
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.wmt.app.domain.im.ImConversation
import com.wmt.app.domain.im.messagePreview
import com.wmt.app.domain.model.UserSummary
import com.wmt.app.ui.components.EmptyState
import com.wmt.app.ui.components.ErrorView
import com.wmt.app.ui.components.ProfileAvatarAction
import com.wmt.app.ui.components.SkeletonList
import com.wmt.app.ui.components.WmtTopAppBar
import com.wmt.app.ui.components.countBadgeLabel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun MessagesScreen(
    currentUser: UserSummary?,
    onOpenProfile: () -> Unit,
    onOpenConversation: (Long) -> Unit,
    onNewChat: () -> Unit,
    viewModel: MessagesViewModel = hiltViewModel(),
) {
    val state by viewModel.uiState.collectAsStateWithLifecycle()
    val scrollBehavior = TopAppBarDefaults.enterAlwaysScrollBehavior()
    val snackbarHostState = remember { SnackbarHostState() }
    val listState = rememberLazyListState()
    var statusOpen by rememberSaveable { mutableStateOf(false) }
    if (statusOpen) StatusSheet(onDismiss = { statusOpen = false })

    LaunchedEffect(listState) {
        snapshotFlow {
            val last = listState.layoutInfo.visibleItemsInfo.lastOrNull()?.index ?: 0
            val total = listState.layoutInfo.totalItemsCount
            total > 0 && last >= total - PREFETCH_DISTANCE
        }.collect { nearEnd -> if (nearEnd) viewModel.loadMore() }
    }

    val errorMessage = state.error
    if (errorMessage != null && state.conversations.isNotEmpty()) {
        LaunchedEffect(errorMessage) {
            snackbarHostState.showSnackbar(errorMessage)
            viewModel.dismissError()
        }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            WmtTopAppBar(
                title = "Messages",
                scrollBehavior = scrollBehavior,
                actions = {
                    MyStatusAction(state.me) { statusOpen = true }
                    ProfileAvatarAction(user = currentUser, onClick = onOpenProfile)
                },
            )
        },
        floatingActionButton = {
            ExtendedFloatingActionButton(
                onClick = onNewChat,
                icon = { Icon(Icons.Default.Edit, contentDescription = null) },
                text = { Text("New chat") },
            )
        },
        snackbarHost = { SnackbarHost(snackbarHostState) },
    ) { padding ->
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = viewModel::refresh,
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            when {
                state.loading && state.conversations.isEmpty() -> SkeletonList()
                state.error != null && state.conversations.isEmpty() ->
                    ErrorView(message = state.error.orEmpty(), onRetry = viewModel::refresh)
                state.conversations.isEmpty() -> EmptyState(
                    title = "Messages",
                    message = "No conversations yet. Start one with the button below.",
                    icon = Icons.AutoMirrored.Outlined.Chat,
                )
                else -> LazyColumn(state = listState, modifier = Modifier.fillMaxSize()) {
                    items(state.conversations, key = { it.id }) { conversation ->
                        ConversationRow(
                            conversation = conversation,
                            meId = state.me?.id,
                            onClick = { onOpenConversation(conversation.id) },
                            typingLabel = state.typing[conversation.id],
                        )
                        HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)
                    }
                    if (state.loadingMore) {
                        item(key = "more") {
                            Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.Center) {
                                CircularProgressIndicator(Modifier.size(24.dp))
                            }
                        }
                    }
                    // Room above the FAB for the last row.
                    item(key = "fab-space") { Spacer(Modifier.height(88.dp)) }
                }
            }
        }
    }
}

@Composable
private fun ConversationRow(
    conversation: ImConversation,
    meId: Long?,
    onClick: () -> Unit,
    typingLabel: String? = null,
) {
    val unread = conversation.unread > 0
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ConversationAvatar(conversation)
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    conversation.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = if (unread) FontWeight.Bold else FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f, fill = false),
                )
                if (!conversation.isGroup && conversation.customStatus != null) {
                    Spacer(Modifier.width(6.dp))
                    CustomStatusLine(conversation.customStatus, modifier = Modifier.weight(1f, fill = false))
                }
            }
            Spacer(Modifier.height(2.dp))
            val preview = typingLabel
                ?: conversation.lastMessage?.let { messagePreview(it, conversation.isGroup, meId) }
                ?: ""
            Text(
                preview,
                style = MaterialTheme.typography.bodyMedium,
                color = if (typingLabel != null) {
                    MaterialTheme.colorScheme.primary
                } else {
                    MaterialTheme.colorScheme.onSurfaceVariant
                },
                fontWeight = if (unread && typingLabel == null) FontWeight.SemiBold else FontWeight.Normal,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            conversation.lastMessageAt?.let {
                Text(
                    conversationTime(it),
                    style = MaterialTheme.typography.labelSmall,
                    color = if (unread) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
            if (unread) UnreadChip(conversation.unread)
        }
    }
}

@Composable
private fun UnreadChip(count: Int) {
    Text(
        countBadgeLabel(count),
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Bold,
        color = MaterialTheme.colorScheme.onPrimary,
        modifier = Modifier
            .background(MaterialTheme.colorScheme.primary, RoundedCornerShape(50))
            .padding(horizontal = 7.dp, vertical = 2.dp)
            .semantics { contentDescription = "$count unread" },
    )
}

private const val PREFETCH_DISTANCE = 5
