package com.zeitlerit.ncassistant.data.api

import com.zeitlerit.ncassistant.data.api.dto.CapabilitiesData
import com.zeitlerit.ncassistant.data.api.dto.ChatMessageDto
import com.zeitlerit.ncassistant.data.api.dto.ChatSessionDto
import com.zeitlerit.ncassistant.data.api.dto.FileShareData
import com.zeitlerit.ncassistant.data.api.dto.NewMessageRequest
import com.zeitlerit.ncassistant.data.api.dto.NewSessionResponse
import com.zeitlerit.ncassistant.data.api.dto.OcsEnvelope
import com.zeitlerit.ncassistant.data.api.dto.ParsedTextData
import com.zeitlerit.ncassistant.data.api.dto.ScheduleTaskRequest
import com.zeitlerit.ncassistant.data.api.dto.SessionCheckDto
import com.zeitlerit.ncassistant.data.api.dto.TaskData
import com.zeitlerit.ncassistant.data.api.dto.TaskIdResponse
import com.zeitlerit.ncassistant.data.api.dto.TaskTypesData
import com.zeitlerit.ncassistant.data.api.dto.TasksData
import com.zeitlerit.ncassistant.data.api.dto.UpdateSessionRequest
import com.zeitlerit.ncassistant.data.api.dto.UploadedFileData
import com.zeitlerit.ncassistant.data.api.dto.UserData
import kotlinx.serialization.json.JsonElement
import okhttp3.MultipartBody
import okhttp3.ResponseBody
import retrofit2.Response
import retrofit2.http.Body
import retrofit2.http.DELETE
import retrofit2.http.GET
import retrofit2.http.HTTP
import retrofit2.http.Multipart
import retrofit2.http.PATCH
import retrofit2.http.POST
import retrofit2.http.PUT
import retrofit2.http.Part
import retrofit2.http.Path
import retrofit2.http.Query

private const val OCS = "ocs/v2.php"
private const val ASSISTANT = "$OCS/apps/assistant/api/v1"
private const val CHAT = "$OCS/apps/assistant/chat"

/**
 * Nextcloud core TaskProcessing API, the Assistant app's own OCS API and its
 * chat ("ChattyLLM") API. Paths are relative to the server root; the real
 * server is injected by [com.zeitlerit.ncassistant.data.network.AuthInterceptor].
 *
 * Every request carries `Accept: application/json` and `OCS-APIRequest: true`
 * (added by the interceptor), which also exempts the requests from CSRF checks.
 */
@Suppress("TooManyFunctions")
interface AssistantApi {
    // ---- Core --------------------------------------------------------------

    @GET("$OCS/cloud/capabilities")
    suspend fun capabilities(): OcsEnvelope<CapabilitiesData>

    @GET("$OCS/cloud/user")
    suspend fun currentUser(): OcsEnvelope<UserData>

    // ---- Task processing ---------------------------------------------------

    @GET("$ASSISTANT/task-types")
    suspend fun taskTypes(): OcsEnvelope<TaskTypesData>

    @GET("$ASSISTANT/tasks")
    suspend fun tasks(
        @Query("taskTypeId") taskTypeId: String? = null,
    ): OcsEnvelope<TasksData>

    @POST("$OCS/taskprocessing/schedule")
    suspend fun scheduleTask(
        @Body request: ScheduleTaskRequest,
    ): OcsEnvelope<TaskData>

    @GET("$OCS/taskprocessing/task/{id}")
    suspend fun task(
        @Path("id") id: Long,
    ): OcsEnvelope<TaskData>

    @POST("$OCS/taskprocessing/tasks/{id}/cancel")
    suspend fun cancelTask(
        @Path("id") id: Long,
    ): Response<ResponseBody>

    @DELETE("$OCS/taskprocessing/task/{id}")
    suspend fun deleteTask(
        @Path("id") id: Long,
    ): Response<ResponseBody>

    @POST("$ASSISTANT/task/{id}/notify")
    suspend fun notifyWhenReady(
        @Path("id") id: Long,
    ): Response<ResponseBody>

    @DELETE("$ASSISTANT/task/{id}/notify")
    suspend fun cancelNotifyWhenReady(
        @Path("id") id: Long,
    ): Response<ResponseBody>

    // ---- Files -------------------------------------------------------------

