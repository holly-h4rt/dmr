package com.example.downloadmanager.download

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.SystemClock
import android.provider.MediaStore
import android.webkit.MimeTypeMap
import androidx.annotation.RequiresApi
import com.example.downloadmanager.data.DownloadDao
import com.example.downloadmanager.data.DownloadItem
import com.example.downloadmanager.data.Status
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit

/**
 * Runs downloads with HTTP Range resume, a parallelism limit, pause/resume/cancel.
 * State lives in Room; the UI and the foreground service just observe the database.
 */
class DownloadEngine(
    private val context: Context,
    private val dao: DownloadDao
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val jobs = ConcurrentHashMap<Long, Job>()
    private val limiter = Semaphore(MAX_PARALLEL)

    private val client = OkHttpClient.Builder()
        .connectTimeout(15, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    fun recoverInterrupted() {
        scope.launch { dao.pauseInterrupted() }
    }

    suspend fun enqueue(url: String, requestedName: String?): Long {
        val name = sanitize(requestedName?.takeIf { it.isNotBlank() } ?: guessFileName(url))
        val dir = context.getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS) ?: context.filesDir
        dir.mkdirs()
        val file = uniqueFile(dir, name)
        file.createNewFile() // reserve the name
        val id = dao.insert(
            DownloadItem(url = url, fileName = file.name, filePath = file.absolutePath)
        )
        start(id)
        return id
    }

    /** Starts a new download or resumes a paused/failed one. */
    @Synchronized
    fun start(id: Long) {
        val previous = jobs[id]
        if (previous?.isActive == true) return
        jobs[id] = scope.launch {
            previous?.join() // let a cancelled run finish releasing the file first
            dao.updateStatus(id, Status.QUEUED, null)
            DownloadService.start(context)
            limiter.withPermit { download(id) }
        }
    }

    fun pause(id: Long) {
        scope.launch {
            val job = jobs[id]
            dao.pause(id)
            job?.cancelAndJoin()
        }
    }

    /** Cancels if running, deletes the partial/complete file and the record. */
    fun remove(id: Long) {
        scope.launch {
            val item = dao.get(id)
            jobs.remove(id)?.cancelAndJoin()
            item?.let {
                File(it.filePath).delete()
                it.publicUri?.let { uri ->
                    runCatching { context.contentResolver.delete(Uri.parse(uri), null, null) }
                }
            }
            dao.delete(id)
        }
    }

    private suspend fun download(id: Long) {
        val item = dao.get(id) ?: return
        val file = File(item.filePath)
        dao.updateStatus(id, Status.DOWNLOADING, null)
        try {
            var offset = if (file.exists()) file.length() else 0L
            val request = Request.Builder()
                .url(item.url)
                .apply { if (offset > 0) header("Range", "bytes=$offset-") }
                .build()

            client.newCall(request).execute().use { response ->
                if (response.code == 416) {
                    val total = response.header("Content-Range")
                        ?.substringAfter('/')?.toLongOrNull()
                    if (total != null && total == offset) {
                        finish(id, file, offset, item.fileName)
                        return
                    }
                    file.delete()
                    file.createNewFile()
                    throw IOException("Partial file no longer matches the server; restarting. Tap Retry.")
                }
                if (!response.isSuccessful) throw IOException("HTTP ${response.code}")

                val append = response.code == 206
                if (!append) offset = 0 // server ignored Range: start over
                val body = response.body ?: throw IOException("Empty response")
                val length = body.contentLength()
                val total = if (length >= 0) length + offset else -1L
                var done = offset
                dao.updateProgress(id, done, total)

                FileOutputStream(file, append).use { out ->
                    body.byteStream().use { input ->
                        val buffer = ByteArray(BUFFER_SIZE)
                        var lastReport = 0L
                        while (true) {
                            currentCoroutineContext().ensureActive()
                            val read = input.read(buffer)
                            if (read == -1) break
                            out.write(buffer, 0, read)
                            done += read
                            val now = SystemClock.elapsedRealtime()
                            if (now - lastReport >= PROGRESS_INTERVAL_MS) {
                                dao.updateProgress(id, done, total)
                                lastReport = now
                            }
                        }
                    }
                }
                if (total > 0 && done != total) throw IOException("Incomplete download")
                finish(id, file, done, item.fileName)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            dao.updateStatus(id, Status.FAILED, e.message ?: e.javaClass.simpleName)
        }
    }

    /**
     * Marks the download complete. On Android 10+ the finished file is first moved into the
     * public Downloads collection; if that fails (or on older versions) it stays in the
     * app-specific folder.
     */
    private suspend fun finish(id: Long, file: File, bytes: Long, displayName: String) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val published = publishToDownloads(file, displayName)
            if (published != null) {
                dao.completePublished(id, bytes, published.first, published.second)
                file.delete()
                return
            }
        }
        dao.complete(id, bytes)
    }

    /** Copies [file] into MediaStore.Downloads. Returns (uri, final display name) or null on failure. */
    @RequiresApi(Build.VERSION_CODES.Q)
    private suspend fun publishToDownloads(file: File, displayName: String): Pair<String, String>? {
        val resolver = context.contentResolver
        val mime = MimeTypeMap.getSingleton()
            .getMimeTypeFromExtension(file.extension.lowercase()) ?: "application/octet-stream"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, displayName)
            put(MediaStore.Downloads.MIME_TYPE, mime)
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
            put(MediaStore.Downloads.IS_PENDING, 1)
        }
        val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: return null
        try {
            val out = resolver.openOutputStream(uri) ?: throw IOException("Cannot open output stream")
            out.use { output ->
                file.inputStream().use { input ->
                    val buffer = ByteArray(BUFFER_SIZE)
                    while (true) {
                        currentCoroutineContext().ensureActive()
                        val read = input.read(buffer)
                        if (read == -1) break
                        output.write(buffer, 0, read)
                    }
                }
            }
            resolver.update(uri, ContentValues().apply { put(MediaStore.Downloads.IS_PENDING, 0) }, null, null)
            // MediaStore renames on collision ("name (1).ext"), so read back the real name.
            val finalName = resolver.query(uri, arrayOf(MediaStore.Downloads.DISPLAY_NAME), null, null, null)
                ?.use { if (it.moveToFirst()) it.getString(0) else null } ?: displayName
            return uri.toString() to finalName
        } catch (e: Exception) {
            runCatching { resolver.delete(uri, null, null) } // don't leave a pending/partial entry
            if (e is CancellationException) throw e
            return null
        }
    }

    private fun guessFileName(url: String): String {
        val last = url.toHttpUrlOrNull()?.pathSegments?.lastOrNull { it.isNotBlank() }
        return last ?: "download_${System.currentTimeMillis()}"
    }

    private fun sanitize(name: String): String =
        name.replace(Regex("[\\\\/:*?\"<>|]"), "_").trim().ifEmpty { "download" }

    private fun uniqueFile(dir: File, name: String): File {
        var candidate = File(dir, name)
        if (!candidate.exists()) return candidate
        val base = candidate.nameWithoutExtension
        val ext = candidate.extension.let { if (it.isEmpty()) "" else ".$it" }
        var i = 1
        while (candidate.exists()) {
            candidate = File(dir, "$base ($i)$ext")
            i++
        }
        return candidate
    }

    private companion object {
        const val MAX_PARALLEL = 3
        const val BUFFER_SIZE = 64 * 1024
        const val PROGRESS_INTERVAL_MS = 500L
    }
}
