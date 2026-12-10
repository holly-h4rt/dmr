package com.example.downloadmanager.data

import androidx.room.Database
import androidx.room.RoomDatabase

@Database(entities = [DownloadItem::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun dao(): DownloadDao
}
