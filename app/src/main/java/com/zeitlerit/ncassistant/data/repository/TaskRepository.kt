package com.zeitlerit.ncassistant.data.repository

import com.zeitlerit.ncassistant.data.api.ApiException
import com.zeitlerit.ncassistant.data.api.AssistantApi
import com.zeitlerit.ncassistant.data.api.InputStreamRequestBody
import com.zeitlerit.ncassistant.data.api.dto.ScheduleTaskRequest
import com.zeitlerit.ncassistant.data.api.dto.TaskDto
import com.zeitlerit.ncassistant.data.api.dto.TaskTypesData
import com.zeitlerit.ncassistant.data.api.requireSuccess
import com.zeitlerit.ncassistant.data.cache.OfflineCache
import com.zeitlerit.ncassistant.domain.Task
import com.zeitlerit.ncassistant.domain.TaskType
import com.zeitlerit.ncassistant.domain.sortedForDisplay
import com.zeitlerit.ncassistant.domain.toDomain
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.jsonPrimitive
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.ResponseBody
import retrofit2.Response
import java.io.InputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * A file being downloaded: its content as a stream (read it inside the callback
 * that received it; it is closed afterwards) plus what the server said about it.
 */
class DownloadedFile(
    val content: InputStream,
    val mimeType: String?,
    val fileName: String?,
)

