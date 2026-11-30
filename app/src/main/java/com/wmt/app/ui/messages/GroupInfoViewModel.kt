package com.wmt.app.ui.messages

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.wmt.app.data.repository.ImNotice
import com.wmt.app.data.repository.ImRepository
import com.wmt.app.domain.im.ImContact
import com.wmt.app.domain.im.ImConversation
import com.wmt.app.domain.im.ImMember
import com.wmt.app.domain.im.ImRole
import com.wmt.app.domain.model.UserSummary
import com.wmt.app.ui.common.refusalToAnnounce
import com.wmt.app.util.AppError
import com.wmt.app.util.Resource
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import javax.inject.Inject

/**
 * What Group info offers, decided by the server's `can_manage` alone: the phone never
 * works out admin rights. A direct conversation has none of it.
 */
data class GroupControls(
    val rename: Boolean,
    val changePicture: Boolean,
    val removePicture: Boolean,
    val addPeople: Boolean,
    /** Make admin, Remove admin, Remove from group. */
    val manageMembers: Boolean,
    val leave: Boolean,
) {
    companion object {
        fun of(conversation: ImConversation, groupMaxMembers: Int): GroupControls {
            val group = conversation.isGroup
            val admin = group && conversation.canManage
            return GroupControls(
                rename = admin,
                changePicture = admin,
                removePicture = admin && !conversation.avatarUrl.isNullOrBlank(),
                addPeople = admin && conversation.memberCount < groupMaxMembers,
                manageMembers = admin,
                leave = group,
            )
        }
    }
}

/** A conversation's picture: the image when one is set, else the initials of its name. */
sealed interface AvatarContent {
    data class Picture(val url: String) : AvatarContent
    data class Initials(val text: String) : AvatarContent
}

fun avatarContent(name: String, url: String?): AvatarContent =
    url?.takeIf { it.isNotBlank() }?.let { AvatarContent.Picture(it) }
        ?: AvatarContent.Initials(UserSummary(id = 0, name = name).initials)

data class GroupInfoUiState(
    val conversation: ImConversation? = null,
    val meId: Long? = null,
    val controls: GroupControls? = null,
    val members: List<ImMember> = emptyList(),
    /** How many more people the group can take. */
    val roomFor: Int = 0,
    val busy: Boolean = false,
    /** A 422 on `avatar`, shown under the picture. */
    val avatarError: String? = null,
    /** A 422 on `name`, shown under the name field. */
    val nameError: String? = null,
    /** A 422 on `user_ids`, shown under the picker. */
    val pickerError: String? = null,
)

private data class GroupFlags(
    val busy: Boolean = false,
    val avatarError: String? = null,
    val nameError: String? = null,
    val pickerError: String? = null,
)

sealed interface GroupInfoEvent {
    data class Announce(val message: String) : GroupInfoEvent

    /** I left, or removed myself: back to the conversation list. */
    data object Left : GroupInfoEvent

    data class Gone(val message: String) : GroupInfoEvent

    /** People added: the picker can close. */
    data object Added : GroupInfoEvent
}