    @Multipart
    @POST("$ASSISTANT/input-file")
    suspend fun uploadInputFile(
        @Query("filename") filename: String,
        @Part data: MultipartBody.Part,
    ): OcsEnvelope<UploadedFileData>

    @POST("$ASSISTANT/parse-file")
    suspend fun parseFile(
        @Query("fileId") fileId: Long,
    ): OcsEnvelope<ParsedTextData>

    @GET("$ASSISTANT/file/{fileId}/display")
    suspend fun displayUserFile(
        @Path("fileId") fileId: Long,
    ): Response<ResponseBody>

    @GET("$ASSISTANT/task/{taskId}/output-file/{fileId}/preview")
    suspend fun outputFilePreview(
        @Path("taskId") taskId: Long,
        @Path("fileId") fileId: Long,
        @Query("x") width: Int = 512,
        @Query("y") height: Int = 512,
    ): Response<ResponseBody>

    @GET("$ASSISTANT/task/{taskId}/output-file/{fileId}/download")
    suspend fun outputFileDownload(
        @Path("taskId") taskId: Long,
        @Path("fileId") fileId: Long,
    ): Response<ResponseBody>

    @POST("$ASSISTANT/task/{taskId}/file/{fileId}/save")
    suspend fun saveOutputFile(
        @Path("taskId") taskId: Long,
        @Path("fileId") fileId: Long,
    ): OcsEnvelope<JsonElement>

    @POST("$ASSISTANT/task/{taskId}/file/{fileId}/share")
    suspend fun shareOutputFile(
        @Path("taskId") taskId: Long,
        @Path("fileId") fileId: Long,
    ): OcsEnvelope<FileShareData>

    // ---- Chat with AI ------------------------------------------------------

    @GET("$CHAT/sessions")
    suspend fun chatSessions(): List<ChatSessionDto>

    @PUT("$CHAT/new_session")
    suspend fun newChatSession(
        @Query("timestamp") timestamp: Long,
        @Query("title") title: String? = null,
    ): NewSessionResponse

    @PATCH("$CHAT/update_session")
    suspend fun updateChatSession(
        @Body request: UpdateSessionRequest,
    ): Response<ResponseBody>

    @HTTP(method = "DELETE", path = "$CHAT/delete_session")
    suspend fun deleteChatSession(
        @Query("sessionId") sessionId: Long,
    ): Response<ResponseBody>

    @GET("$CHAT/messages")
    suspend fun chatMessages(
        @Query("sessionId") sessionId: Long,
        @Query("limit") limit: Int,
        @Query("cursor") cursor: Int,
    ): List<ChatMessageDto>

    @PUT("$CHAT/new_message")
    suspend fun newChatMessage(
        @Body request: NewMessageRequest,
    ): ChatMessageDto

    @HTTP(method = "DELETE", path = "$CHAT/delete_message")
    suspend fun deleteChatMessage(
        @Query("messageId") messageId: Long,
        @Query("sessionId") sessionId: Long,
    ): Response<ResponseBody>

    @GET("$CHAT/generate")
    suspend fun generateChatResponse(
        @Query("sessionId") sessionId: Long,
        @Query("agencyConfirm") agencyConfirm: Int? = null,
    ): TaskIdResponse

    @GET("$CHAT/regenerate")
    suspend fun regenerateChatResponse(
        @Query("sessionId") sessionId: Long,
        @Query("messageId") messageId: Long,
    ): TaskIdResponse

    /** 200 + message when done, 417 while pending, 400 when failed. */
    @GET("$CHAT/check_generation")
    suspend fun checkChatGeneration(
        @Query("taskId") taskId: Long,
        @Query("sessionId") sessionId: Long,
    ): Response<ChatMessageDto>

    @GET("$CHAT/check_session")
    suspend fun checkChatSession(
        @Query("sessionId") sessionId: Long,
    ): SessionCheckDto

    @GET("$CHAT/generate_title")
    suspend fun generateChatTitle(
        @Query("sessionId") sessionId: Long,
    ): TaskIdResponse

    /** 200 + {"result": title} when done, 417 while pending. */
    @GET("$CHAT/check_title_generation")
    suspend fun checkChatTitleGeneration(
        @Query("taskId") taskId: Long,
        @Query("sessionId") sessionId: Long,
    ): Response<com.zeitlerit.ncassistant.data.api.dto.TitleResponse>
}
