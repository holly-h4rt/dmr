package com.example.downloadmanager

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import androidx.room.Room
import com.example.downloadmanager.data.AppDatabase
import com.example.downloadmanager.data.MIGRATION_1_2
import com.example.downloadmanager.data.MIGRATION_2_3
import com.example.downloadmanager.download.DownloadEngine
import com.example.downloadmanager.download.DownloadService

class App : Application() {
    lateinit var db: AppDatabase
        private set
    lateinit var engine: DownloadEngine
        private set

    override fun onCreate() {
        super.onCreate()
        db = Room.databaseBuilder(this, AppDatabase::class.java, "downloads.db")
            .addMigrations(MIGRATION_1_2, MIGRATION_2_3)
            .build()
        engine = DownloadEngine(this, db.dao())

        val channel = NotificationChannel(
            DownloadService.CHANNEL_ID,
            "Downloads",
            NotificationManager.IMPORTANCE_LOW
        )
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)

        engine.recoverInterrupted()
    }
}
