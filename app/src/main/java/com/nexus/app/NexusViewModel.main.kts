#!/usr/bin/env kotlin

package com.nexus.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nexus.app.data.db.ContentItemEntity
import com.nexus.app.data.db.NexusDatabase
import com.nexus.app.util.IntentParser
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch

class NexusViewModel(app: Application) : AndroidViewModel(app) {

    private val db = NexusDatabase.get(app)
    private val dao = db.contentItemDao()

    val allItems: StateFlow<List<ContentItemEntity>> = dao.getAll()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val _isProcessing = MutableStateFlow(false)
    val isProcessing = _isProcessing.asStateFlow()

    private val _statusMessage = MutableStateFlow("Ready")
    val statusMessage = _statusMessage.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    fun process(urlsText: String, command: String) {
        if (_isProcessing.value) return

        viewModelScope.launch(Dispatchers.IO) {
            _isProcessing.value = true
            _error.value = null

            try {
                val urls = urlsText.lines()
                    .map { it.trim() }
                    .filter { it.isNotBlank() }

                if (urls.isEmpty()) {
                    _error.value = "Please enter at least one URL"
                    return@launch
                }

                val parsed = IntentParser.parse(command)
                _statusMessage.value = "Mode: ${parsed.mode} | URLs: ${urls.size}"

                // Phase 1: just save a placeholder content item
                // Phase 2+: actual extraction and AI processing
                for (url in urls) {
                    val sourceType = when {
                        url.contains("youtube.com") || url.contains("youtu.be") -> "youtube"
                        else -> "web"
                    }

                    val item = ContentItemEntity(
                        sourceUrl = url,
                        sourceType = sourceType,
                        title = "Processing: ${url.take(50)}…",
                        extractedText = "(transcript/content will go here in Phase 3)"
                    )
                    dao.insert(item)
                }

                _statusMessage.value = "Saved ${urls.size} item(s) — extraction coming in Phase 3"

            } catch (e: Exception) {
                _error.value = "Error: ${e.message}"
            } finally {
                _isProcessing.value = false
            }
        }
    }

    fun deleteItem(item: ContentItemEntity) {
        viewModelScope.launch(Dispatchers.IO) {
            dao.delete(item)
        }
    }

    fun clearError() { _error.value = null }
}