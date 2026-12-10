package com.example.downloadmanager.download

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.IBinder
import android.text.format.Formatter
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.core.content.ContextCompat
import com.example.downloadmanager.App
import com.example.downloadmanager.ui.MainActivity
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/** Keeps the process alive while downloads run and shows aggregate progress. */
class DownloadService : Service() {

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private var observing = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val type = if (Build.VERSION.SDK_INT >= 29) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0
        ServiceCompat.startForeground(this, NOTIFICATION_ID, buildNotification("Downloading…", 0, true), type)
        if (!observing) {
            observing = true
            observe()
        }
        return START_NOT_STICKY
    }

    private fun observe() {
        val app = application as App
        val dao = app.db.dao()
        val nm = getSystemService(NotificationManager::class.java)
        scope.launch {
            combine(dao.observeActive(), app.engine.speeds) { active, speeds -> active to speeds }
                .collect { (active, speeds) ->
                    if (active.isEmpty()) {
                        ServiceCompat.stopForeground(this@DownloadService, ServiceCompat.STOP_FOREGROUND_REMOVE)
                        stopSelf()
                        return@collect
                    }
                    val known = active.filter { it.totalBytes > 0 }
                    val total = known.sumOf { it.totalBytes }
                    val done = known.sumOf { it.downloadedBytes }
                    val percent = if (total > 0) (done * 100 / total).toInt() else 0
                    val title = if (active.size == 1) active.first().fileName else "${active.size} downloads"
                    val bps = known.sumOf { speeds[it.id] ?: 0L }
                    val eta = etaSeconds(total - done, bps)
                    val text = buildString {
                        append(if (total <= 0) "Downloading" else "$percent%")
                        if (bps > 0) append(" • ${Formatter.formatShortFileSize(this@DownloadService, bps)}/s")
                        if (eta != null) append(" • ${formatDuration(eta)} left")
                    }
                    nm.notify(NOTIFICATION_ID, buildNotification(title, percent, total <= 0, text))
                }
        }
    }

    private fun buildNotification(
        title: String,
        percent: Int,
        indeterminate: Boolean,
        text: String? = null
    ) =
        NotificationCompat.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.stat_sys_download)
            .setContentTitle(title)
            .setContentText(text ?: if (indeterminate) "Downloading" else "$percent%")
            .setProgress(100, percent, indeterminate)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(
                PendingIntent.getActivity(
                    this, 0, Intent(this, MainActivity::class.java),
                    PendingIntent.FLAG_IMMUTABLE
                )
            )
            .build()

    override fun onDestroy() {
        scope.cancel()
        super.onDestroy()
    }

    companion object {
        const val CHANNEL_ID = "downloads"
        private const val NOTIFICATION_ID = 1

        fun start(context: Context) {
            runCatching {
                ContextCompat.startForegroundService(context, Intent(context, DownloadService::class.java))
            }
        }
    }
}
