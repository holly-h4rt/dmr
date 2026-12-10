package com.example.downloadmanager.download

import android.content.Context
import android.os.Environment
import android.os.SystemClock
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
            item?.let { File(it.filePath).delete() }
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
                        dao.complete(id, offset)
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
                dao.complete(id, done)
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            dao.updateStatus(id, Status.FAILED, e.message ?: e.javaClass.simpleName)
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
