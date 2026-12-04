package com.wmt.app.data.repository

import android.util.Log
import com.squareup.moshi.Moshi
import com.wmt.app.data.im.ImEventParser
import com.wmt.app.data.remote.AttachmentPartFactory
import com.wmt.app.data.remote.ProgressRequestBody
import com.wmt.app.data.remote.api.ImApi
import com.wmt.app.data.remote.dto.ImAddMembersRequest
import com.wmt.app.data.remote.dto.ImConversationDto
import com.wmt.app.data.remote.dto.ImCreateConversationRequest
import com.wmt.app.data.remote.dto.ImCustomStatusRequest
import com.wmt.app.data.remote.dto.ImEditMessageRequest
import com.wmt.app.data.remote.dto.ImReactionRequest
import com.wmt.app.data.remote.dto.ImReceiptDto
import com.wmt.app.data.remote.dto.ImReceiptRequest
import com.wmt.app.data.remote.dto.ImRenameRequest
import com.wmt.app.data.remote.dto.ImRoleRequest
import com.wmt.app.data.remote.dto.ImSuccessDto
import com.wmt.app.data.remote.dto.ImStatusRequest
import com.wmt.app.data.remote.dto.toDomain
import com.wmt.app.data.remote.safeApiCall
import com.wmt.app.di.ApplicationScope
import com.wmt.app.domain.im.ConversationMessages
import com.wmt.app.domain.im.HistoryPage
import com.wmt.app.domain.im.ImEffect
import com.wmt.app.domain.im.ImEvent
import com.wmt.app.domain.im.Reduced
import com.wmt.app.domain.im.ImContact
import com.wmt.app.domain.im.ImConversation
import com.wmt.app.domain.im.ImMessage
import com.wmt.app.domain.im.ImMessageType
import com.wmt.app.domain.im.ImRole
import com.wmt.app.domain.im.ImSender
import com.wmt.app.domain.im.ImStoreState
import com.wmt.app.domain.im.PendingFile
import com.wmt.app.domain.im.Presence
import com.wmt.app.domain.im.customStatusBody
import com.wmt.app.domain.im.SendState
import com.wmt.app.domain.im.asDeleted
import com.wmt.app.domain.im.canBeReplyTarget
import com.wmt.app.domain.im.disabled
import com.wmt.app.domain.im.forRetry
import com.wmt.app.domain.im.lastConfirmedId
import com.wmt.app.domain.im.markedRead
import com.wmt.app.domain.im.maxCursor
import com.wmt.app.domain.im.mergeMessages
import com.wmt.app.domain.im.oldestConfirmedId
import com.wmt.app.domain.im.reduce
import com.wmt.app.domain.im.replyQuoteOf
import com.wmt.app.domain.im.resyncAfter
import com.wmt.app.domain.im.sendFailureText
import com.wmt.app.domain.im.sendWithRetry
import com.wmt.app.domain.im.shouldSendTyping
import com.wmt.app.domain.im.sortConversations
import com.wmt.app.domain.im.upsertConversation
import com.wmt.app.domain.im.upsertConversations
import com.wmt.app.domain.im.withMyReaction
import com.wmt.app.domain.im.withNewMessage
import com.wmt.app.domain.im.withReceipt
import com.wmt.app.util.AppError
import com.wmt.app.util.Resource
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import com.squareup.moshi.JsonAdapter
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody.Companion.toRequestBody
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.atomic.AtomicLong
import javax.inject.Inject
import javax.inject.Provider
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
    /** A provider so the store can be built (and tested) without touching Android. */
    private val partFactory: Provider<AttachmentPartFactory>,
    @ApplicationScope private val scope: CoroutineScope,
) {
    private val _state = MutableStateFlow(ImStoreState())
    val state: StateFlow<ImStoreState> = _state.asStateFlow()

    private val _notices = MutableSharedFlow<ImNotice>(extraBufferCapacity = 16)

    /** One-off things an open screen must react to, such as its conversation vanishing. */
    val notices: SharedFlow<ImNotice> = _notices.asSharedFlow()

    /** Orders pending messages among themselves. */
    private val localSeq = AtomicLong(0)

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
            is Resource.Error -> onConversationError(id, result.error)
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

    // --- Messages ----------------------------------------------------------

    /** The newest page. Merged, so pending messages and socket arrivals survive it. */
    suspend fun loadLatest(conversationId: Long): Resource<Unit> {
        val result = call { api.messages(conversationId, limit = PAGE_SIZE) }
        when (result) {
            is Resource.Success -> {
                val page = result.data
                putMessages(conversationId, page.data.map { it.toDomain() }) { held ->
                    // Only the first load decides whether older pages exist; a later load of
                    // the newest page says nothing about what lies beyond what is held.
                    if (held == null) page.hasMore else held.hasOlder
                }
            }
            is Resource.Error -> onConversationError(conversationId, result.error)
            is Resource.Loading -> Unit
        }
        return result.discard()
    }

    /** The page before the oldest message held. */
    suspend fun loadOlder(conversationId: Long): Resource<Unit> {
        val held = _state.value.messages[conversationId] ?: return loadLatest(conversationId)
        val oldest = oldestConfirmedId(held.items)
        if (!held.hasOlder || oldest == null) return Resource.Success(Unit)
        val result = call { api.messages(conversationId, before = oldest, limit = PAGE_SIZE) }
        when (result) {
            is Resource.Success -> putMessages(conversationId, result.data.data.map { it.toDomain() }) {
                result.data.hasMore
            }
            is Resource.Error -> onConversationError(conversationId, result.error)
            is Resource.Loading -> Unit
        }
        return result.discard()
    }

    /**
     * Queues a message and sends it. It shows at once as pending; the send carries on
     * even if the screen closes. [body] is sent as typed, markers included.
     */
    fun send(
        conversationId: Long,
        body: String,
        files: List<PendingFile> = emptyList(),
        replyTo: ImMessage? = null,
    ) {
        val me = _state.value.me ?: return
        if (body.isBlank() && files.isEmpty()) return
        val message = ImMessage(
            id = null,
            conversationId = conversationId,
            // Made once, here. Every retry sends this same one.
            clientUuid = UUID.randomUUID().toString(),
            type = ImMessageType.TEXT,
            sender = ImSender(me.id, me.name, null),
            body = body.takeIf { it.isNotBlank() },
            edited = false,
            deleted = false,
            createdAt = Instant.now(),
            attachments = emptyList(),
            replyTo = replyTo?.takeIf { it.canBeReplyTarget() }?.let(::replyQuoteOf),
            canEdit = false,
            canDelete = false,
            localSeq = localSeq.incrementAndGet(),
            sendState = SendState.PENDING,
            pendingFiles = files,
            uploadProgress = if (files.isEmpty()) null else 0f,
        )
        putMessages(conversationId, listOf(message))
        scope.launch { deliver(message) }
    }

    /** Retry a failed message: the same client_uuid, so it cannot arrive twice. */
    fun retry(conversationId: Long, clientUuid: String) {
        val failed = findPending(conversationId, clientUuid)
            ?.takeIf { it.sendState == SendState.FAILED } ?: return
        val again = failed.forRetry().copy(uploadProgress = if (failed.pendingFiles.isEmpty()) null else 0f)
        replacePending(conversationId, clientUuid) { again }
        scope.launch { deliver(again) }
    }

    /** Discard a failed message: it never reached the server, so it only leaves this list. */
    fun discard(conversationId: Long, clientUuid: String) {
        updateMessages(conversationId) { items ->
            items.filterNot { it.clientUuid == clientUuid && !it.isConfirmed }
        }
    }

    private suspend fun deliver(message: ImMessage) {
        val conversationId = message.conversationId
        val uuid = message.clientUuid ?: return
        when (val result = sendWithRetry(sleep = { delay(it) }) { post(message) }) {
            is Resource.Success -> onMessageConfirmed(result.data)
            is Resource.Error -> {
                if (result.error is AppError.NotFound) {
                    onConversationError(conversationId, result.error)
                    return
                }
                replacePending(conversationId, uuid) {
                    it.copy(sendState = SendState.FAILED, error = sendFailureText(result.error), uploadProgress = null)
                }
            }
            is Resource.Loading -> Unit
        }
    }

    /** 201 (new) and 200 (that client_uuid was already sent) both land here. */
    private fun onMessageConfirmed(message: ImMessage) {
        putMessages(message.conversationId, listOf(message))
        _state.update { it.copy(conversations = withNewMessage(it.conversations, message)) }
    }

    private suspend fun post(message: ImMessage): Resource<ImMessage> = call {
        val uuid = requireNotNull(message.clientUuid)
        // Parts are built afresh for every attempt: a streamed file can be read once.
        val parts = withContext(Dispatchers.IO) {
            message.pendingFiles.mapNotNull { partFactory.get().filePart(it.uri, AttachmentPartFactory.ATTACHMENTS_FIELD) }
        }
        api.sendMessage(
            conversationId = message.conversationId,
            clientUuid = AttachmentPartFactory.textPart(uuid),
            body = message.body?.let { AttachmentPartFactory.textPart(it) },
            attachments = withProgress(message.conversationId, uuid, parts),
            // Kept on the queued message, so a retry answers the same one.
            replyToId = message.replyTo?.id?.let { AttachmentPartFactory.textPart(it.toString()) },
        ).toDomain()
    }

    /** Wraps each file part so the pending bubble can show how far the upload has got. */
    private fun withProgress(
        conversationId: Long,
        clientUuid: String,
        parts: List<MultipartBody.Part>,
    ): List<MultipartBody.Part> {
        if (parts.isEmpty()) return parts
        val total = parts.sumOf { it.body.contentLength().coerceAtLeast(0) }.coerceAtLeast(1)
        val written = AtomicLong(0)
        val lastPercent = AtomicLong(-1)
        return parts.map { part ->
            MultipartBody.Part.create(
                part.headers,
                ProgressRequestBody(part.body) { bytes ->
                    val percent = (written.addAndGet(bytes) * PERCENT / total).coerceAtMost(PERCENT)
                    if (lastPercent.getAndSet(percent) != percent) {
                        replacePending(conversationId, clientUuid) { it.copy(uploadProgress = percent / PERCENT.toFloat()) }
                    }
                },
            )
        }
    }

    /**
     * Edit one of my messages. The server decides again: after the window it answers
     * 403 with its own message, which the caller shows; the text stays as it was.
     */
    suspend fun edit(conversationId: Long, messageId: Long, body: String): Resource<Unit> {
        val result = call { api.editMessage(messageId, ImEditMessageRequest(body)) }
        when (result) {
            is Resource.Success -> replaceConfirmed(conversationId, result.data.toDomain())
            is Resource.Error -> onConversationError(conversationId, result.error)
            is Resource.Loading -> Unit
        }
        return result.discard()
    }

    /** Delete for everyone. */
    suspend fun delete(conversationId: Long, messageId: Long): Resource<Unit> {
        val result = call { api.deleteMessage(messageId) }
        when (result) {
            is Resource.Success -> replaceConfirmed(conversationId, result.data.toDomain().asDeleted())
            is Resource.Error -> onConversationError(conversationId, result.error)
            is Resource.Loading -> Unit
        }
        return result.discard()
    }

    /**
     * Sets my reaction, or takes it back when [emoji] is null. It shows at once and the
     * server's answer replaces it; on a refusal what was there is put back.
     */
    suspend fun react(conversationId: Long, messageId: Long, emoji: String?): Resource<Unit> {
        val me = _state.value.me ?: return Resource.Loading()
        val before = _state.value.messages[conversationId]?.items?.firstOrNull { it.id == messageId }
            ?: return Resource.Loading()
        updateMessages(conversationId) { items ->
            items.map { if (it.id == messageId) it.withMyReaction(ImSender(me.id, me.name, null), emoji) else it }
        }
        val result = call {
            if (emoji == null) api.clearReaction(messageId) else api.setReaction(messageId, ImReactionRequest(emoji))
        }
        when (result) {
            is Resource.Success -> replaceConfirmed(conversationId, result.data.toDomain())
            is Resource.Error -> {
                putMessages(conversationId, listOf(before))
                onConversationError(conversationId, result.error)
            }
            is Resource.Loading -> Unit
        }
        return result.discard()
    }

    /** A download answered 410: show "Attachment expired" from now on. */
    fun markAttachmentExpired(conversationId: Long, attachmentId: Long) {
        updateMessages(conversationId) { items ->
            items.map { message ->
                if (message.attachments.none { it.id == attachmentId }) {
                    message
                } else {
                    message.copy(
                        attachments = message.attachments.map {
                            if (it.id == attachmentId) it.copy(expired = true, apiUrl = null, inlineUrl = null) else it
                        },
                    )
                }
            }
        }
    }

    /** An edit or a delete: the copy held by id is replaced, and the preview follows. */
    private fun replaceConfirmed(conversationId: Long, message: ImMessage) {
        putMessages(conversationId, listOf(message))
        _state.update { state ->
            state.copy(
                conversations = state.conversations.map { c ->
                    if (c.id == conversationId && c.lastMessage?.id == message.id) c.copy(lastMessage = message) else c
                },
            )
        }
    }

    /**
     * A 404 on a conversation means it does not exist or I am not in it: drop it, and
     * tell any open screen so it can close. Other errors are the caller's to show.
     */
    private fun onConversationError(conversationId: Long, error: AppError) {
        if (error !is AppError.NotFound) return
        forget(conversationId)
        _notices.tryEmit(ImNotice.ConversationGone(conversationId, "This conversation is no longer available"))
    }

    // --- Receipts, unread and typing --------------------------------------

    /** The conversation whose chat screen is open, whatever its scroll position. */
    @Volatile
    var openConversationId: Long? = null
        private set

    /** The conversation open, resumed and scrolled to the newest message: being read now. */
    @Volatile
    var readingConversationId: Long? = null
        private set

    /** What the chat screen reports about itself, so arrivals are counted correctly. */
    fun setViewing(conversationId: Long, open: Boolean, atNewest: Boolean) {
        if (open) {
            openConversationId = conversationId
            readingConversationId = if (atNewest) conversationId else readingConversationId.takeIf { it != conversationId }
        } else {
            if (openConversationId == conversationId) openConversationId = null
            if (readingConversationId == conversationId) readingConversationId = null
        }
    }

    /** A message from someone else reached this device. Fire and forget. */
    fun sendDelivered(conversationId: Long, messageId: Long) {
        scope.launch { deliveredNow(conversationId, messageId) }
    }

    /** The same, awaited: a push may have started the process just for this. */
    suspend fun deliveredNow(conversationId: Long, messageId: Long) {
        val result = call { api.delivered(conversationId, ImReceiptRequest(messageId)) }
        if (result is Resource.Success) applyMyCursors(result.data)
    }

    private val readJobs = ConcurrentHashMap<Long, Job>()
    private val readAgain = ConcurrentHashMap.newKeySet<Long>()

    /**
     * The conversation is on screen at its newest message: it is read. Unread drops to 0
     * at once; the server hears about it at most once a second (a burst of arrivals while
     * reading is one call, plus one at the end for the last of them).
     */
    fun markRead(conversationId: Long) {
        val held = _state.value.conversation(conversationId)
        if (held != null && held.unread > 0) {
            _state.update { it.markedRead(conversationId) }
        }
        readListeners.forEach { runCatching { it(conversationId) } }

        if (readJobs[conversationId]?.isActive == true) {
            readAgain += conversationId
            return
        }
        readJobs[conversationId] = scope.launch {
            do {
                readAgain -= conversationId
                val newest = _state.value.messages[conversationId]?.items?.let(::lastConfirmedId)
                val result = call { api.read(conversationId, ImReceiptRequest(newest)) }
                if (result is Resource.Success) applyMyCursors(result.data)
                delay(READ_DEBOUNCE_MS)
            } while (conversationId in readAgain)
        }
    }

    /** Told when a conversation is read here or elsewhere: its notification goes. */
    private val readListeners = java.util.concurrent.CopyOnWriteArrayList<(Long) -> Unit>()

    fun onConversationRead(listener: (Long) -> Unit) {
        readListeners += listener
    }

    private fun applyMyCursors(receipt: ImReceiptDto) {
        val me = _state.value.me ?: return
        _state.update { state ->
            state.copy(
                conversations = state.conversations.map { c ->
                    if (c.id != receipt.conversationId) {
                        c
                    } else {
                        c.withReceipt(me.id, receipt.lastReadMessageId, receipt.lastDeliveredMessageId)
                            .copy(myLastReadMessageId = maxCursor(c.myLastReadMessageId, receipt.lastReadMessageId))
                    }
                },
            )
        }
    }

    private val typingSentAt = ConcurrentHashMap<Long, Long>()

    /** I am typing: tell the others, at most once every four seconds. Failures are ignored. */
    fun sendTyping(conversationId: Long) {
        val now = System.currentTimeMillis()
        if (!shouldSendTyping(typingSentAt[conversationId], now)) return
        typingSentAt[conversationId] = now
        scope.launch { call { api.typing(conversationId) } }
    }

    // --- Group info and membership ------------------------------------------
    // Every call that returns the conversation replaces the stored copy with it. Admin
    // rights are the server's `can_manage`; the phone never works them out itself.

    suspend fun renameGroup(conversationId: Long, name: String): Resource<Unit> =
        conversationCall(conversationId) { api.renameConversation(conversationId, ImRenameRequest(name.trim())) }

    /** Set or replace the group picture; the server crops it to a square. */
    suspend fun setGroupAvatar(conversationId: Long, uri: String): Resource<Unit> =
        conversationCall(conversationId) {
            val part = withContext(Dispatchers.IO) { partFactory.get().filePart(uri, AVATAR_FIELD) }
                ?: throw IllegalStateException("That picture could not be read.")
            api.setGroupAvatar(conversationId, part)
        }

    suspend fun removeGroupAvatar(conversationId: Long): Resource<Unit> =
        conversationCall(conversationId) { api.removeGroupAvatar(conversationId) }

    suspend fun addMembers(conversationId: Long, userIds: List<Long>): Resource<Unit> =
        conversationCall(conversationId) { api.addMembers(conversationId, ImAddMembersRequest(userIds)) }

    suspend fun setMemberRole(conversationId: Long, userId: Long, role: ImRole): Resource<Unit> =
        conversationCall(conversationId) {
            api.setMemberRole(conversationId, userId, ImRoleRequest(if (role == ImRole.ADMIN) "admin" else "member"))
        }

    /**
     * Remove someone from the group. For anyone else the server answers with the
     * conversation; for me it answers `{ success: true }`, and the conversation goes.
     *
     * @return true when I was the one removed.
     */
    suspend fun removeMember(conversationId: Long, userId: Long): Resource<Boolean> {
        val result = call { api.removeMember(conversationId, userId).use { it.string() } }
        return when (result) {
            is Resource.Success -> {
                val body = result.data
                val removedMe = runCatching { successAdapter.fromJson(body)?.success == true }.getOrDefault(false)
                if (removedMe) {
                    forget(conversationId)
                } else {
                    runCatching { conversationAdapter.fromJson(body) }.getOrNull()?.let { store(it.toDomain()) }
                }
                Resource.Success(removedMe)
            }
            is Resource.Error -> {
                onConversationError(conversationId, result.error)
                Resource.Error(result.error)
            }
            is Resource.Loading -> Resource.Loading()
        }
    }

    /** Leave the group. If I was the last admin, the server promotes someone. */
    suspend fun leave(conversationId: Long): Resource<Unit> {
        val result = call { api.leave(conversationId) }
        when (result) {
            is Resource.Success -> forget(conversationId)
            is Resource.Error -> onConversationError(conversationId, result.error)
            is Resource.Loading -> Unit
        }
        return result.discard()
    }

    private val successAdapter = moshi.adapter(ImSuccessDto::class.java)
    private val conversationAdapter = moshi.adapter(ImConversationDto::class.java)

    private suspend fun conversationCall(
        conversationId: Long,
        block: suspend () -> ImConversationDto,
    ): Resource<Unit> {
        val result = call(block)
        when (result) {
            is Resource.Success -> store(result.data.toDomain())
            is Resource.Error -> onConversationError(conversationId, result.error)
            is Resource.Loading -> Unit
        }
        return result.discard()
    }

    // --- Presence, heartbeat and custom status ------------------------------

    /**
     * One heartbeat. The answer corrects the badge and my effective status.
     *
     * @return the error, if any, so the loop can skip a beat on a 429.
     */
    suspend fun heartbeat(): AppError? {
        return when (val result = call { api.heartbeat() }) {
            is Resource.Success -> {
                _state.update { state ->
                    state.copy(
                        unreadTotal = result.data.unread,
                        me = state.me?.copy(effectiveStatus = Presence.from(result.data.effectiveStatus)),
                    )
                }
                null
            }
            is Resource.Error -> result.error
            is Resource.Loading -> null
        }
    }

    /** The launcher badge after a push: the count alone, without the rest of `/me`. */
    suspend fun refreshUnreadCount(): Int? {
        val result = call { api.unreadCount() }
        if (result !is Resource.Success) return null
        _state.update { it.copy(unreadTotal = result.data.unread) }
        return result.data.unread
    }

    /** Online, Away, Do not disturb, or Appear offline. */
    suspend fun setStatus(status: Presence): Resource<Unit> {
        val result = call { api.setStatus(ImStatusRequest(status.wire)) }
        if (result is Resource.Success) {
            _state.update { state ->
                state.copy(
                    me = state.me?.copy(
                        status = Presence.from(result.data.status),
                        effectiveStatus = Presence.from(result.data.effectiveStatus),
                    ),
                )
            }
        }
        return result.discard()
    }

    private val customStatusAdapter = moshi.adapter(ImCustomStatusRequest::class.java).serializeNulls()

    /** Words only: presence and push are unaffected. Both null clears it. */
    suspend fun setCustomStatus(emoji: String?, text: String?): Resource<Unit> {
        val json = customStatusJson(customStatusAdapter, emoji, text)
        val result = call { api.setCustomStatus(json.toRequestBody(JSON)) }
        if (result is Resource.Success) {
            _state.update { state ->
                state.copy(me = state.me?.copy(customStatus = result.data.customStatus.toDomain()))
            }
        }
        return result.discard()
    }

    // --- Realtime ----------------------------------------------------------

    private val eventParser = ImEventParser(moshi)

    /**
     * A socket event. Parsed with the same DTOs as HTTP; an unknown or malformed one is
     * logged and dropped, never a crash.
     */
    fun onSocketEvent(name: String, json: String) {
        val event = eventParser.parse(name, json)
        if (event == null) {
            Log.w(TAG, "Ignored IM event $name")
            return
        }
        apply(event)
    }

    /** Runs the pure reducer against the store, then the work it asked for. */
    fun apply(event: ImEvent) {
        if (!_state.value.enabled) return
        var reduced: Reduced
        while (true) {
            val current = _state.value
            reduced = reduce(current, event, readingConversationId, System.currentTimeMillis())
            if (_state.compareAndSet(current, reduced.state)) break
        }
        reduced.effects.forEach(::run)
    }

    private fun run(effect: ImEffect) {
        when (effect) {
            is ImEffect.SendDelivered -> sendDelivered(effect.conversationId, effect.messageId)
            is ImEffect.MarkRead -> markRead(effect.conversationId)
            is ImEffect.FetchConversation -> scope.launch { fetchConversation(effect.conversationId) }
            is ImEffect.ConversationGone ->
                _notices.tryEmit(ImNotice.ConversationGone(effect.conversationId, effect.message))
            is ImEffect.CancelNotification -> readListeners.forEach { runCatching { it(effect.conversationId) } }
        }
    }

    /**
     * After a reconnect: reload the list, then fetch everything newer than the last
     * message held in each conversation with messages. The socket only speeds delivery
     * up; this is what makes a dropped connection cost liveness and never a message.
     */
    suspend fun resync() {
        refreshConversations()
        val meId = _state.value.me?.id
        for ((conversationId, held) in _state.value.messages) {
            val after = lastConfirmedId(held.items) ?: continue
            val fresh = resyncAfter(after) { from ->
                call { api.messages(conversationId, after = from, limit = RESYNC_PAGE) }
                    .map { page -> HistoryPage(page.data.map { it.toDomain() }, page.hasMore) }
            }
            if (fresh.isEmpty()) continue
            putMessages(conversationId, fresh)
            _state.update { state ->
                fresh.fold(state) { acc, m -> acc.copy(conversations = withNewMessage(acc.conversations, m)) }
            }
            fresh.lastOrNull { it.sender?.id != meId && it.id != null }?.id?.let { sendDelivered(conversationId, it) }
            if (readingConversationId == conversationId) markRead(conversationId)
        }
    }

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

    /** Merges [incoming] into a conversation's messages. */
    private fun putMessages(
        conversationId: Long,
        incoming: List<ImMessage>,
        hasOlder: (ConversationMessages?) -> Boolean = { it?.hasOlder ?: true },
    ) {
        _state.update { state ->
            val held = state.messages[conversationId]
            val merged = ConversationMessages(
                items = mergeMessages(held?.items.orEmpty(), incoming),
                hasOlder = hasOlder(held),
            )
            state.copy(messages = state.messages + (conversationId to merged))
        }
    }

    private fun updateMessages(conversationId: Long, transform: (List<ImMessage>) -> List<ImMessage>) {
        _state.update { state ->
            val held = state.messages[conversationId] ?: return@update state
            state.copy(messages = state.messages + (conversationId to held.copy(items = transform(held.items))))
        }
    }

    private fun findPending(conversationId: Long, clientUuid: String): ImMessage? =
        _state.value.messages[conversationId]?.items?.firstOrNull { it.clientUuid == clientUuid && !it.isConfirmed }

    /** Changes a pending message, unless the server's copy has replaced it meanwhile. */
    private fun replacePending(conversationId: Long, clientUuid: String, transform: (ImMessage) -> ImMessage) {
        updateMessages(conversationId) { items ->
            items.map { if (it.clientUuid == clientUuid && !it.isConfirmed) transform(it) else it }
        }
    }

    /** Sign-out: forget everything. */
    fun clear() {
        _state.update { it.disabled() }
        openConversationId = null
        readingConversationId = null
        typingSentAt.clear()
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

/** Something an open screen must react to. */
sealed interface ImNotice {
    /** The conversation was removed, or I left it, or it no longer exists for me. */
    data class ConversationGone(val conversationId: Long, val message: String) : ImNotice
}

private const val PAGE_SIZE = 30
private const val AVATAR_FIELD = "avatar"
private const val READ_DEBOUNCE_MS = 1_000L
private const val RESYNC_PAGE = 50
private const val TAG = "ImRepository"
private val JSON = "application/json".toMediaType()

/**
 * The custom-status body with both keys always present: a null is how a half, or the
 * whole status, is cleared.
 */
internal fun customStatusJson(adapter: JsonAdapter<ImCustomStatusRequest>, emoji: String?, text: String?): String {
    val (e, t) = customStatusBody(emoji, text)
    return adapter.toJson(ImCustomStatusRequest(emoji = e, text = t))
}
private const val PERCENT = 100L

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