@Singleton
class TaskRepository
    @Inject
    constructor(
        private val api: AssistantApi,
        private val cache: OfflineCache = OfflineCache.None,
        private val foreground: AppForeground = AppForeground.Always,
    ) {
        suspend fun taskTypes(): List<TaskType> {
            val account = cache.current()
            val data = api.taskTypes().ocs.data
            account.saveTaskTypes(data)
            return data.toTaskTypes()
        }

        /** The task types as of the last successful [taskTypes]; empty if there was none. */
        suspend fun cachedTaskTypes(): List<TaskType> =
            cache
                .current()
                .taskTypes()
                ?.toTaskTypes()
                .orEmpty()

        private fun TaskTypesData.toTaskTypes() = types.map { it.toDomain() }.sortedForDisplay()

        /** Task history for one type, newest first. Chat tasks are excluded by the server. */
        suspend fun tasks(taskTypeId: String?): List<Task> {
            val account = cache.current()
            val tasks =
                api
                    .tasks(taskTypeId)
                    .ocs.data.tasks
            if (taskTypeId != null) account.saveTasks(taskTypeId, tasks)
            return tasks.toHistory()
        }

        /** The history as of the last successful [tasks]; empty if there was none. */
        suspend fun cachedTasks(taskTypeId: String): List<Task> = cache.current().tasks(taskTypeId).toHistory()

        private fun List<TaskDto>.toHistory(): List<Task> =
            map { it.toDomain() }
                // Only tasks started from the Assistant UI, same filter as the web app.
                .filter { it.appId == null || it.appId == APP_ID }
                .sortedByDescending { it.id }

        suspend fun schedule(
            taskTypeId: String,
            input: Map<String, JsonElement>,
        ): Task =
            api
                .scheduleTask(ScheduleTaskRequest(input = input, type = taskTypeId, appId = APP_ID))
                .ocs.data.task
                .toDomain()

        suspend fun task(id: Long): Task =
            api
                .task(id)
                .ocs.data.task
                .toDomain()

        /**
         * Emits the task until it reaches a final status. Polls back off while the
         * task's status and progress stay the same, and pause while the app is in
         * the background (the server can send a notification instead).
         */
        fun observe(
            id: Long,
            intervalMillis: Long = POLL_INTERVAL_MS,
        ): Flow<Task> =
            flow {
                val pollDelay = PollDelay(intervalMillis)
                while (true) {
                    val task = task(id)
                    emit(task)
                    if (task.status.isFinished) break
                    foreground.awaitNextPoll(pollDelay, task.status to task.progress)
                }
            }

        suspend fun cancel(id: Long) {
            api.cancelTask(id).requireSuccess()
        }

        suspend fun delete(id: Long) {
            val account = cache.current()
            api.deleteTask(id).requireSuccess()
            account.deleteTask(id)
        }

        /** Position of a scheduled task in the processing queue (core API, NC 35+), 0 = next. */
        suspend fun queuePosition(taskId: Long): Int? = runCatching { api.taskQueuePosition(taskId).ocs.data }.getOrNull()

        /** Whether a "notify me when ready" request exists for the task. */
        suspend fun isNotifyRequested(taskId: Long): Boolean =
            api
                .notifyState(taskId)
                .ocs.data.id != null

        suspend fun cancelNotify(taskId: Long) {
            api.cancelNotifyWhenReady(taskId).requireSuccess()
        }

        /** Ask the server to send a Nextcloud notification when the task is done. */
        suspend fun notifyWhenReady(id: Long) {
            api.notifyWhenReady(id).requireSuccess()
        }

        /**
         * Uploads a local file into the user's Assistant folder; returns its file ID.
         * The content is streamed from [open] while it is sent.
         */
        suspend fun uploadInputFile(
            fileName: String,
            mimeType: String?,
            size: Long?,
            open: () -> InputStream,
        ): Long {
            val part =
                MultipartBody.Part.createFormData(
                    "data",
                    fileName,
                    InputStreamRequestBody(mimeType?.toMediaTypeOrNull(), size, open),
                )
            return api
                .uploadInputFile(fileName, part)
                .ocs.data.fileId
        }

        suspend fun uploadInputFile(
            fileName: String,
            mimeType: String?,
            bytes: ByteArray,
        ): Long = uploadInputFile(fileName, mimeType, bytes.size.toLong()) { bytes.inputStream() }

        /** Extracts the text content of an uploaded document (txt, md, docx, pdf, ...). */
        suspend fun parseTextFromFile(fileId: Long): String =
            api
                .parseFile(fileId)
                .ocs.data.parsedText

        suspend fun outputFilePreview(
            taskId: Long,
            fileId: Long,
        ): ByteArray =
            api
                .outputFilePreview(taskId, fileId)
                .requireSuccess()
                .body()
                ?.bytes() ?: throw ApiException("Empty preview")

        /** Downloads an output file and hands it to [consume] as a stream (never held in memory as a whole). */
        suspend fun <T> downloadOutputFile(
            taskId: Long,
            fileId: Long,
            consume: suspend (DownloadedFile) -> T,
        ): T = download({ api.outputFileDownload(taskId, fileId) }, consume)

        /** Downloads one of the user's own files (e.g. a task input or chat attachment), see [downloadOutputFile]. */
        suspend fun <T> downloadUserFile(
            fileId: Long,
            consume: suspend (DownloadedFile) -> T,
        ): T = download({ api.displayUserFile(fileId) }, consume)

        private suspend fun <T> download(
            request: suspend () -> Response<ResponseBody>,
            consume: suspend (DownloadedFile) -> T,
        ): T =
            // Reading and closing the body is network I/O.
            withContext(Dispatchers.IO) {
                val response = request().requireSuccess()
                val body = response.body() ?: throw ApiException("Empty file")
                body.use {
                    consume(
                        DownloadedFile(
                            content = it.byteStream(),
                            mimeType = it.contentType()?.let { type -> "${type.type}/${type.subtype}" },
                            fileName = parseContentDispositionFileName(response.headers()["Content-Disposition"]),
                        ),
                    )
                }
            }

        /** Copies an output file into the user's Nextcloud Assistant folder; returns the new path if known. */
        suspend fun saveOutputFile(
            taskId: Long,
            fileId: Long,
        ): String? {
            val data = api.saveOutputFile(taskId, fileId).ocs.data
            return (data as? JsonObject)?.get("path")?.let { runCatching { it.jsonPrimitive.content }.getOrNull() }
        }

        /** Creates a public share link for an output file; returns the share token. */
        suspend fun shareOutputFile(
            taskId: Long,
            fileId: Long,
        ): String =
            api
                .shareOutputFile(taskId, fileId)
                .ocs.data.shareToken

        companion object {
            const val APP_ID = "assistant"
            const val POLL_INTERVAL_MS = 2_000L
        }
    }

internal fun parseContentDispositionFileName(header: String?): String? {
    if (header == null) return null
    Regex("filename\\*=UTF-8''([^;]+)", RegexOption.IGNORE_CASE).find(header)?.let {
        return java.net.URLDecoder.decode(it.groupValues[1], "UTF-8")
    }
    return Regex("filename=\"?([^\";]+)\"?", RegexOption.IGNORE_CASE).find(header)?.groupValues?.get(1)
}
