package com.wmt.app.data.remote.api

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
import com.wmt.app.data.remote.dto.ImReceiptDto
import com.wmt.app.data.remote.dto.ImReceiptRequest
import com.wmt.app.data.remote.dto.ImReactionRequest
import com.wmt.app.data.remote.dto.ImRenameRequest
import com.wmt.app.data.remote.dto.ImRoleRequest
import com.wmt.app.data.remote.dto.ImStatusDto
import com.wmt.app.data.remote.dto.ImStatusRequest
import com.wmt.app.data.remote.dto.ImSuccessDto
import com.wmt.app.data.remote.dto.ImUnreadDto
import okhttp3.MultipartBody
import okhttp3.RequestBody
import okhttp3.ResponseBody
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query

/**
 * Instant messaging. Every call goes through the authenticated API client, so the bearer
 * token and `Accept: application/json` are already on it.
 *
 * Attachment downloads are not here: they go through the media client, which streams
 * the file instead of buffering it for the debug log.
 */
interface ImApi {

    // --- Me, presence, contacts -------------------------------------------

    @GET("api/im/me")
    suspend fun me(): ImMeDto

    @PUT("api/im/me/status")
    suspend fun setStatus(@Body body: ImStatusRequest): ImStatusDto

    /** Body built by hand: both fields must be present even when null. */
    @PUT("api/im/me/custom-status")
    suspend fun setCustomStatus(@Body body: RequestBody): ImCustomStatusResponseDto

    @POST("api/im/heartbeat")
    suspend fun heartbeat(): ImHeartbeatDto

    @GET("api/im/unread-count")
    suspend fun unreadCount(): ImUnreadDto

    @GET("api/im/contacts")
    suspend fun contacts(@Query("q") query: String? = null): ImContactsDto

    // --- Conversations ----------------------------------------------------

    @GET("api/im/conversations")
    suspend fun conversations(@Query("cursor") cursor: String? = null): ImConversationPageDto

    /** 201 when created, 200 when the direct conversation already existed. */
    @POST("api/im/conversations")
    suspend fun createConversation(@Body body: ImCreateConversationRequest): ImConversationDto

    @GET("api/im/conversations/{id}")
    suspend fun conversation(@Path("id") id: Long): ImConversationDto

    @PATCH("api/im/conversations/{id}")
    suspend fun renameConversation(@Path("id") id: Long, @Body body: ImRenameRequest): ImConversationDto

    @Multipart
    @POST("api/im/conversations/{id}/avatar")
    suspend fun setGroupAvatar(@Path("id") id: Long, @Part avatar: MultipartBody.Part): ImConversationDto

    @DELETE("api/im/conversations/{id}/avatar")
    suspend fun removeGroupAvatar(@Path("id") id: Long): ImConversationDto

    @POST("api/im/conversations/{id}/members")
    suspend fun addMembers(@Path("id") id: Long, @Body body: ImAddMembersRequest): ImConversationDto

    @PATCH("api/im/conversations/{id}/members/{userId}")
    suspend fun setMemberRole(
        @Path("id") id: Long,
        @Path("userId") userId: Long,
        @Body body: ImRoleRequest,
    ): ImConversationDto

    /**
     * A Conversation, or `{ success: true }` when [userId] is the caller. Two shapes, so
     * the body is read raw and told apart by the repository.
     */
    @DELETE("api/im/conversations/{id}/members/{userId}")
    suspend fun removeMember(@Path("id") id: Long, @Path("userId") userId: Long): ResponseBody

    @POST("api/im/conversations/{id}/leave")
    suspend fun leave(@Path("id") id: Long): ImSuccessDto

    // --- Messages ---------------------------------------------------------

    /** Always oldest first. Pass at most one of [before] and [after]. */
    @GET("api/im/conversations/{id}/messages")
    suspend fun messages(
        @Path("id") conversationId: Long,
        @Query("before") before: Long? = null,
        @Query("after") after: Long? = null,
        @Query("limit") limit: Int? = null,
    ): ImMessagePageDto

    /**
     * 201 for a new message, 200 with the original when [clientUuid] was already sent.
     * Both are success.
     */
    @Multipart
    @POST("api/im/conversations/{id}/messages")
    suspend fun sendMessage(
        @Path("id") conversationId: Long,
        @Part("client_uuid") clientUuid: RequestBody,
        @Part("body") body: RequestBody?,
        @Part attachments: List<MultipartBody.Part>,
        @Part("reply_to_id") replyToId: RequestBody?,
    ): ImMessageDto

    @PATCH("api/im/messages/{id}")
    suspend fun editMessage(@Path("id") id: Long, @Body body: ImEditMessageRequest): ImMessageDto

    @DELETE("api/im/messages/{id}")
    suspend fun deleteMessage(@Path("id") id: Long): ImMessageDto

    /** Sets my reaction, replacing any other I had on that message. */
    @PUT("api/im/messages/{id}/reaction")
    suspend fun setReaction(@Path("id") id: Long, @Body body: ImReactionRequest): ImMessageDto

    @DELETE("api/im/messages/{id}/reaction")
    suspend fun clearReaction(@Path("id") id: Long): ImMessageDto

    // --- Receipts and typing ----------------------------------------------

    @POST("api/im/conversations/{id}/delivered")
    suspend fun delivered(@Path("id") conversationId: Long, @Body body: ImReceiptRequest): ImReceiptDto

    @POST("api/im/conversations/{id}/read")
    suspend fun read(@Path("id") conversationId: Long, @Body body: ImReceiptRequest): ImReceiptDto

    @POST("api/im/conversations/{id}/typing")
    suspend fun typing(@Path("id") conversationId: Long): ImSuccessDto
}
