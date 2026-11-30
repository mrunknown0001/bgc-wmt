package com.wmt.app.data.im

import android.app.DownloadManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Environment
import android.provider.OpenableColumns
import androidx.core.content.FileProvider
import com.wmt.app.data.remote.SessionManager
import com.wmt.app.di.MediaClient
import com.wmt.app.domain.im.ImAttachment
import com.wmt.app.domain.im.PendingFile
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** How opening a chat attachment went. */
sealed interface OpenResult {
    data class Opened(val intent: Intent) : OpenResult

    /** 410 `attachment_expired`: purged by retention. */
    data object Expired : OpenResult

    /** 404: the message was deleted, or I am no longer in the conversation. */
    data object Gone : OpenResult

    data class Failed(val message: String) : OpenResult
}

/**
 * Chat files on the device: what a picked file is called and how big it is, and opening
 * or saving a received one. Downloads go through the media client, which adds the bearer
 * token only for the configured server and streams instead of buffering.
 */
@Singleton
class ImAttachmentFiles @Inject constructor(
    @ApplicationContext private val context: Context,
    @MediaClient private val client: OkHttpClient,
    private val sessionManager: SessionManager,
) {

    /** Name and size of a picked file, keeping read access for a later retry. */
    fun describe(uri: Uri): PendingFile {
        runCatching {
            context.contentResolver.takePersistableUriPermission(uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        var name: String? = null
        var size: Long? = null
        runCatching {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        name = cursor.getString(0)
                        size = if (cursor.isNull(1)) null else cursor.getLong(1)
                    }
                }
        }
        return PendingFile(uri = uri.toString(), name = name ?: uri.lastPathSegment ?: "file", size = size)
    }

    /** Downloads [attachment] to the cache and builds the intent that opens it. */
    suspend fun open(attachment: ImAttachment): OpenResult = withContext(Dispatchers.IO) {
        val url = attachment.apiUrl ?: return@withContext OpenResult.Expired
        runCatching {
            client.newCall(Request.Builder().url(url).build()).execute().use { response ->
                when (response.code) {
                    410 -> return@runCatching OpenResult.Expired
                    404 -> return@runCatching OpenResult.Gone
                }
                if (!response.isSuccessful) return@runCatching OpenResult.Failed("Couldn't open the file (${response.code}).")
                val body = response.body ?: return@runCatching OpenResult.Failed("Couldn't open the file.")
                val dir = File(context.cacheDir, CACHE_DIR).apply { mkdirs() }
                val file = File(dir, "${attachment.id}-${safeName(attachment.name)}")
                file.outputStream().use { out -> body.byteStream().use { it.copyTo(out) } }
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val mime = attachment.mimeType ?: response.header("Content-Type") ?: "application/octet-stream"
                OpenResult.Opened(
                    Intent(Intent.ACTION_VIEW).apply {
                        setDataAndType(uri, mime)
                        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
                    },
                )
            }
        }.getOrElse { OpenResult.Failed("Couldn't open the file. Check your connection.") }
    }

    /**
     * Saves [attachment] to Downloads with the system download manager, which shows its
     * own progress and completion notification.
     */
    fun save(attachment: ImAttachment): Boolean {
        val url = attachment.apiUrl ?: return false
        return runCatching {
            val request = DownloadManager.Request(Uri.parse(url))
                .setTitle(attachment.name)
                .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, safeName(attachment.name))
            bearerFor(url)?.let { request.addRequestHeader("Authorization", it) }
            context.getSystemService(DownloadManager::class.java).enqueue(request)
            true
        }.getOrDefault(false)
    }

    /** The token goes only to our own server, never to a host a payload names. */
    private fun bearerFor(url: String): String? {
        val token = sessionManager.token?.takeIf { it.isNotBlank() } ?: return null
        val server = sessionManager.serverUrl?.toHttpUrlOrNull()?.host ?: return null
        val host = url.toHttpUrlOrNull()?.host ?: return null
        return if (host.equals(server, ignoreCase = true)) "Bearer $token" else null
    }

    private fun safeName(name: String): String = name.replace(Regex("[\\\\/:*?\"<>|]"), "_").ifBlank { "file" }

    private companion object {
        const val CACHE_DIR = "im"
    }
}
