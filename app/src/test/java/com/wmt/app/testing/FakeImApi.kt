package com.wmt.app.testing

import com.wmt.app.data.remote.api.ImApi
import com.wmt.app.data.remote.dto.ImAddMembersRequest
import com.wmt.app.data.remote.dto.ImContactsDto
import com.wmt.app.data.remote.dto.ImConversationDto
import com.wmt.app.data.remote.dto.ImConversationPageDto
import com.wmt.app.data.remote.dto.ImCreateConversationRequest
import com.wmt.app.data.remote.dto.ImCustomStatusResponseDto
import com.wmt.app.data.remote.dto.ImEditMessageRequest
import com.wmt.app.data.remote.dto.ImHeartbeatDto
import com.wmt.app.data.remote.dto.ImMeDto
import com.wmt.app.data.remote.dto.ImMessageDto
import com.wmt.app.data.remote.dto.ImMessagePageDto
import com.wmt.app.data.remote.dto.ImReactionDto
import com.wmt.app.data.remote.dto.ImReactionRequest
import com.wmt.app.data.remote.dto.ImReceiptDto
import com.wmt.app.data.remote.dto.ImReceiptRequest
import com.wmt.app.data.remote.dto.ImRenameRequest
import com.wmt.app.data.remote.dto.ImRoleRequest
import com.wmt.app.data.remote.dto.ImStatusDto
import com.wmt.app.data.remote.dto.ImStatusRequest
import com.wmt.app.data.remote.dto.ImSuccessDto
import com.wmt.app.data.remote.dto.ImUnreadDto
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import okhttp3.ResponseBody.Companion.toResponseBody

/**
 * An [ImApi] that answers from fields a test sets, and records what was called. Calls a
 * test has not set up answer with a harmless default.
 */
class FakeImApi : ImApi {
    val calls = mutableListOf<String>()

    var meResponse: () -> ImMeDto = { ImMeDto() }
    var conversationsResponse: () -> ImConversationPageDto = { ImConversationPageDto() }
    var conversationResponse: (Long) -> ImConversationDto = { ImConversationDto(id = it) }
    var removeMemberResponse: () -> String = { """{"success":true}""" }
    var leaveResponse: () -> ImSuccessDto = { ImSuccessDto(success = true) }

    override suspend fun me(): ImMeDto = meResponse().also { calls += "me" }
    override suspend fun setStatus(body: ImStatusRequest) = ImStatusDto(body.status, body.status).also { calls += "status" }
    override suspend fun setCustomStatus(body: RequestBody) = ImCustomStatusResponseDto().also { calls += "custom-status" }
    override suspend fun heartbeat() = ImHeartbeatDto().also { calls += "heartbeat" }
    override suspend fun unreadCount() = ImUnreadDto().also { calls += "unread-count" }
    override suspend fun contacts(query: String?) = ImContactsDto().also { calls += "contacts" }
    override suspend fun conversations(cursor: String?) = conversationsResponse().also { calls += "conversations" }
    override suspend fun createConversation(body: ImCreateConversationRequest) = ImConversationDto(id = 1).also { calls += "create" }
    override suspend fun conversation(id: Long) = conversationResponse(id).also { calls += "conversation $id" }
    override suspend fun renameConversation(id: Long, body: ImRenameRequest) = conversationResponse(id).also { calls += "rename $id" }
    override suspend fun setGroupAvatar(id: Long, avatar: MultipartBody.Part) = conversationResponse(id).also { calls += "avatar $id" }
    override suspend fun removeGroupAvatar(id: Long) = conversationResponse(id).also { calls += "remove-avatar $id" }
    override suspend fun addMembers(id: Long, body: ImAddMembersRequest) = conversationResponse(id).also { calls += "add $id" }
    override suspend fun setMemberRole(id: Long, userId: Long, body: ImRoleRequest) =
        conversationResponse(id).also { calls += "role $id $userId ${body.role}" }
    override suspend fun removeMember(id: Long, userId: Long): ResponseBody =
        removeMemberResponse().toResponseBody("application/json".toMediaType()).also { calls += "remove $id $userId" }
    override suspend fun leave(id: Long) = leaveResponse().also { calls += "leave $id" }
    override suspend fun messages(conversationId: Long, before: Long?, after: Long?, limit: Int?) =
        ImMessagePageDto().also { calls += "messages $conversationId" }
    override suspend fun sendMessage(
        conversationId: Long,
        clientUuid: RequestBody,
        body: RequestBody?,
        attachments: List<MultipartBody.Part>,
        replyToId: RequestBody?,
    ) = ImMessageDto(conversationId = conversationId).also { calls += "send $conversationId" }
    override suspend fun editMessage(id: Long, body: ImEditMessageRequest) = ImMessageDto(id = id).also { calls += "edit $id" }
    override suspend fun deleteMessage(id: Long) = ImMessageDto(id = id, deleted = true).also { calls += "delete $id" }
    override suspend fun setReaction(id: Long, body: ImReactionRequest) =
        ImMessageDto(id = id, reactions = listOf(ImReactionDto(body.emoji, 1))).also { calls += "react $id ${body.emoji}" }
    override suspend fun clearReaction(id: Long) = ImMessageDto(id = id).also { calls += "unreact $id" }
    override suspend fun delivered(conversationId: Long, body: ImReceiptRequest) =
        ImReceiptDto(conversationId).also { calls += "delivered $conversationId" }
    override suspend fun read(conversationId: Long, body: ImReceiptRequest) =
        ImReceiptDto(conversationId).also { calls += "read $conversationId" }
    override suspend fun typing(conversationId: Long) = ImSuccessDto(true).also { calls += "typing $conversationId" }
}
