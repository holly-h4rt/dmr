package com.s0ph13.drm.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.s0ph13.drm.App
import com.s0ph13.drm.data.DownloadItem
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class MainViewModel(app: Application) : AndroidViewModel(app) {
    private val container = app as App
    private val engine get() = container.engine

    val downloads: StateFlow<List<DownloadItem>> = container.db.dao().observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    /** Live bytes/second per running download id. */
    val speeds: StateFlow<Map<Long, Long>> get() = engine.speeds

    fun add(url: String, name: String) {
        viewModelScope.launch { engine.enqueue(url, name) }
    }

    fun pause(id: Long) = engine.pause(id)
    fun resume(id: Long) = engine.start(id)
    fun remove(id: Long) = engine.remove(id)
}
