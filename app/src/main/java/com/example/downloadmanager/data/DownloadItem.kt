package com.example.downloadmanager.data

import androidx.room.Entity
import androidx.room.PrimaryKey

enum class Status { QUEUED, DOWNLOADING, PAUSED, COMPLETED, FAILED }

@Entity(tableName = "downloads")
data class DownloadItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val url: String,
    val fileName: String,
    val filePath: String,
    val totalBytes: Long = -1,
    val downloadedBytes: Long = 0,
    val status: Status = Status.QUEUED,
    val error: String? = null,
    /** content:// Uri in public Downloads once published via MediaStore (API 29+); null otherwise. */
    val publicUri: String? = null,
    /** Validators from the original response, used to detect a changed file on resume. */
    val etag: String? = null,
    val lastModified: String? = null,
    val createdAt: Long = System.currentTimeMillis()
)