@HiltViewModel
class GroupInfoViewModel @Inject constructor(
    savedStateHandle: SavedStateHandle,
    private val repository: ImRepository,
) : ViewModel() {

    val conversationId: Long = checkNotNull(savedStateHandle.get<Long>("conversationId"))

    private val flags = MutableStateFlow(GroupFlags())

    val uiState: StateFlow<GroupInfoUiState> = combine(repository.state, flags) { im, f ->
        val conversation = im.conversation(conversationId)
        val max = im.me?.limits?.groupMaxMembers ?: 0
        GroupInfoUiState(
            conversation = conversation,
            meId = im.me?.id,
            controls = conversation?.let { GroupControls.of(it, max) },
            // Admins first, then by name.
            members = conversation?.members.orEmpty()
                .sortedWith(compareBy<ImMember> { it.role != ImRole.ADMIN }.thenBy { it.name.lowercase() }),
            roomFor = conversation?.let { (max - it.memberCount).coerceAtLeast(0) } ?: 0,
            busy = f.busy,
            avatarError = f.avatarError,
            nameError = f.nameError,
            pickerError = f.pickerError,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), GroupInfoUiState())

    /** The search behind "Add people". */
    val search = ContactSearch(repository, viewModelScope)

    private val _events = Channel<GroupInfoEvent>(Channel.BUFFERED)
    val events = _events.receiveAsFlow()

    init {
        viewModelScope.launch {
            repository.notices.collect { notice ->
                if (notice is ImNotice.ConversationGone && notice.conversationId == conversationId) {
                    _events.send(GroupInfoEvent.Gone(notice.message))
                }
            }
        }
        // The members' cursors and presence may be stale; one fetch brings them up to date.
        viewModelScope.launch { repository.fetchConversation(conversationId) }
    }

    fun rename(name: String) = run(nameKey = true) { repository.renameGroup(conversationId, name) }

    fun setPicture(uri: String) = run(avatarKey = true) { repository.setGroupAvatar(conversationId, uri) }

    fun removePicture() = run(avatarKey = true) { repository.removeGroupAvatar(conversationId) }

    fun setRole(member: ImMember, role: ImRole) = run { repository.setMemberRole(conversationId, member.id, role) }

    fun addPeople(people: List<ImContact>) {
        if (people.isEmpty()) return
        run(pickerKey = true, onSuccess = { _events.send(GroupInfoEvent.Added) }) {
            repository.addMembers(conversationId, people.map { it.id })
        }
    }

    fun remove(member: ImMember) {
        viewModelScope.launch {
            flags.update { GroupFlags(busy = true) }
            val result = repository.removeMember(conversationId, member.id)
            flags.update { it.copy(busy = false) }
            when (result) {
                is Resource.Success -> if (result.data) _events.send(GroupInfoEvent.Left)
                is Resource.Error -> announce(result.error, emptySet())
                is Resource.Loading -> Unit
            }
        }
    }

    fun leave() {
        viewModelScope.launch {
            flags.update { GroupFlags(busy = true) }
            val result = repository.leave(conversationId)
            flags.update { it.copy(busy = false) }
            when (result) {
                is Resource.Success -> _events.send(GroupInfoEvent.Left)
                is Resource.Error -> announce(result.error, emptySet())
                is Resource.Loading -> Unit
            }
        }
    }

    fun clearPickerError() = flags.update { it.copy(pickerError = null) }

    private fun run(
        nameKey: Boolean = false,
        avatarKey: Boolean = false,
        pickerKey: Boolean = false,
        onSuccess: suspend () -> Unit = {},
        block: suspend () -> Resource<Unit>,
    ) {
        if (flags.value.busy) return
        viewModelScope.launch {
            flags.value = GroupFlags(busy = true)
            when (val result = block()) {
                is Resource.Success -> {
                    flags.value = GroupFlags()
                    onSuccess()
                }
                is Resource.Error -> {
                    val fields = (result.error as? AppError.Validation)?.fieldErrors.orEmpty()
                    val pickerField = fields.keys.firstOrNull { it.startsWith("user_ids") }
                    flags.value = GroupFlags(
                        nameError = fields["name"]?.firstOrNull()?.takeIf { nameKey },
                        avatarError = fields["avatar"]?.firstOrNull()?.takeIf { avatarKey },
                        pickerError = pickerField?.let { fields[it]?.firstOrNull() }?.takeIf { pickerKey },
                    )
                    val shown = buildSet {
                        if (nameKey) add("name")
                        if (avatarKey) add("avatar")
                        if (pickerKey && pickerField != null) add(pickerField)
                    }
                    announce(result.error, shown)
                }
                is Resource.Loading -> Unit
            }
        }
    }

    /** 403s and 422s with nowhere to sit (demoting the last admin, say) are said out loud. */
    private suspend fun announce(error: AppError, shown: Set<String>) {
        if (error is AppError.NotFound) return
        refusalToAnnounce(error, shown)?.let { _events.send(GroupInfoEvent.Announce(it)) }
    }
}
