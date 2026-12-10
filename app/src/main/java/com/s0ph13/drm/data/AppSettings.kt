package com.s0ph13.drm.data

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/**
 * User preferences. Currently just the download folder, stored as a Storage Access Framework
 * tree Uri (`content://.../tree/...`). `null` means the default location.
 */
class AppSettings(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)
    private val _downloadTreeUri = MutableStateFlow(prefs.getString(KEY_TREE_URI, null))

    val downloadTreeUri: StateFlow<String?> = _downloadTreeUri.asStateFlow()

    fun setDownloadTreeUri(uri: String?) {
        prefs.edit().apply {
            if (uri == null) remove(KEY_TREE_URI) else putString(KEY_TREE_URI, uri)
        }.apply()
        _downloadTreeUri.value = uri
    }

    private companion object {
        const val KEY_TREE_URI = "download_tree_uri"
    }
}

/** True if we still hold a persisted write grant for [tree] (the user can revoke it in system settings). */
fun hasWriteAccess(context: Context, tree: Uri): Boolean =
    context.contentResolver.persistedUriPermissions.any { it.uri == tree && it.isWritePermission }

/** Human-readable form of a tree Uri, e.g. "Internal storage/Download/Movies". */
fun describeFolder(treeUri: String): String {
    val id = runCatching { DocumentsContract.getTreeDocumentId(Uri.parse(treeUri)) }.getOrNull()
        ?: return treeUri
    val volume = id.substringBefore(':')
    val path = id.substringAfter(':', "")
    val root = if (volume == "primary") "Internal storage" else volume
    return if (path.isEmpty()) root else "$root/$path"
}
