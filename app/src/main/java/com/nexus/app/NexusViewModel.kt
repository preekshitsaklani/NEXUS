package com.nexus.app

import android.app.Application
import android.app.NotificationManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.nexus.app.ai.NexusLLM
import androidx.datastore.preferences.core.edit
import com.nexus.app.data.db.ChatMessageEntity
import com.nexus.app.data.db.ContentItemEntity
import com.nexus.app.data.db.ExerciseLogEntity
import com.nexus.app.data.db.FocusCallLogEntity
import com.nexus.app.data.db.FocusSessionEntity
import com.nexus.app.data.db.FoodLogEntity
import com.nexus.app.data.db.GlobalChatMessageEntity
import com.nexus.app.data.db.HealthProfileEntity
import com.nexus.app.data.db.NexusDatabase
import com.nexus.app.data.db.VoiceRecallEntity
import com.nexus.app.data.db.WatchlistItemEntity
import com.nexus.app.data.db.WaterLogEntity
import com.nexus.app.data.db.LinkScanEntity
import com.nexus.app.data.model.LinkScanResult
import com.nexus.app.data.model.VoicemailInfo
import com.nexus.app.data.model.WatchlistMetadataPreview
import com.nexus.app.data.prefs.PreferencesKeys
import com.nexus.app.data.prefs.dataStore
import com.nexus.app.util.IntentParser
import com.nexus.app.util.ParsedCommand
import com.chaquo.python.Python
import com.chaquo.python.PyObject
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.nexus.app.workers.GmailSyncWorker
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import java.util.concurrent.TimeUnit

@OptIn(ExperimentalCoroutinesApi::class)
class NexusViewModel(app: Application) : AndroidViewModel(app) {

    enum class TimerState { IDLE, RUNNING, PAUSED, FINISHED }

    companion object {
        private const val TAG = "NexusViewModel"
        private const val FOCUS_CHANNEL_ID = "focus_timer"
        private const val FOCUS_NOTIF_ID = 1001
        private const val BREAK_CHANNEL_ID = "focus_breaks"
        private const val BREAK_NOTIF_BODY_ID = 1002
        private const val BREAK_NOTIF_EYE_ID  = 1003
        private const val FOCUS_PREFS_NAME = "focus_mode"
    }

    private val db = NexusDatabase.get(app)
    private val dao = db.contentItemDao()
    private val chatDao = db.chatMessageDao()
    private val focusDao = db.focusSessionDao()
    private val channelDao = db.subscribedChannelDao()
    private val watchlistDao = db.watchlistDao()
    private val globalChatDao = db.globalChatDao()
    private val calendarDao = db.calendarEventDao()
    private val healthProfileDao = db.healthProfileDao()
    private val foodLogDao = db.foodLogDao()
    private val exerciseLogDao = db.exerciseLogDao()
    private val waterLogDao = db.waterLogDao()
    private val linkScanDao    = db.linkScanDao()
    private val voiceRecallDao = db.voiceRecallDao()
    private val focusCallLogDao = db.focusCallLogDao()
    private val currentSessionId = System.currentTimeMillis()
    private val llm = NexusLLM(app)

    private val orchestrator by lazy {
        com.nexus.app.ai.orchestrator.NexusOrchestrator(
            classifiers = listOf(
                com.nexus.app.ai.orchestrator.RulesClassifier(),
                com.nexus.app.ai.orchestrator.LlmIntentClassifier { p, t -> llm.generate(p, t) }
            ),
            tools = listOf(
                com.nexus.app.ai.orchestrator.StockQuoteTool(),
                com.nexus.app.ai.orchestrator.WebAnswerTool(),
                com.nexus.app.ai.orchestrator.MediaInfoTool()
            ).associateBy { it.intent },
            generate = { p, t -> llm.generate(p, t) },
            onStatus = { s -> _streamingMessage.value = s?.let { "⏳ $it" } ?: "" }
        )
    }
    private val prefs = app.dataStore

    val allItems: StateFlow<List<ContentItemEntity>> = dao.getAll()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val _isProcessing = MutableStateFlow(false)
    val isProcessing = _isProcessing.asStateFlow()

    private val _statusMessage = MutableStateFlow("Starting up...")
    val statusMessage = _statusMessage.asStateFlow()

    private val _error = MutableStateFlow<String?>(null)
    val error = _error.asStateFlow()

    private val _isModelLoaded = MutableStateFlow(false)
    val isModelLoaded = _isModelLoaded.asStateFlow()

    private val _loadedModelName = MutableStateFlow<String?>(null)
    val loadedModelName = _loadedModelName.asStateFlow()

    private val _loadedModelSizeMb = MutableStateFlow(0L)
    val loadedModelSizeMb = _loadedModelSizeMb.asStateFlow()

    private val _isModelLoading = MutableStateFlow(false)
    val isModelLoading = _isModelLoading.asStateFlow()

    private val _modelLoadingName = MutableStateFlow<String?>(null)
    val modelLoadingName = _modelLoadingName.asStateFlow()

    private val _streamingMessage = MutableStateFlow("")
    val streamingMessage = _streamingMessage.asStateFlow()

    val defaultCommand: StateFlow<String> = prefs.data
        .map { it[PreferencesKeys.DEFAULT_COMMAND] ?: "study 3 days" }
        .stateIn(viewModelScope, SharingStarted.Lazily, "study 3 days")

    fun setDefaultCommand(cmd: String) {
        viewModelScope.launch {
            prefs.edit { it[PreferencesKeys.DEFAULT_COMMAND] = cmd }
        }
    }

    val screenshotIndexingEnabled: StateFlow<Boolean> = prefs.data
        .map { it[PreferencesKeys.SCREENSHOT_INDEXING_ENABLED] ?: false }
        .stateIn(viewModelScope, SharingStarted.Lazily, false)

    fun setScreenshotIndexingEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefs.edit { it[PreferencesKeys.SCREENSHOT_INDEXING_ENABLED] = enabled }
        }
    }

    val monitoredScreenshotPaths: StateFlow<Set<String>> = prefs.data
        .map { it[PreferencesKeys.SCREENSHOT_MONITORED_PATHS] ?: emptySet() }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptySet())

    fun addMonitoredPath(path: String) {
        viewModelScope.launch {
            prefs.edit {
                val current = it[PreferencesKeys.SCREENSHOT_MONITORED_PATHS] ?: emptySet()
                it[PreferencesKeys.SCREENSHOT_MONITORED_PATHS] = current + path
            }
        }
    }

    fun removeMonitoredPath(path: String) {
        viewModelScope.launch {
            prefs.edit {
                val current = it[PreferencesKeys.SCREENSHOT_MONITORED_PATHS] ?: emptySet()
                it[PreferencesKeys.SCREENSHOT_MONITORED_PATHS] = current - path
            }
        }
    }

    private fun processUnsummarizedScreenshots() {
        viewModelScope.launch(Dispatchers.IO) {
            if (!llm.isReady) return@launch
            try {
                val pending = dao.getUnsummarizedScreenshots()
                Log.i(TAG, "Found ${pending.size} un-summarized screenshots")
                for (item in pending) {
                    if (!llm.isReady) break
                    try {
                        val summary = llm.generateScreenshotContext(item.extractedText)
                        dao.update(item.copy(summaryJson = summary))
                        Log.i(TAG, "Summarized screenshot: ${item.title}")
                    } catch (e: Exception) {
                        Log.e(TAG, "Failed to summarize screenshot ${item.title}", e)
                    }
                }
            } catch (e: Exception) {
                Log.e(TAG, "Screenshot summarization batch failed", e)
            }
        }
    }

    // ═══════════════════════════════════════════════════════
    // GMAIL NEWSLETTERS — Phase 8
    // ═══════════════════════════════════════════════════════

    val gmailEmail: StateFlow<String> = prefs.data
        .map { it[PreferencesKeys.GMAIL_EMAIL] ?: "" }
        .stateIn(viewModelScope, SharingStarted.Lazily, "")

    val gmailAppPassword: StateFlow<String> = prefs.data
        .map { it[PreferencesKeys.GMAIL_APP_PASSWORD] ?: "" }
        .stateIn(viewModelScope, SharingStarted.Lazily, "")

    val gmailLabel: StateFlow<String> = prefs.data
        .map { it[PreferencesKeys.GMAIL_LABEL] ?: "INBOX" }
        .stateIn(viewModelScope, SharingStarted.Lazily, "INBOX")

    val gmailSyncEnabled: StateFlow<Boolean> = prefs.data
        .map { it[PreferencesKeys.GMAIL_SYNC_ENABLED] ?: false }
        .stateIn(viewModelScope, SharingStarted.Lazily, false)

    private val _isGmailSyncing = MutableStateFlow(false)
    val isGmailSyncing = _isGmailSyncing.asStateFlow()

    fun setGmailCredentials(email: String, password: String) {
        viewModelScope.launch {
            prefs.edit {
                it[PreferencesKeys.GMAIL_EMAIL] = email
                it[PreferencesKeys.GMAIL_APP_PASSWORD] = password
            }
        }
    }

    fun setGmailLabel(label: String) {
        viewModelScope.launch {
            prefs.edit { it[PreferencesKeys.GMAIL_LABEL] = label }
        }
    }

    fun setGmailSyncEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefs.edit { it[PreferencesKeys.GMAIL_SYNC_ENABLED] = enabled }
        }
        val wm = WorkManager.getInstance(getApplication())
        if (enabled) {
            val request = PeriodicWorkRequestBuilder<GmailSyncWorker>(24, TimeUnit.HOURS)
                .setConstraints(
                    Constraints.Builder()
                        .setRequiredNetworkType(NetworkType.CONNECTED)
                        .build()
                )
                .build()
            wm.enqueueUniquePeriodicWork(
                "gmail_sync_periodic",
                ExistingPeriodicWorkPolicy.KEEP,
                request
            )
        } else {
            wm.cancelUniqueWork("gmail_sync_periodic")
        }
    }

    fun syncGmailNow() {
        if (_isGmailSyncing.value) return
        _isGmailSyncing.value = true
        val request = OneTimeWorkRequestBuilder<GmailSyncWorker>().build()
        WorkManager.getInstance(getApplication()).enqueueUniqueWork(
            "gmail_sync_now",
            ExistingWorkPolicy.KEEP,
            request
        )
        // Reset flag after a short delay — items will appear in Library via Room Flow
        viewModelScope.launch {
            delay(3000L)
            _isGmailSyncing.value = false
        }
    }

    // ═══════════════════════════════════════════════════════
    // YOUTUBE SUBSCRIPTION MONITOR — Phase 9
    // ═══════════════════════════════════════════════════════

    val ytMonitorEnabled: StateFlow<Boolean> = prefs.data
        .map { it[PreferencesKeys.YT_MONITOR_ENABLED] ?: false }
        .stateIn(viewModelScope, SharingStarted.Lazily, false)

    val ytMonitorHour: StateFlow<Int> = prefs.data
        .map { it[PreferencesKeys.YT_MONITOR_HOUR] ?: 21 }
        .stateIn(viewModelScope, SharingStarted.Lazily, 21)

    val ytMonitorMinute: StateFlow<Int> = prefs.data
        .map { it[PreferencesKeys.YT_MONITOR_MINUTE] ?: 0 }
        .stateIn(viewModelScope, SharingStarted.Lazily, 0)

    val subscribedChannels: StateFlow<List<com.nexus.app.data.db.SubscribedChannelEntity>> =
        channelDao.getAll()
            .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val _isResolvingChannel = MutableStateFlow(false)
    val isResolvingChannel = _isResolvingChannel.asStateFlow()

    private val _channelResolveError = MutableStateFlow<String?>(null)
    val channelResolveError = _channelResolveError.asStateFlow()

    fun setYtMonitorEnabled(enabled: Boolean) {
        viewModelScope.launch {
            prefs.edit { it[PreferencesKeys.YT_MONITOR_ENABLED] = enabled }
        }
        if (enabled) scheduleYtMonitor() else WorkManager.getInstance(getApplication()).cancelUniqueWork("yt_monitor_daily")
    }

    fun setYtMonitorTime(hour: Int, minute: Int) {
        viewModelScope.launch {
            prefs.edit {
                it[PreferencesKeys.YT_MONITOR_HOUR]   = hour
                it[PreferencesKeys.YT_MONITOR_MINUTE] = minute
            }
        }
        if (ytMonitorEnabled.value) scheduleYtMonitor(hour, minute)
    }

    private fun scheduleYtMonitor(hour: Int = ytMonitorHour.value, minute: Int = ytMonitorMinute.value) {
        val now    = java.util.Calendar.getInstance()
        val target = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, hour)
            set(java.util.Calendar.MINUTE, minute)
            set(java.util.Calendar.SECOND, 0)
            set(java.util.Calendar.MILLISECOND, 0)
            if (!after(now)) add(java.util.Calendar.DAY_OF_YEAR, 1)
        }
        val initialDelayMs = target.timeInMillis - now.timeInMillis
        val request = androidx.work.PeriodicWorkRequestBuilder<com.nexus.app.workers.YouTubeMonitorWorker>(
            24, TimeUnit.HOURS
        )
            .setInitialDelay(initialDelayMs, TimeUnit.MILLISECONDS)
            .build()
        WorkManager.getInstance(getApplication()).enqueueUniquePeriodicWork(
            "yt_monitor_daily",
            ExistingPeriodicWorkPolicy.UPDATE,
            request
        )
    }

    fun addSubscribedChannel(url: String) {
        if (_isResolvingChannel.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _isResolvingChannel.value = true
            _channelResolveError.value = null
            try {
                val py      = Python.getInstance()
                val monitor = py.getModule("aggregation.yt_channel_monitor")
                val jsonStr = monitor.callAttr("resolve_channel_id_json", url).toString()
                val result  = org.json.JSONObject(jsonStr)

                if (!result.optBoolean("success", false)) {
                    _channelResolveError.value = result.optString("error", "Could not resolve channel.")
                    return@launch
                }

                val channelId   = result.optString("channel_id", "")
                val channelName = result.optString("channel_name", channelId)

                if (channelId.isBlank()) {
                    _channelResolveError.value = "Invalid channel URL."
                    return@launch
                }

                channelDao.insert(
                    com.nexus.app.data.db.SubscribedChannelEntity(
                        channelId   = channelId,
                        channelName = channelName,
                        channelUrl  = url
                    )
                )
            } catch (e: Exception) {
                _channelResolveError.value = "Error: ${e.message}"
            } finally {
                _isResolvingChannel.value = false
            }
        }
    }

    fun removeSubscribedChannel(channel: com.nexus.app.data.db.SubscribedChannelEntity) {
        viewModelScope.launch(Dispatchers.IO) { channelDao.delete(channel) }
    }

    fun importChannelsFromCsv(csvText: String) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val py      = Python.getInstance()
                val monitor = py.getModule("aggregation.yt_channel_monitor")
                val jsonStr = monitor.callAttr("parse_takeout_csv_json", csvText).toString()
                val arr     = org.json.JSONArray(jsonStr)
                for (i in 0 until arr.length()) {
                    val item  = arr.getJSONObject(i)
                    val cid   = item.optString("channel_id", "")
                    val cname = item.optString("channel_name", "")
                    val curl  = item.optString("channel_url", "")
                    if (cid.isBlank()) continue
                    channelDao.insert(
                        com.nexus.app.data.db.SubscribedChannelEntity(
                            channelId   = cid,
                            channelName = cname.ifBlank { cid },
                            channelUrl  = curl
                        )
                    )
                }
            } catch (e: Exception) {
                Log.w(TAG, "CSV import failed: ${e.message}")
            }
        }
    }

    fun clearChannelResolveError() { _channelResolveError.value = null }

    fun setCalendarEnabled(enabled: Boolean) {
        viewModelScope.launch { prefs.edit { it[PreferencesKeys.CALENDAR_ENABLED] = enabled } }
        scheduleCalendarWorker(enabled)
    }

    fun setCalendarWorkerTime(hour: Int, minute: Int) {
        viewModelScope.launch {
            prefs.edit {
                it[PreferencesKeys.CALENDAR_WORKER_HOUR] = hour
                it[PreferencesKeys.CALENDAR_WORKER_MINUTE] = minute
            }
        }
        if (calendarEnabled.value) scheduleCalendarWorker(true)
    }

    fun onCalendarPermissionResult(granted: Boolean) {
        if (!granted) {
            viewModelScope.launch(Dispatchers.IO) {
                globalChatDao.insert(GlobalChatMessageEntity(
                    role = "system",
                    content = "Calendar permission denied. Enable it in Android Settings to use calendar features.",
                    commandType = "warning",
                    sessionId = currentSessionId
                ))
            }
        }
    }

    private fun scheduleCalendarWorker(enabled: Boolean) {
        val wm = WorkManager.getInstance(getApplication())
        if (enabled) {
            val initialDelay = calculateInitialDelay(calendarWorkerHour.value, calendarWorkerMinute.value)
            val request = PeriodicWorkRequestBuilder<com.nexus.app.workers.CalendarReminderWorker>(
                24, TimeUnit.HOURS
            ).setInitialDelay(initialDelay, TimeUnit.MILLISECONDS).build()
            wm.enqueueUniquePeriodicWork(
                "calendar_reminder_periodic",
                ExistingPeriodicWorkPolicy.UPDATE,
                request
            )
        } else {
            wm.cancelUniqueWork("calendar_reminder_periodic")
        }
    }

    private fun calculateInitialDelay(hour: Int, minute: Int): Long {
        val now = java.util.Calendar.getInstance()
        val target = java.util.Calendar.getInstance().apply {
            set(java.util.Calendar.HOUR_OF_DAY, hour)
            set(java.util.Calendar.MINUTE, minute)
            set(java.util.Calendar.SECOND, 0)
            if (before(now)) add(java.util.Calendar.DATE, 1)
        }
        return target.timeInMillis - now.timeInMillis
    }

    fun unloadModel() {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                llm.unload()
                _isModelLoaded.value = false
                _loadedModelName.value = null
                _loadedModelSizeMb.value = 0L
                _statusMessage.value = "No model loaded. Tap 'Select .gguf Model File' to load one."
            } catch (e: Exception) {
                Log.e(TAG, "Unload failed", e)
            }
        }
    }

    fun clearAllData() {
        viewModelScope.launch(Dispatchers.IO) {
            chatDao.deleteAll()
            dao.deleteAll()
            linkScanDao.deleteAll()
        }
    }

    private val _selectedItem = MutableStateFlow<ContentItemEntity?>(null)
    val selectedItem = _selectedItem.asStateFlow()

    val chatMessages: StateFlow<List<ChatMessageEntity>> = _selectedItem
        .flatMapLatest { item ->
            if (item != null) chatDao.getMessagesForContent(item.id)
            else flowOf(emptyList())
        }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val _isChatting = MutableStateFlow(false)
    val isChatting = _isChatting.asStateFlow()

    fun selectItem(item: ContentItemEntity?) {
        _selectedItem.value = item
    }

    fun sendChatMessage(question: String) {
        val item = _selectedItem.value ?: return
        if (_isChatting.value) return
        viewModelScope.launch(Dispatchers.IO) {
            _isChatting.value = true
            try {
                chatDao.insert(ChatMessageEntity(contentItemId = item.id, role = "user", message = question))
                val reply = llm.answer(item.extractedText, question)
                chatDao.insert(ChatMessageEntity(contentItemId = item.id, role = "assistant", message = reply))
            } catch (e: Exception) {
                Log.e(TAG, "Chat failed", e)
                chatDao.insert(ChatMessageEntity(contentItemId = item.id, role = "assistant", message = "Sorry, I couldn't answer that. ${e.message}"))
            } finally {
                _isChatting.value = false
            }
        }
    }

    // ═══════════════════════════════════════════════════════
    // FOCUS TIMER — Phase 6
    // ═══════════════════════════════════════════════════════

    private val _timerState = MutableStateFlow(TimerState.IDLE)
    val timerState = _timerState.asStateFlow()

    private val _totalSeconds = MutableStateFlow(25 * 60)
    val totalSeconds = _totalSeconds.asStateFlow()

    val focusEndTimeFormatted: StateFlow<String> = _totalSeconds.map { secs ->
        if (secs <= 0) "Not set"
        else {
            val endMs = System.currentTimeMillis() + secs * 1000L
            val cal = Calendar.getInstance().apply { timeInMillis = endMs }
            val h = cal.get(Calendar.HOUR_OF_DAY)
            val m = cal.get(Calendar.MINUTE)
            val totalMin = secs / 60
            "Until %02d:%02d  (%dh %02dm)".format(h, m, totalMin / 60, totalMin % 60)
        }
    }.stateIn(viewModelScope, SharingStarted.Lazily, "Not set")

    private val _remainingSeconds = MutableStateFlow(25 * 60)
    val remainingSeconds = _remainingSeconds.asStateFlow()

    private val _debriefMessage = MutableStateFlow<String?>(null)
    val debriefMessage = _debriefMessage.asStateFlow()

    private val _isGeneratingDebrief = MutableStateFlow(false)
    val isGeneratingDebrief = _isGeneratingDebrief.asStateFlow()

    val focusSessions: StateFlow<List<FocusSessionEntity>> = focusDao.getAll()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val focusModeType: StateFlow<String> = prefs.data
        .map { it[PreferencesKeys.FOCUS_MODE_TYPE] ?: "computer" }
        .stateIn(viewModelScope, SharingStarted.Lazily, "computer")

    val focusPriorityContacts: StateFlow<Set<String>> = prefs.data
        .map { it[PreferencesKeys.FOCUS_PRIORITY_CONTACTS] ?: emptySet() }
        .stateIn(viewModelScope, SharingStarted.Lazily, emptySet())

    private val _isOnBreak = MutableStateFlow(false)
    val isOnBreak: StateFlow<Boolean> = _isOnBreak.asStateFlow()

    private val _voicemails = MutableStateFlow<List<VoicemailInfo>>(emptyList())
    val voicemails: StateFlow<List<VoicemailInfo>> = _voicemails.asStateFlow()

    fun refreshVoicemails() {
        viewModelScope.launch(Dispatchers.IO) {
            val dir = getApplication<Application>().getExternalFilesDir(null)
                ?.let { File(it, "voicemails") } ?: return@launch
            _voicemails.value = (dir.listFiles() ?: emptyArray())
                .filter { it.extension == "wav" }
                .sortedByDescending { it.lastModified() }
                .map { VoicemailInfo(it.absolutePath, it.nameWithoutExtension, it.lastModified()) }
        }
    }

    fun deleteVoicemail(info: VoicemailInfo) {
        File(info.filePath).delete()
        _voicemails.update { it.filter { v -> v.filePath != info.filePath } }
    }

    // ── Focus Call Log ─────────────────────────────────────

    private val _currentFocusSessionId = MutableStateFlow(0L)
    val currentFocusSessionId: StateFlow<Long> = _currentFocusSessionId.asStateFlow()

    val focusCallLog: StateFlow<List<FocusCallLogEntity>> =
        _currentFocusSessionId.flatMapLatest { sid ->
            if (sid > 0) focusCallLogDao.getBySession(sid) else kotlinx.coroutines.flow.flowOf(emptyList())
        }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    // ═══════════════════════════════════════════════════════
    // PHASE 10 — Media Watchlist + Global Chat
    // ═══════════════════════════════════════════════════════

    private val _viewingSessionId = MutableStateFlow(currentSessionId)

    val isViewingOldSession: StateFlow<Boolean> = _viewingSessionId
        .map { it != currentSessionId }
        .stateIn(viewModelScope, SharingStarted.Lazily, false)

    val globalChatMessages: StateFlow<List<GlobalChatMessageEntity>> =
        _viewingSessionId.flatMapLatest { sid ->
            globalChatDao.getBySession(sid)
        }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    fun viewChatSession(sessionId: Long) {
        _viewingSessionId.value = sessionId
    }

    fun returnToCurrentSession() {
        _viewingSessionId.value = currentSessionId
    }

    val watchlistItems: StateFlow<List<WatchlistItemEntity>> =
        watchlistDao.getAll().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val _isResolvingMetadata = MutableStateFlow(false)
    val isResolvingMetadata: StateFlow<Boolean> = _isResolvingMetadata.asStateFlow()

    private val _metadataError = MutableStateFlow<String?>(null)
    val metadataError: StateFlow<String?> = _metadataError.asStateFlow()

    private val _pendingMetadataPreview = MutableStateFlow<WatchlistMetadataPreview?>(null)
    val pendingMetadataPreview: StateFlow<WatchlistMetadataPreview?> = _pendingMetadataPreview.asStateFlow()

    private val _pendingWatchlistFromChat = MutableStateFlow<WatchlistMetadataPreview?>(null)
    val pendingWatchlistFromChat: StateFlow<WatchlistMetadataPreview?> = _pendingWatchlistFromChat.asStateFlow()


    val calendarEnabled: StateFlow<Boolean> = prefs.data
        .map { it[PreferencesKeys.CALENDAR_ENABLED] ?: false }
        .stateIn(viewModelScope, SharingStarted.Lazily, false)

    val calendarWorkerHour: StateFlow<Int> = prefs.data
        .map { it[PreferencesKeys.CALENDAR_WORKER_HOUR] ?: 3 }
        .stateIn(viewModelScope, SharingStarted.Lazily, 3)

    val calendarWorkerMinute: StateFlow<Int> = prefs.data
        .map { it[PreferencesKeys.CALENDAR_WORKER_MINUTE] ?: 30 }
        .stateIn(viewModelScope, SharingStarted.Lazily, 30)

    val calendarEvents: StateFlow<List<com.nexus.app.data.db.CalendarEventEntity>> =
        calendarDao.getAll().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val _calendarPermissionNeeded = MutableStateFlow(false)
    val calendarPermissionNeeded = _calendarPermissionNeeded.asStateFlow()

    fun clearCalendarPermissionRequest() { _calendarPermissionNeeded.value = false }

    private var savedNotifPolicy: NotificationManager.Policy? = null

    // BroadcastReceiver for ticks from FocusTimerService
    private val focusTickReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            if (intent.action != FocusTimerService.ACTION_TICK) return
            _remainingSeconds.value = intent.getIntExtra(FocusTimerService.EXTRA_REMAINING, 0)
            val state = intent.getStringExtra(FocusTimerService.EXTRA_STATE) ?: return
            when (state) {
                "RUNNING"  -> _timerState.value = TimerState.RUNNING
                "PAUSED"   -> _timerState.value = TimerState.PAUSED
                "STOPPED"  -> {
                    // service was stopped (possibly from notification action)
                    val elapsed = (_totalSeconds.value - _remainingSeconds.value)
                    val actualMinutes = elapsed / 60
                    disableDnd()
                    _isOnBreak.value = false
                    if (actualMinutes >= 1) {
                        viewModelScope.launch(Dispatchers.IO) {
                            focusDao.insert(
                                FocusSessionEntity(
                                    durationMinutes = _totalSeconds.value / 60,
                                    actualMinutes = actualMinutes,
                                    completed = false
                                )
                            )
                        }
                    }
                    _remainingSeconds.value = _totalSeconds.value
                    _timerState.value = TimerState.IDLE
                    refreshVoicemails()
                }
                "FINISHED" -> onTimerFinished()
            }
        }
    }

    init {
        val focusFilter = IntentFilter(FocusTimerService.ACTION_TICK)
        ContextCompat.registerReceiver(
            getApplication(), focusTickReceiver, focusFilter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    fun setTimerDuration(minutes: Int) {
        if (_timerState.value != TimerState.IDLE) return
        val secs = minutes * 60
        _totalSeconds.value = secs
        _remainingSeconds.value = secs
    }

    fun setFocusDuration(durationMs: Long) {
        if (_timerState.value != TimerState.IDLE) return
        val secs = (durationMs / 1_000L).toInt().coerceAtLeast(60)
        _totalSeconds.value = secs
        _remainingSeconds.value = secs
    }

    fun startTimer() {
        _isOnBreak.value = false
        _timerState.value = TimerState.RUNNING
        _debriefMessage.value = null
        _currentFocusSessionId.value = System.currentTimeMillis()
        enableDnd()
        val app = getApplication<Application>()
        // Repeat-call detection is scoped to one session; drop stale timestamps
        val focusPrefs = app.getSharedPreferences(FOCUS_PREFS_NAME, Context.MODE_PRIVATE)
        focusPrefs.edit().apply {
            focusPrefs.all.keys.filter { it.startsWith("last_call_") }.forEach { remove(it) }
        }.apply()
        val intent = Intent(app, FocusTimerService::class.java).apply {
            action = FocusTimerService.ACTION_START
            putExtra(FocusTimerService.EXTRA_TOTAL, _totalSeconds.value)
            putExtra(FocusTimerService.EXTRA_COMPUTER_MODE, focusModeType.value == "computer")
        }
        app.startForegroundService(intent)
    }

    fun pauseTimer() {
        _timerState.value = TimerState.PAUSED
        val app = getApplication<Application>()
        val intent = Intent(app, FocusTimerService::class.java).apply {
            action = FocusTimerService.ACTION_PAUSE
        }
        app.startService(intent)
    }

    fun resumeTimer() {
        _timerState.value = TimerState.RUNNING
        val app = getApplication<Application>()
        val intent = Intent(app, FocusTimerService::class.java).apply {
            action = FocusTimerService.ACTION_RESUME
        }
        app.startService(intent)
    }

    fun stopTimer() {
        val endedSessionId = _currentFocusSessionId.value
        _currentFocusSessionId.value = 0L
        disableDnd()
        _isOnBreak.value = false
        val elapsed = (_totalSeconds.value - _remainingSeconds.value)
        val actualMinutes = elapsed / 60
        if (actualMinutes >= 1) {
            viewModelScope.launch(Dispatchers.IO) {
                focusDao.insert(
                    FocusSessionEntity(
                        durationMinutes = _totalSeconds.value / 60,
                        actualMinutes = actualMinutes,
                        completed = false
                    )
                )
            }
        }
        _remainingSeconds.value = _totalSeconds.value
        _timerState.value = TimerState.IDLE
        refreshVoicemails()
        launchFocusCallDebrief(endedSessionId)
        val app = getApplication<Application>()
        val intent = Intent(app, FocusTimerService::class.java).apply {
            action = FocusTimerService.ACTION_STOP
        }
        app.startService(intent)
    }

    fun resetTimer() {
        val endedSessionId = _currentFocusSessionId.value
        _currentFocusSessionId.value = 0L
        disableDnd()
        _isOnBreak.value = false
        _remainingSeconds.value = _totalSeconds.value
        _timerState.value = TimerState.IDLE
        _debriefMessage.value = null
        launchFocusCallDebrief(endedSessionId)
        val app = getApplication<Application>()
        val intent = Intent(app, FocusTimerService::class.java).apply {
            action = FocusTimerService.ACTION_STOP
        }
        app.startService(intent)
    }

    fun startBreak() { _isOnBreak.value = true }
    fun endBreak()   { _isOnBreak.value = false }

    fun setFocusModeType(type: String) {
        viewModelScope.launch { prefs.edit { it[PreferencesKeys.FOCUS_MODE_TYPE] = type } }
    }

    fun addFocusPriorityContact(phone: String) {
        viewModelScope.launch {
            prefs.edit {
                val current = it[PreferencesKeys.FOCUS_PRIORITY_CONTACTS] ?: emptySet()
                it[PreferencesKeys.FOCUS_PRIORITY_CONTACTS] = current + phone.trim()
            }
            syncFocusStateToSharedPrefs(_timerState.value == TimerState.RUNNING)
        }
    }

    fun removeFocusPriorityContact(phone: String) {
        viewModelScope.launch {
            prefs.edit {
                val current = it[PreferencesKeys.FOCUS_PRIORITY_CONTACTS] ?: emptySet()
                it[PreferencesKeys.FOCUS_PRIORITY_CONTACTS] = current - phone
            }
            syncFocusStateToSharedPrefs(_timerState.value == TimerState.RUNNING)
        }
    }

    private fun syncFocusStateToSharedPrefs(active: Boolean) {
        val phoneNumbers = focusPriorityContacts.value.map { entry ->
            entry.substringAfter('\t')
        }.toSet()
        val whisperPath = runBlocking {
            prefs.data.map { it[PreferencesKeys.WHISPER_MODEL_PATH] }.first()
        }
        getApplication<Application>()
            .getSharedPreferences(FOCUS_PREFS_NAME, Context.MODE_PRIVATE)
            .edit()
            .putBoolean("active", active)
            .putStringSet("priority_contacts", phoneNumbers)
            .putLong("focus_session_id", _currentFocusSessionId.value)
            .apply {
                if (whisperPath != null) putString("whisper_model_path", whisperPath)
            }
            .apply()
    }

    private fun onTimerFinished() {
        val endedSessionId = _currentFocusSessionId.value
        _timerState.value = TimerState.FINISHED
        _currentFocusSessionId.value = 0L
        disableDnd()
        _isOnBreak.value = false
        refreshVoicemails()
        launchFocusCallDebrief(endedSessionId)
        val totalMins = _totalSeconds.value / 60
        viewModelScope.launch(Dispatchers.IO) {
            val sessionId = focusDao.insert(
                FocusSessionEntity(
                    durationMinutes = totalMins,
                    actualMinutes = totalMins,
                    completed = true
                )
            )
            if (_isModelLoaded.value) {
                _isGeneratingDebrief.value = true
                try {
                    val debrief = llm.generateDebrief(totalMins)
                    _debriefMessage.value = debrief
                    focusDao.updateDebrief(sessionId, debrief)
                } catch (e: Exception) {
                    Log.e(TAG, "Debrief generation failed", e)
                } finally {
                    _isGeneratingDebrief.value = false
                }
            }
        }
    }

    /** Notify the user, per caller, who called during this session and what they wanted. */
    private fun launchFocusCallDebrief(sessionId: Long) {
        if (sessionId <= 0L) return
        val app = getApplication<Application>()
        viewModelScope.launch(Dispatchers.IO) {
            FocusCallDebrief.run(app, sessionId)
        }
    }

    private fun enableDnd() {
        val nm = getApplication<Application>().getSystemService(NotificationManager::class.java)
        if (nm.isNotificationPolicyAccessGranted) {
            savedNotifPolicy = nm.notificationPolicy
            nm.setNotificationPolicy(
                NotificationManager.Policy(
                    NotificationManager.Policy.PRIORITY_CATEGORY_CALLS,
                    NotificationManager.Policy.PRIORITY_SENDERS_ANY,
                    0
                )
            )
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_PRIORITY)
        }
        syncFocusStateToSharedPrefs(active = true)
    }

    private fun disableDnd() {
        val nm = getApplication<Application>().getSystemService(NotificationManager::class.java)
        if (nm.isNotificationPolicyAccessGranted) {
            nm.setInterruptionFilter(NotificationManager.INTERRUPTION_FILTER_ALL)
            savedNotifPolicy?.let { nm.setNotificationPolicy(it) }
            savedNotifPolicy = null
        }
        syncFocusStateToSharedPrefs(active = false)
    }

    private suspend fun saveOldSessionsToLibrary() {
        try {
            val oldIds = globalChatDao.getOldSessionIds(currentSessionId)
            for (sessionId in oldIds) {
                val messages = globalChatDao.getSessionMessages(sessionId)
                if (messages.size < 2) {
                    globalChatDao.deleteSession(sessionId)
                    continue
                }
                val sourceUrl = "chat://session/$sessionId"
                if (dao.getBySourceUrl(sourceUrl) == null) {
                    val firstUser = messages.firstOrNull { it.role == "user" }?.content ?: "Chat"
                    val title = "Chat — ${firstUser.take(60).trimEnd()}"
                    val convText = messages.joinToString("\n\n") { msg ->
                        when (msg.role) {
                            "user" -> "User: ${msg.content}"
                            "assistant" -> "Assistant: ${msg.content}"
                            else -> msg.content
                        }
                    }
                    dao.insert(ContentItemEntity(
                        sourceUrl = sourceUrl,
                        sourceType = "chat_session",
                        title = title,
                        extractedText = convText,
                        createdAt = sessionId
                    ))
                }
                globalChatDao.deleteSession(sessionId)
            }
        } catch (e: Exception) {
            Log.e(TAG, "saveOldSessionsToLibrary failed", e)
        }
    }

    init {
        viewModelScope.launch(Dispatchers.IO) {
            saveOldSessionsToLibrary()
            loadModelIfAvailable()
        }
        // Watch for new un-summarized screenshots and process them when model is loaded
        viewModelScope.launch(Dispatchers.IO) {
            allItems.collect { items ->
                val hasUnsummarized = items.any { it.sourceType == "screenshot" && it.summaryJson == null }
                if (hasUnsummarized && llm.isReady) {
                    processUnsummarizedScreenshots()
                }
            }
        }
    }

    // ═══════════════════════════════════════════════════════
    // MODEL LOADING — No changes from your original code
    // ═══════════════════════════════════════════════════════

    /**
     * ViewModel init and the ON_START lifecycle callback both request a load at
     * cold launch. Two concurrent loads interleave on the single shared
     * inference engine and the loser's setSystemPrompt lands too late
     * ("Failed to process system prompt: 2"), so loading is serialized here.
     */
    private val modelLoadMutex = Mutex()

    private suspend fun loadModelIfAvailable() = modelLoadMutex.withLock {
        if (_isModelLoaded.value) return@withLock
        try {
            val savedPath = prefs.data.first()[PreferencesKeys.MODEL_PATH]
            if (savedPath.isNullOrBlank()) {
                _statusMessage.value = "No model found. Tap 'Select .gguf Model File' to load one."
                return
            }

            val modelFile = java.io.File(savedPath)
            if (!modelFile.exists() || modelFile.length() < 1_000_000) {
                Log.w(TAG, "Saved model path no longer valid: $savedPath")
                prefs.edit { it.remove(PreferencesKeys.MODEL_PATH) }
                _statusMessage.value = "No model found. Tap 'Select .gguf Model File' to load one."
                return
            }

            _isModelLoading.value = true
            _modelLoadingName.value = modelFile.name
            _statusMessage.value = "Loading ${modelFile.name}..."
            Log.i(TAG, "Loading from saved path: ${modelFile.absolutePath}")
            try {
                llm.loadModel(modelFile.absolutePath)
                _isModelLoaded.value = true
                _loadedModelName.value = modelFile.name
                _loadedModelSizeMb.value = modelFile.length() / 1024 / 1024
                _statusMessage.value = "Ready — ${modelFile.name}"
                processUnsummarizedScreenshots()
            } finally {
                _isModelLoading.value = false
                _modelLoadingName.value = null
            }
        } catch (e: Exception) {
            _statusMessage.value = "Model failed: ${e.message}"
            _error.value = "Model load error: ${e.message}"
            Log.e(TAG, "Model load failed", e)
        }
    }

    fun loadModelFromUri(uri: android.net.Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                _isProcessing.value = true
                _error.value = null

                try {
                    llm.unload()
                } catch (e: Exception) {
                    Log.w(TAG, "Unload before reload: ${e.message}")
                }

                _statusMessage.value = "Preparing to copy model..."
                val context = getApplication<Application>()

                val modelsDir = java.io.File(
                    context.getExternalFilesDir(null),
                    "models"
                )
                modelsDir.mkdirs()

                var fileName = "model.gguf"
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val nameIndex = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
                        if (nameIndex >= 0) {
                            fileName = cursor.getString(nameIndex)
                        }
                    }
                }
                _isModelLoading.value = true
                _modelLoadingName.value = fileName

                val destFile = java.io.File(modelsDir, fileName)
                if (destFile.exists()) destFile.delete()

                var totalSize = 0L
                context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val sizeIndex = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
                        if (sizeIndex >= 0) {
                            totalSize = cursor.getLong(sizeIndex)
                        }
                    }
                }

                _statusMessage.value = "Copying ${fileName}..."
                Log.i(TAG, "Copying $fileName (${totalSize / 1024 / 1024}MB) to ${destFile.absolutePath}")

                context.contentResolver.openInputStream(uri)?.use { input ->
                    destFile.outputStream().use { output ->
                        val buffer = ByteArray(65536)
                        var copiedBytes = 0L
                        var bytesRead: Int
                        var lastProgressUpdate = 0L

                        while (input.read(buffer).also { bytesRead = it } != -1) {
                            output.write(buffer, 0, bytesRead)
                            copiedBytes += bytesRead

                            if (copiedBytes - lastProgressUpdate > 10 * 1024 * 1024) {
                                lastProgressUpdate = copiedBytes
                                val mb = copiedBytes / 1024 / 1024
                                val totalMb = totalSize / 1024 / 1024
                                val percent = if (totalSize > 0) (copiedBytes * 100 / totalSize) else 0
                                _statusMessage.value = "Copying... ${mb}MB / ${totalMb}MB ($percent%)"
                            }
                        }
                        output.flush()
                    }
                } ?: throw Exception("Could not open file")

                if (!destFile.exists() || destFile.length() < 1000000) {
                    destFile.delete()
                    throw Exception("File copy failed or file too small")
                }

                val fileSizeMB = destFile.length() / 1024 / 1024
                Log.i(TAG, "Copy complete: ${destFile.absolutePath} ($fileSizeMB MB)")

                _statusMessage.value = "Loading ${fileName}... (this takes 10-30 seconds)"

                try {
                    llm.loadModel(destFile.absolutePath)
                    prefs.edit { it[PreferencesKeys.MODEL_PATH] = destFile.absolutePath }
                    _isModelLoaded.value = true
                    _loadedModelName.value = fileName
                    _loadedModelSizeMb.value = fileSizeMB
                    _statusMessage.value = "Ready — ${fileName}"
                    Log.i(TAG, "Model loaded successfully!")
                    processUnsummarizedScreenshots()
                } catch (loadError: Exception) {
                    Log.e(TAG, "loadModel failed: ${loadError.javaClass.name}: ${loadError.message}")
                    try { llm.unload() } catch (_: Exception) {}
                    throw Exception("Model load failed ($fileSizeMB MB file). Error: ${loadError.message ?: loadError.javaClass.simpleName}")
                }

            } catch (e: Exception) {
                _statusMessage.value = "Failed: ${e.message}"
                _error.value = "Failed to load model: ${e.message}"
                Log.e(TAG, "Model load from URI failed", e)
            } finally {
                _isModelLoading.value = false
                _modelLoadingName.value = null
                _isProcessing.value = false
            }
        }
    }

    // ═══════════════════════════════════════════════════════
    // PROCESS — THIS IS THE MAIN CHANGE
    // Now calls Python instead of Kotlin for extraction
    // ═══════════════════════════════════════════════════════

    fun process(urlsText: String, command: String) {
        if (_isProcessing.value) return
        viewModelScope.launch(Dispatchers.IO) { processInternal(urlsText, command) }
    }

    private suspend fun processInternal(urlsText: String, command: String): ContentItemEntity? {
        _isProcessing.value = true
        _error.value = null
        return try {
            val urls = urlsText.lines().map { it.trim() }.filter { it.isNotBlank() }
            if (urls.isEmpty()) {
                _error.value = "Please enter at least one URL"
                return null
            }
            if (!_isModelLoaded.value) {
                _error.value = "AI model not loaded. Select a .gguf model file first."
                return null
            }

            val parsed = IntentParser.parse(command)

            _statusMessage.value = "Extracting content from ${urls.size} source(s)..."
            Log.i(TAG, "Calling Python extraction for: $urlsText")

            val py = Python.getInstance()
            val router = py.getModule("extraction.content_router")
            val jsonString = router.callAttr("extract_multiple_as_json", urlsText).toString()

            Log.i(TAG, "Python returned JSON: ${jsonString.take(500)}")

            val jsonArray = org.json.JSONArray(jsonString)
            val successTexts = mutableListOf<String>()
            val successTitles = mutableListOf<String>()
            val successUrls = mutableListOf<String>()
            val successTypes = mutableListOf<String>()
            val errorMessages = mutableListOf<String>()

            for (i in 0 until jsonArray.length()) {
                val result = jsonArray.getJSONObject(i)
                val success = result.optBoolean("success", false)
                val title = result.optString("title", "")
                val text = result.optString("text", "")
                val sourceType = result.optString("source_type", "unknown")
                val url = result.optString("url", "")
                val errorMsg = result.optString("error", "")
                Log.i(TAG, "Result $i: success=$success, title=$title, textLen=${text.length}, type=$sourceType")
                if (success && text.isNotBlank()) {
                    successTexts.add("Source: $title\nURL: $url\n\n$text")
                    successTitles.add(title)
                    successUrls.add(url)
                    successTypes.add(sourceType)
                } else {
                    errorMessages.add("$url: $errorMsg")
                }
            }

            if (successTexts.isEmpty()) {
                _error.value = "Could not extract content:\n${errorMessages.joinToString("\n")}"
                return null
            }

            val combinedText = successTexts.joinToString("\n\n---\n\n")
            val primaryTitle = successTitles.first()
            val primaryUrl = successUrls.first()
            val primaryType = successTypes.first()

            Log.i(TAG, "Extraction complete. Total text: ${combinedText.length} chars from ${successTexts.size} source(s)")
            _statusMessage.value = "Content extracted! Processing with AI..."

            var insertedItem: ContentItemEntity? = null

            when (parsed.mode) {
                ParsedCommand.Mode.STUDY, ParsedCommand.Mode.DEEP_STUDY -> {
                    _statusMessage.value = "Generating ${parsed.days}-day study plan..."
                    val planJson = llm.generateStudyPlan(combinedText, parsed.days, parsed.difficulty)
                    Log.i(TAG, "Plan: ${planJson.take(200)}")
                    val entity = ContentItemEntity(
                        sourceUrl = primaryUrl, sourceType = primaryType,
                        title = "$primaryTitle — ${parsed.days}-day plan",
                        extractedText = combinedText.take(50000), studyPlanJson = planJson
                    )
                    val id = dao.insert(entity)
                    insertedItem = entity.copy(id = id)
                    _statusMessage.value = "Study plan created!"
                }
                ParsedCommand.Mode.SUMMARIZE, ParsedCommand.Mode.EXPLAIN -> {
                    _statusMessage.value = "Generating summary..."
                    val summaryJson = llm.generateSummary(combinedText)
                    Log.i(TAG, "Summary: ${summaryJson.take(200)}")
                    val entity = ContentItemEntity(
                        sourceUrl = primaryUrl, sourceType = primaryType,
                        title = "$primaryTitle — Summary",
                        extractedText = combinedText.take(50000), summaryJson = summaryJson
                    )
                    val id = dao.insert(entity)
                    insertedItem = entity.copy(id = id)
                    _statusMessage.value = "Summary created!"
                }
                ParsedCommand.Mode.QA -> {
                    _error.value = "To ask questions, open an item from the Library."
                    _statusMessage.value = "Ready"
                }
            }
            insertedItem
        } catch (e: Exception) {
            _error.value = "Error: ${e.message}"
            Log.e(TAG, "Processing failed", e)
            null
        } finally {
            _isProcessing.value = false
        }
    }

    fun deleteItem(item: ContentItemEntity) {
        viewModelScope.launch(Dispatchers.IO) { dao.delete(item) }
    }

    fun clearError() { _error.value = null }

    // ═══════════════════════════════════════════════════════
    // GLOBAL CHAT — Phase 10
    // ═══════════════════════════════════════════════════════

    fun sendGlobalChatMessage(rawInput: String) {
        val input = rawInput.trim()
        if (input.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            globalChatDao.insert(GlobalChatMessageEntity(
                role = "user", content = input, commandType = "plain",
                sessionId = currentSessionId
            ))
            processPlainChat(input)
        }
    }

    private fun extractSynopsisFromItem(item: ContentItemEntity): String? {
        item.summaryJson?.let { json ->
            return try {
                val obj = org.json.JSONObject(json)
                val headline  = obj.optString("headline", "").trim()
                val keyPoints = obj.optJSONArray("key_points")
                buildString {
                    if (headline.isNotBlank()) appendLine(headline)
                    if (keyPoints != null) {
                        repeat(minOf(keyPoints.length(), 3)) { i ->
                            appendLine("• ${keyPoints.getString(i)}")
                        }
                    }
                }.trim().ifBlank { null }
            } catch (_: Exception) { null }
        }
        item.studyPlanJson?.let {
            return try {
                val obj = org.json.JSONObject(it)
                "Study plan: ${obj.optInt("total_days", 0)}-day plan on \"${obj.optString("title", item.title)}\""
            } catch (_: Exception) { null }
        }
        return null
    }

    private suspend fun processRegularChat(text: String) {
        val prompt = "You are a helpful personal assistant. Answer conversationally.\n\nUser: $text\nAssistant:"
        val sb = StringBuilder()
        try {
            llm.chat(prompt).collect { token ->
                sb.append(token)
                _streamingMessage.value = sb.toString()
            }
            val answer = sb.toString().trim()
            globalChatDao.insert(GlobalChatMessageEntity(
                role = "assistant", content = answer, commandType = "plain",
                sessionId = currentSessionId
            ))
        } catch (e: Exception) {
            globalChatDao.insert(GlobalChatMessageEntity(
                role = "assistant", content = "Error: ${e.message}", commandType = "plain",
                sessionId = currentSessionId
            ))
            Log.e(TAG, "processRegularChat failed", e)
        } finally {
            _streamingMessage.value = ""
        }
    }

    private suspend fun processCalendarIntent(text: String) {
        val context = getApplication<Application>()
        val hasWrite = ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.WRITE_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED
        val hasRead = ContextCompat.checkSelfPermission(
            context, android.Manifest.permission.READ_CALENDAR
        ) == PackageManager.PERMISSION_GRANTED

        if (!hasWrite || !hasRead) {
            _calendarPermissionNeeded.value = true
            processRegularChat(text)
            return
        }

        try {
            val py = Python.getInstance()
            val calModule = py.getModule("planning.calendar_intent")

            val promptJson = org.json.JSONObject(
                calModule.callAttr("build_calendar_prompt_json", text).toString()
            )
            val prompt   = promptJson.getString("prompt")
            val todayIso = promptJson.getString("today_iso")

            val llmResult  = llm.generate(prompt, maxTokens = 256)
            val intentJson = calModule.callAttr(
                "parse_datetime_json", llmResult, todayIso
            ).toString()
            val intent = org.json.JSONObject(intentJson)

            when (intent.optString("intent")) {
                "event", "reminder" -> {
                    val title      = intent.optString("title", text.take(50))
                    val startMs    = intent.optLong("start_ms", System.currentTimeMillis() + 3_600_000L)
                    val endMs      = intent.optLong("end_ms", startMs + 3_600_000L)
                    val isReminder = intent.optString("intent") == "reminder"
                    val notes      = intent.optString("notes", "")

                    val androidId = insertCalendarEvent(title, startMs, endMs, notes)
                    calendarDao.insert(com.nexus.app.data.db.CalendarEventEntity(
                        title = title, startMs = startMs, endMs = endMs,
                        isReminder = isReminder, notes = notes, androidEventId = androidId
                    ))

                    val df = java.text.SimpleDateFormat("MMM d, h:mm a", java.util.Locale.getDefault())
                    val when_ = df.format(java.util.Date(startMs))
                    val confirmText = if (isReminder) "✓ Reminder set: \"$title\" — $when_"
                                      else            "✓ Event added: \"$title\" — $when_"
                    globalChatDao.insert(GlobalChatMessageEntity(
                        role = "assistant", content = confirmText,
                        commandType = "plain", sessionId = currentSessionId
                    ))
                }
                "query" -> {
                    val filter   = intent.optString("filter", "today")
                    val response = queryCalendar(filter)
                    globalChatDao.insert(GlobalChatMessageEntity(
                        role = "assistant", content = response,
                        commandType = "plain", sessionId = currentSessionId
                    ))
                }
                else -> processRegularChat(text)
            }
        } catch (e: Exception) {
            Log.e(TAG, "processCalendarIntent failed, falling back to chat", e)
            processRegularChat(text)
        }
    }

    private suspend fun insertCalendarEvent(
        title: String, startMs: Long, endMs: Long, notes: String
    ): Long? = withContext(Dispatchers.IO) {
        val context = getApplication<Application>()
        val calId   = getDefaultCalendarId() ?: return@withContext null
        val values  = android.content.ContentValues().apply {
            put(android.provider.CalendarContract.Events.DTSTART, startMs)
            put(android.provider.CalendarContract.Events.DTEND, endMs)
            put(android.provider.CalendarContract.Events.TITLE, title)
            put(android.provider.CalendarContract.Events.DESCRIPTION, notes)
            put(android.provider.CalendarContract.Events.CALENDAR_ID, calId)
            put(android.provider.CalendarContract.Events.EVENT_TIMEZONE,
                java.util.TimeZone.getDefault().id)
        }
        try {
            context.contentResolver.insert(
                android.provider.CalendarContract.Events.CONTENT_URI, values
            )?.lastPathSegment?.toLongOrNull()
        } catch (e: Exception) {
            Log.e(TAG, "CalendarContract insert failed: ${e.message}")
            null
        }
    }

    private fun getDefaultCalendarId(): Long? {
        val context = getApplication<Application>()
        val proj = arrayOf(
            android.provider.CalendarContract.Calendars._ID,
            android.provider.CalendarContract.Calendars.IS_PRIMARY
        )
        context.contentResolver.query(
            android.provider.CalendarContract.Calendars.CONTENT_URI,
            proj, null, null, null
        )?.use { c ->
            val isPrimaryIdx = c.getColumnIndex(android.provider.CalendarContract.Calendars.IS_PRIMARY)
            while (c.moveToNext()) {
                if (isPrimaryIdx >= 0 && c.getInt(isPrimaryIdx) == 1) return c.getLong(0)
            }
            if (c.moveToFirst()) return c.getLong(0)
        }
        return null
    }

    private suspend fun queryCalendar(filter: String): String {
        val context  = getApplication<Application>()
        val now      = System.currentTimeMillis()
        val endTime  = now + if (filter == "week") 7 * 86_400_000L else 86_400_000L
        val proj     = arrayOf(
            android.provider.CalendarContract.Events.TITLE,
            android.provider.CalendarContract.Events.DTSTART
        )
        val events   = mutableListOf<String>()
        val df       = java.text.SimpleDateFormat("MMM d, h:mm a", java.util.Locale.getDefault())
        context.contentResolver.query(
            android.provider.CalendarContract.Events.CONTENT_URI, proj,
            "${android.provider.CalendarContract.Events.DTSTART} >= ? AND ${android.provider.CalendarContract.Events.DTSTART} <= ?",
            arrayOf(now.toString(), endTime.toString()),
            "${android.provider.CalendarContract.Events.DTSTART} ASC"
        )?.use { c ->
            while (c.moveToNext()) {
                val title = c.getString(0) ?: continue
                events += "• $title — ${df.format(java.util.Date(c.getLong(1)))}"
            }
        }
        val scope = if (filter == "week") "this week" else "today"
        return if (events.isEmpty()) "No events scheduled for $scope."
               else "Your schedule for $scope:\n${events.joinToString("\n")}"
    }

    private suspend fun processPlainChat(text: String) {
        if (!_isModelLoaded.value) {
            globalChatDao.insert(GlobalChatMessageEntity(
                role = "assistant",
                content = "AI model not loaded. Please load a .gguf model file first.",
                commandType = "plain",
                sessionId = currentSessionId
            ))
            return
        }
        when (val outcome = orchestrator.handle(text)) {
            is com.nexus.app.ai.orchestrator.OrchestratorOutcome.Answer -> {
                val suffix = outcome.source?.let { "\n\n_via ${it}_" } ?: ""
                globalChatDao.insert(GlobalChatMessageEntity(
                    role = "assistant",
                    content = outcome.text + suffix,
                    commandType = outcome.intent.name,
                    sessionId = currentSessionId
                ))
            }
            is com.nexus.app.ai.orchestrator.OrchestratorOutcome.Delegate -> {
                val c = outcome.classified
                when (c.intent) {
                    com.nexus.app.ai.orchestrator.Intent.CALENDAR ->
                        if (calendarEnabled.value) processCalendarIntent(c.entities["text"] ?: text)
                        else processRegularChat(text)
                    com.nexus.app.ai.orchestrator.Intent.WATCHLIST_ADD ->
                        processWatchlistChatIntent(c.entities["title"] ?: text)
                    com.nexus.app.ai.orchestrator.Intent.SUMMARIZE_URL -> {
                        val urls = c.entities["urls"] ?: text
                        val command = (c.entities["command"] ?: "").ifBlank { defaultCommand.value }
                        val newItem = processInternal(urls, command)
                        globalChatDao.insert(GlobalChatMessageEntity(
                            role = "assistant",
                            content = if (newItem != null)
                                "✓ \"${newItem.title}\" processed and added to Library."
                            else
                                "⚠ Processing failed. Check the URL and try again.",
                            commandType = "SUMMARIZE_URL",
                            relatedContentItemId = newItem?.id,
                            relatedContentSynopsis = newItem?.let { extractSynopsisFromItem(it) },
                            sessionId = currentSessionId
                        ))
                        newItem?.let { dao.update(it.copy(sessionId = currentSessionId, commandType = "SUMMARIZE_URL")) }
                    }
                    else -> processRegularChat(text)
                }
            }
        }
    }

    fun clearGlobalChat() {
        viewModelScope.launch(Dispatchers.IO) { globalChatDao.deleteAll() }
    }

    // ═══════════════════════════════════════════════════════
    // WATCHLIST — Phase 10
    // ═══════════════════════════════════════════════════════

    fun searchWatchlistMetadata(title: String, mediaType: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _isResolvingMetadata.value = true
            _metadataError.value = null
            _pendingMetadataPreview.value = null
            try {
                val py = Python.getInstance()
                val mod = py.getModule("research.media_search")
                val jsonStr = mod.callAttr(
                    "resolve_media_json", title, mediaType
                ).toString()
                val d = org.json.JSONObject(jsonStr)
                _pendingMetadataPreview.value = WatchlistMetadataPreview(
                    title = d.optString("title", title),
                    mediaType = mediaType,
                    year = d.optString("year").ifBlank { null },
                    synopsis = d.optString("synopsis").ifBlank { null },
                    posterUrl = if (d.isNull("posterUrl")) null else d.optString("posterUrl").ifBlank { null },
                    usedFallback = d.optBoolean("used_fallback", false),
                    fallbackReason = if (d.isNull("fallback_reason")) null else d.optString("fallback_reason").ifBlank { null }
                )
            } catch (e: Exception) {
                _metadataError.value = "Metadata lookup failed: ${e.message}"
                Log.e(TAG, "searchWatchlistMetadata failed", e)
            } finally {
                _isResolvingMetadata.value = false
            }
        }
    }

    fun confirmAddWatchlistItem() {
        val preview = _pendingMetadataPreview.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            watchlistDao.insert(WatchlistItemEntity(
                title = preview.title,
                mediaType = preview.mediaType,
                status = "PLAN_TO",
                posterUrl = preview.posterUrl,
                year = preview.year,
                synopsis = preview.synopsis,
                externalSource = if (preview.usedFallback) "ddg" else null
            ))
            _pendingMetadataPreview.value = null
        }
    }

    fun clearPendingMetadata() { _pendingMetadataPreview.value = null }
    fun clearMetadataError() { _metadataError.value = null }

    fun updateWatchlistStatus(item: WatchlistItemEntity, newStatus: String) {
        viewModelScope.launch(Dispatchers.IO) {
            watchlistDao.update(item.copy(status = newStatus, updatedAt = System.currentTimeMillis()))
        }
    }

    fun updateWatchlistRating(id: Long, rating: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            watchlistItems.value.find { it.id == id }?.let {
                watchlistDao.update(it.copy(userRating = rating, updatedAt = System.currentTimeMillis()))
            }
        }
    }

    fun updateWatchlistNotes(id: Long, notes: String) {
        viewModelScope.launch(Dispatchers.IO) {
            watchlistItems.value.find { it.id == id }?.let {
                watchlistDao.update(it.copy(userNotes = notes, updatedAt = System.currentTimeMillis()))
            }
        }
    }

    fun deleteWatchlistItem(item: WatchlistItemEntity) {
        viewModelScope.launch(Dispatchers.IO) { watchlistDao.delete(item) }
    }

    // ═══════════════════════════════════════════════════════
    // WATCHLIST FROM CHAT — Phase 12
    // ═══════════════════════════════════════════════════════

    private suspend fun processWatchlistChatIntent(title: String) {
        globalChatDao.insert(GlobalChatMessageEntity(
            role = "assistant",
            content = "Searching for \"$title\"...",
            commandType = "plain",
            sessionId = currentSessionId
        ))
        try {
            val py = Python.getInstance()
            val mediaType = org.json.JSONObject(
                py.getModule("aggregation.media_metadata")
                    .callAttr("detect_media_type_json", title).toString()
            ).getString("media_type")

            val jsonStr = py.getModule("research.media_search")
                .callAttr("resolve_media_json", title, mediaType)
                .toString()
            val d = org.json.JSONObject(jsonStr)

            _pendingWatchlistFromChat.value = WatchlistMetadataPreview(
                title = d.optString("title", title),
                mediaType = mediaType,
                year = d.optString("year").ifBlank { null },
                synopsis = d.optString("synopsis").ifBlank { null },
                posterUrl = if (d.isNull("posterUrl")) null else d.optString("posterUrl").ifBlank { null },
                usedFallback = d.optBoolean("used_fallback", false),
                fallbackReason = if (d.isNull("fallback_reason")) null else d.optString("fallback_reason").ifBlank { null }
            )
        } catch (e: Exception) {
            globalChatDao.insert(GlobalChatMessageEntity(
                role = "assistant",
                content = "Couldn't find info for \"$title\": ${e.message}",
                commandType = "plain",
                sessionId = currentSessionId
            ))
            Log.e(TAG, "processWatchlistChatIntent failed", e)
        }
    }

    fun confirmWatchlistFromChat() {
        val preview = _pendingWatchlistFromChat.value ?: return
        viewModelScope.launch(Dispatchers.IO) {
            watchlistDao.insert(WatchlistItemEntity(
                title = preview.title,
                mediaType = preview.mediaType,
                status = "PLAN_TO",
                posterUrl = preview.posterUrl,
                year = preview.year,
                synopsis = preview.synopsis,
                externalSource = if (preview.usedFallback) "ddg" else null
            ))
            globalChatDao.insert(GlobalChatMessageEntity(
                role = "assistant",
                content = "✓ \"${preview.title}\" added to your watchlist.",
                commandType = "plain",
                sessionId = currentSessionId
            ))
            _pendingWatchlistFromChat.value = null
        }
    }

    fun cancelWatchlistFromChat() {
        val title = _pendingWatchlistFromChat.value?.title ?: return
        viewModelScope.launch(Dispatchers.IO) {
            globalChatDao.insert(GlobalChatMessageEntity(
                role = "assistant",
                content = "Cancelled. \"$title\" was not added to your watchlist.",
                commandType = "plain",
                sessionId = currentSessionId
            ))
            _pendingWatchlistFromChat.value = null
        }
    }

    // ═══════════════════════════════════════════════════════
    // CHAT SESSION → LIBRARY — Phase 12
    // ═══════════════════════════════════════════════════════

    private fun saveSessionToLibrary() {
        try {
            val messages = runBlocking(Dispatchers.IO) {
                globalChatDao.getSessionMessages(currentSessionId)
            }
            if (messages.size < 2) return

            // Build structured conversation text with command markers
            val convText = messages.joinToString("\n\n") { msg ->
                val prefix = when (msg.role) {
                    "user" -> "User"
                    "assistant" -> "Assistant"
                    "system" -> "System"
                    else -> msg.role
                }
                val cmdTag = if (msg.commandType != "plain" && msg.commandType != "warning")
                    " [${msg.commandType}]" else ""
                "$prefix$cmdTag: ${msg.content}"
            }
            val dateStr = SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
                .format(java.util.Date(currentSessionId))
            val firstUserMsg = messages.firstOrNull { it.role == "user" }
                ?.content?.take(40) ?: "Session"

            // Tag sessions that used tools (new intent names + legacy /order values)
            val toolTypes = listOf(
                "/order", "/order-ask",
                "STOCK_QUOTE", "MEDIA_INFO", "SUMMARIZE_URL", "WEB_ANSWER"
            )
            val hasCommands = messages.any { it.commandType in toolTypes }
            val cmdTag = if (hasCommands) {
                val cmds = messages.filter { it.commandType in toolTypes }
                    .map { it.commandType }.distinct().joinToString(", ")
                " [$cmds]"
            } else ""

            runBlocking(Dispatchers.IO) {
                val existing = dao.getBySourceUrl("chat://$currentSessionId")
                if (existing == null) {
                    dao.insert(ContentItemEntity(
                        sourceUrl = "chat://$currentSessionId",
                        sourceType = "chat_session",
                        title = "Chat · $dateStr$cmdTag — $firstUserMsg",
                        extractedText = convText,
                        sessionId = currentSessionId
                    ))
                }
            }
        } catch (e: Exception) {
            Log.e(TAG, "saveSessionToLibrary failed", e)
        }
    }

    // ═══════════════════════════════════════════════════════
    // HEALTH TRACKER — Feature 10
    // ═══════════════════════════════════════════════════════

    val healthProfile: StateFlow<HealthProfileEntity?> =
        healthProfileDao.get().stateIn(viewModelScope, SharingStarted.Lazily, null)

    private val _todayEpochDay = MutableStateFlow(java.time.LocalDate.now().toEpochDay())
    val todayEpochDay: StateFlow<Long> = _todayEpochDay.asStateFlow()

    val todayFoodLog: StateFlow<List<FoodLogEntity>> =
        _todayEpochDay.flatMapLatest { day ->
            foodLogDao.getForDay(day)
        }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val todayExerciseLog: StateFlow<List<ExerciseLogEntity>> =
        _todayEpochDay.flatMapLatest { day ->
            exerciseLogDao.getForDay(day)
        }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    val todayWaterLog: StateFlow<List<WaterLogEntity>> =
        _todayEpochDay.flatMapLatest { day ->
            waterLogDao.getForDay(day)
        }.stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val _healthTdeeResult = MutableStateFlow<String?>(null)
    val healthTdeeResult: StateFlow<String?> = _healthTdeeResult.asStateFlow()

    private val _healthFoodParseResult = MutableStateFlow<String?>(null)
    val healthFoodParseResult: StateFlow<String?> = _healthFoodParseResult.asStateFlow()

    private val _isHealthProcessing = MutableStateFlow(false)
    val isHealthProcessing: StateFlow<Boolean> = _isHealthProcessing.asStateFlow()

    private val _healthError = MutableStateFlow<String?>(null)
    val healthError: StateFlow<String?> = _healthError.asStateFlow()

    fun refreshTodayDate() {
        _todayEpochDay.value = java.time.LocalDate.now().toEpochDay()
    }

    fun saveHealthProfile(
        weightKg: Float,
        heightCm: Float,
        age: Int,
        isMale: Boolean,
        activityLevel: String,
        goal: String,
    ) {
        viewModelScope.launch(Dispatchers.IO) {
            healthProfileDao.upsert(
                HealthProfileEntity(
                    weightKg = weightKg,
                    heightCm = heightCm,
                    age = age,
                    isMale = isMale,
                    activityLevel = activityLevel,
                    goal = goal,
                )
            )
            recalculateTdee()
        }
    }

    private suspend fun recalculateTdee() {
        val profile = healthProfileDao.getOnce() ?: return
        _isHealthProcessing.value = true
        try {
            val day = _todayEpochDay.value
            val exercises = exerciseLogDao.getForDayOnce(day)
            val exercisesJson = org.json.JSONArray().apply {
                exercises.forEach { log ->
                    put(org.json.JSONObject(log.exercisesJson))
                }
            }.toString()

            val py = Python.getInstance()
            val calc = py.getModule("health.fitness_calculator")
            val result = calc.callAttr(
                "calculate_tdee_json",
                profile.weightKg.toDouble(),
                profile.heightCm.toDouble(),
                profile.age,
                profile.isMale,
                profile.activityLevel,
                profile.goal,
                exercisesJson,
            ).toString()
            _healthTdeeResult.value = result
        } catch (e: Exception) {
            _healthError.value = "TDEE calculation failed: ${e.message}"
            Log.e(TAG, "recalculateTdee failed", e)
        } finally {
            _isHealthProcessing.value = false
        }
    }

    fun logFoodEntry(rawInput: String, mealLabel: String) {
        if (rawInput.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            _isHealthProcessing.value = true
            _healthError.value = null
            try {
                val profile = healthProfileDao.getOnce()
                val weightKg = profile?.weightKg?.toDouble() ?: 70.0

                val py = Python.getInstance()
                val calc = py.getModule("health.fitness_calculator")
                val jsonStr = calc.callAttr("parse_food_log_json", rawInput, weightKg).toString()
                _healthFoodParseResult.value = jsonStr

                val parsed = org.json.JSONObject(jsonStr)
                val totals = parsed.getJSONObject("totals")
                val items = parsed.getJSONArray("items")

                foodLogDao.insert(
                    FoodLogEntity(
                        dateEpochDay = _todayEpochDay.value,
                        rawInput = rawInput,
                        itemsJson = items.toString(),
                        totalCalories = totals.optInt("calories", 0),
                        totalProteinG = totals.optDouble("protein_g", 0.0).toFloat(),
                        totalCarbsG = totals.optDouble("carbs_g", 0.0).toFloat(),
                        totalFatG = totals.optDouble("fat_g", 0.0).toFloat(),
                        mealLabel = mealLabel,
                    )
                )
            } catch (e: Exception) {
                _healthError.value = "Food log failed: ${e.message}"
                Log.e(TAG, "logFoodEntry failed", e)
            } finally {
                _isHealthProcessing.value = false
            }
        }
    }

    fun logExercises(exercisesJson: String) {
        viewModelScope.launch(Dispatchers.IO) {
            _isHealthProcessing.value = true
            _healthError.value = null
            try {
                val profile = healthProfileDao.getOnce()
                val weightKg = profile?.weightKg?.toDouble() ?: 70.0

                val py = Python.getInstance()
                val calc = py.getModule("health.fitness_calculator")
                val jsonStr = calc.callAttr(
                    "calculate_exercise_calories_json", exercisesJson, weightKg
                ).toString()

                val result = org.json.JSONObject(jsonStr)
                val burned = result.optInt("total_calories_burned", 0)

                exerciseLogDao.insert(
                    ExerciseLogEntity(
                        dateEpochDay = _todayEpochDay.value,
                        exercisesJson = exercisesJson,
                        totalCaloriesBurned = burned,
                    )
                )
                recalculateTdee()
            } catch (e: Exception) {
                _healthError.value = "Exercise log failed: ${e.message}"
                Log.e(TAG, "logExercises failed", e)
            } finally {
                _isHealthProcessing.value = false
            }
        }
    }

    fun logWater(amountMl: Int) {
        viewModelScope.launch(Dispatchers.IO) {
            waterLogDao.insert(
                WaterLogEntity(
                    dateEpochDay = _todayEpochDay.value,
                    amountMl = amountMl,
                )
            )
        }
    }

    fun deleteFoodEntry(entry: FoodLogEntity) {
        viewModelScope.launch(Dispatchers.IO) { foodLogDao.delete(entry) }
    }

    fun deleteExerciseEntry(entry: ExerciseLogEntity) {
        viewModelScope.launch(Dispatchers.IO) { exerciseLogDao.delete(entry) }
    }

    fun deleteWaterEntry(entry: WaterLogEntity) {
        viewModelScope.launch(Dispatchers.IO) { waterLogDao.delete(entry) }
    }

    fun clearHealthError() { _healthError.value = null }
    fun clearHealthFoodParseResult() { _healthFoodParseResult.value = null }

    // ═══════════════════════════════════════════════════════
    // PRIVACY SHIELD
    // ═══════════════════════════════════════════════════════

    val scanHistory: StateFlow<List<LinkScanEntity>> =
        linkScanDao.getRecent().stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val _linkScanResult = MutableStateFlow<LinkScanResult?>(null)
    val linkScanResult: StateFlow<LinkScanResult?> = _linkScanResult.asStateFlow()

    private val _isScanning = MutableStateFlow(false)
    val isScanning: StateFlow<Boolean> = _isScanning.asStateFlow()

    private val _linkScanError = MutableStateFlow<String?>(null)
    val linkScanError: StateFlow<String?> = _linkScanError.asStateFlow()

    fun scanLink(url: String) {
        if (url.isBlank()) return
        viewModelScope.launch(Dispatchers.IO) {
            _isScanning.value = true
            _linkScanError.value = null
            _linkScanResult.value = null
            try {
                val py = Python.getInstance()
                val mod = py.getModule("privacy.link_scanner")
                val jsonStr = mod.callAttr("scan_url", url.trim()).toString()
                val d = org.json.JSONObject(jsonStr)

                fun jsonArrayToList(key: String): List<String> {
                    val arr = d.optJSONArray(key) ?: return emptyList()
                    return (0 until arr.length()).map { arr.getString(it) }
                }

                val result = LinkScanResult(
                    originalUrl = d.getString("original_url"),
                    finalUrl = d.getString("final_url"),
                    redirectChain = jsonArrayToList("redirect_chain"),
                    riskLevel = d.getString("risk_level"),
                    riskScore = d.getInt("risk_score"),
                    flags = jsonArrayToList("flags"),
                    sslValid = d.getBoolean("ssl_valid"),
                    redirectCount = d.getInt("redirect_count"),
                    isUrlShortener = d.getBoolean("is_url_shortener"),
                    typosquattingWarning = d.optString("typosquatting_warning").ifBlank { null },
                    homographWarning = d.getBoolean("homograph_warning"),
                    ipInUrl = d.getBoolean("ip_in_url"),
                    suspiciousPort = d.getBoolean("suspicious_port"),
                    domainChanged = d.getBoolean("domain_changed"),
                    phishingKeywords = jsonArrayToList("phishing_keywords"),
                    error = d.optString("error").ifBlank { null },
                )
                _linkScanResult.value = result

                linkScanDao.insert(
                    LinkScanEntity(
                        url = result.originalUrl,
                        finalUrl = result.finalUrl,
                        riskLevel = result.riskLevel,
                        riskScore = result.riskScore,
                        flagsJson = org.json.JSONArray(result.flags).toString(),
                        sslValid = result.sslValid,
                        redirectCount = result.redirectCount,
                        domainChanged = result.domainChanged,
                    )
                )
            } catch (e: Exception) {
                _linkScanError.value = "Scan failed: ${e.message}"
                Log.e(TAG, "scanLink failed", e)
            } finally {
                _isScanning.value = false
            }
        }
    }

    fun clearLinkScan() {
        _linkScanResult.value = null
        _linkScanError.value = null
    }

    fun clearLinkScanError() { _linkScanError.value = null }

    // ── IP Address Hopper ────────────────────────────────────────────────────

    private val _currentIp = MutableStateFlow<String?>(null)
    val currentIp: StateFlow<String?> = _currentIp.asStateFlow()

    private val _ipLoading = MutableStateFlow(false)
    val ipLoading: StateFlow<Boolean> = _ipLoading.asStateFlow()

    private val _orbotInstalled = MutableStateFlow(false)
    val orbotInstalled: StateFlow<Boolean> = _orbotInstalled.asStateFlow()

    private val _orbotRunning = MutableStateFlow(false)
    val orbotRunning: StateFlow<Boolean> = _orbotRunning.asStateFlow()

    fun fetchCurrentIp() {
        viewModelScope.launch(Dispatchers.IO) {
            _ipLoading.value = true
            try {
                // When Orbot is running, route through Tor SOCKS proxy so the
                // displayed IP is the Tor exit node — not the user's real IP.
                val torProxy = if (_orbotRunning.value)
                    java.net.Proxy(java.net.Proxy.Type.SOCKS, java.net.InetSocketAddress("127.0.0.1", 9050))
                else java.net.Proxy.NO_PROXY

                val conn = java.net.URL("https://api.ipify.org").openConnection(torProxy) as java.net.HttpURLConnection
                conn.connectTimeout = 8000
                conn.readTimeout = 8000
                val ip = conn.inputStream.bufferedReader().readText().trim()
                conn.disconnect()
                _currentIp.value = ip
            } catch (e: Exception) {
                try {
                    val torProxy = if (_orbotRunning.value)
                        java.net.Proxy(java.net.Proxy.Type.SOCKS, java.net.InetSocketAddress("127.0.0.1", 9050))
                    else java.net.Proxy.NO_PROXY
                    val conn = java.net.URL("https://checkip.amazonaws.com").openConnection(torProxy) as java.net.HttpURLConnection
                    conn.connectTimeout = 8000
                    conn.readTimeout = 8000
                    val ip = conn.inputStream.bufferedReader().readText().trim()
                    conn.disconnect()
                    _currentIp.value = ip
                } catch (_: Exception) {
                    _currentIp.value = "Unable to fetch"
                }
            } finally {
                _ipLoading.value = false
            }
        }
    }

    fun checkOrbotStatus() {
        val ctx = getApplication<Application>()
        _orbotInstalled.value = com.nexus.app.features.privacy.OrbotHelper.isOrbotInstalled(ctx)
        viewModelScope.launch(Dispatchers.IO) {
            _orbotRunning.value = com.nexus.app.features.privacy.OrbotHelper.isOrbotRunning()
        }
    }

    fun requestOrbotNewCircuit() {
        val ctx = getApplication<Application>()
        if (!com.nexus.app.features.privacy.OrbotHelper.isOrbotInstalled(ctx)) return
        viewModelScope.launch(Dispatchers.IO) {
            // Start Orbot if not already running
            runCatching {
                ctx.sendBroadcast(
                    Intent("org.torproject.android.intent.action.START")
                        .setPackage("org.torproject.android")
                )
            }
            // Request a new Tor circuit (new exit node = new IP)
            runCatching {
                ctx.sendBroadcast(
                    Intent("org.torproject.android.intent.action.REQUEST_NEW_IDENTITY")
                        .setPackage("org.torproject.android")
                )
            }
            // Wait for Orbot to establish the new circuit, then re-fetch IP
            delay(4000)
            _orbotRunning.value = com.nexus.app.features.privacy.OrbotHelper.isOrbotRunning()
            fetchCurrentIp()
        }
    }

    // ── MAC Randomization Status ─────────────────────────────────────────────

    data class MacStatus(
        val wifiMacRandomized: Boolean,
        val macAddress: String, // always "randomized by OS" on API 33+
        val explanation: String
    )

    private val _macStatus = MutableStateFlow(
        MacStatus(
            wifiMacRandomized = true,
            macAddress = "XX:XX:XX:XX:XX:XX",
            explanation = "Android 13+ enforces per-network MAC randomization. Apps cannot read or change your real MAC address."
        )
    )
    val macStatus: StateFlow<MacStatus> = _macStatus.asStateFlow()

    fun refreshMacStatus() {
        // On Android 13+ (API 33), WifiInfo.getMacAddress() always returns
        // "02:00:00:00:00:00" and real MAC is inaccessible without root.
        // The OS randomizes the MAC per-network automatically.
        _macStatus.value = MacStatus(
            wifiMacRandomized = true,
            macAddress = "Randomized by Android",
            explanation = "Android ${android.os.Build.VERSION.RELEASE} automatically randomizes your Wi-Fi MAC address for each network. No app (including NEXUS) can read or override your real hardware MAC without root access."
        )
    }

    // ═══════════════════════════════════════════════════════
    // AI CORE PIPELINE — Phase 1–4
    // ═══════════════════════════════════════════════════════

    // ── DataStore-backed model paths ─────────────────────────────────────────

    val whisperModelPath: StateFlow<String> = prefs.data
        .map { it[PreferencesKeys.WHISPER_MODEL_PATH] ?: "" }
        .stateIn(viewModelScope, SharingStarted.Lazily, "")

    val lfmModelPath: StateFlow<String> = prefs.data
        .map { it[PreferencesKeys.LFM_MODEL_PATH] ?: "" }
        .stateIn(viewModelScope, SharingStarted.Lazily, "")

    fun setWhisperModelPath(path: String) {
        viewModelScope.launch { prefs.edit { it[PreferencesKeys.WHISPER_MODEL_PATH] = path } }
    }

    fun clearWhisperModelPath() {
        viewModelScope.launch { prefs.edit { it.remove(PreferencesKeys.WHISPER_MODEL_PATH) } }
    }

    fun setLfmModelPath(path: String) {
        viewModelScope.launch { prefs.edit { it[PreferencesKeys.LFM_MODEL_PATH] = path } }
    }

    fun clearLfmModelPath() {
        viewModelScope.launch { prefs.edit { it.remove(PreferencesKeys.LFM_MODEL_PATH) } }
    }

    val intentModelPath: StateFlow<String> = prefs.data
        .map { it[PreferencesKeys.INTENT_MODEL_PATH] ?: "" }
        .stateIn(viewModelScope, SharingStarted.Lazily, "")

    fun setIntentModelPath(path: String) {
        viewModelScope.launch { prefs.edit { it[PreferencesKeys.INTENT_MODEL_PATH] = path } }
    }

    fun clearIntentModelPath() {
        viewModelScope.launch { prefs.edit { it.remove(PreferencesKeys.INTENT_MODEL_PATH) } }
    }

    fun loadIntentModelFromUri(uri: android.net.Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val name = "intent_${System.currentTimeMillis()}.onnx"
                val dest = File(getApplication<Application>().getExternalFilesDir(null), "models/$name")
                dest.parentFile?.mkdirs()
                getApplication<Application>().contentResolver.openInputStream(uri)?.use { ins ->
                    FileOutputStream(dest).use { out -> ins.copyTo(out) }
                }
                setIntentModelPath(dest.absolutePath)
                Log.i(TAG, "Intent classifier model copied to: ${dest.absolutePath}")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to copy intent classifier model", e)
            }
        }
    }

    /**
     * Load a Whisper model from a content URI, copy to externalFilesDir/models/,
     * and persist the absolute path.  Follows the same pattern as [loadModelFromUri].
     */
    fun loadWhisperModelFromUri(uri: android.net.Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val name  = "whisper_${System.currentTimeMillis()}.onnx"
                val dest  = File(getApplication<Application>().getExternalFilesDir(null), "models/$name")
                dest.parentFile?.mkdirs()
                getApplication<Application>().contentResolver.openInputStream(uri)?.use { ins ->
                    FileOutputStream(dest).use { out -> ins.copyTo(out) }
                }
                setWhisperModelPath(dest.absolutePath)
                Log.i(TAG, "Whisper model copied to: ${dest.absolutePath}")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to copy Whisper model", e)
            }
        }
    }

    fun loadLfmModelFromUri(uri: android.net.Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            try {
                val name = "lfm_${System.currentTimeMillis()}.gguf"
                val dest = File(getApplication<Application>().getExternalFilesDir(null), "models/$name")
                dest.parentFile?.mkdirs()
                getApplication<Application>().contentResolver.openInputStream(uri)?.use { ins ->
                    FileOutputStream(dest).use { out -> ins.copyTo(out) }
                }
                setLfmModelPath(dest.absolutePath)
                Log.i(TAG, "LFM model copied to: ${dest.absolutePath}")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to copy LFM model", e)
            }
        }
    }

    // ── TTS model directory (user-selected) ─────────────────────────────────

    val ttsModelDir: StateFlow<String> = prefs.data
        .map { it[PreferencesKeys.TTS_MODEL_DIR] ?: "" }
        .stateIn(viewModelScope, SharingStarted.Lazily, "")

    fun setTtsModelDir(dirPath: String) {
        viewModelScope.launch { prefs.edit { it[PreferencesKeys.TTS_MODEL_DIR] = dirPath } }
    }

    fun clearTtsModelDir() {
        viewModelScope.launch { prefs.edit { it.remove(PreferencesKeys.TTS_MODEL_DIR) } }
    }

    fun loadTtsDirFromUri(uri: android.net.Uri) {
        viewModelScope.launch(Dispatchers.IO) {
            val ctx = getApplication<Application>()
            try {
                ctx.contentResolver.takePersistableUriPermission(
                    uri, android.content.Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            } catch (_: Exception) {}
            setTtsModelDir(uri.toString())
        }
    }

    // ── TTS asset copy-on-first-run (legacy — no-op; user now selects folder) ─

    /**
     * Previously copied TTS assets from APK assets. Kept as a no-op so any
     * existing call sites compile; actual path is now set via [loadTtsDirFromUri].
     */
    fun ensureTtsAssetsCopied() {
        // No-op: TTS files are no longer bundled in APK assets.
        // The user selects their Kokoro folder via Settings > AI Models.
    }

    // ── Stealth Recall state ─────────────────────────────────────────────────

    val volumeTriggerEnabled: StateFlow<Boolean> = prefs.data
        .map { it[PreferencesKeys.NEXUS_VOLUME_TRIGGER_ENABLED] ?: true }
        .stateIn(viewModelScope, SharingStarted.Lazily, true)

    fun setVolumeTriggerEnabled(enabled: Boolean) {
        viewModelScope.launch { prefs.edit { it[PreferencesKeys.NEXUS_VOLUME_TRIGGER_ENABLED] = enabled } }
    }

    val voiceRecalls: StateFlow<List<VoiceRecallEntity>> = voiceRecallDao.getAll()
        .stateIn(viewModelScope, SharingStarted.Lazily, emptyList())

    private val _stealthRecallStatus = MutableStateFlow("IDLE")
    val stealthRecallStatus: StateFlow<String> = _stealthRecallStatus.asStateFlow()

    private val _recallPipelineStatus = MutableStateFlow("")
    val recallPipelineStatus: StateFlow<String> = _recallPipelineStatus.asStateFlow()

    // Broadcast receiver that listens for StealthRecallService pipeline steps and completion
    private val stealthRecallReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                StealthRecallService.ACTION_DONE -> {
                    val id = intent.getLongExtra(StealthRecallService.EXTRA_RECALL_ID, -1L)
                    Log.i(TAG, "Stealth recall saved: id=$id")
                    _stealthRecallStatus.value = "DONE"
                    _recallPipelineStatus.value = "DONE"
                }
                StealthRecallService.ACTION_PIPELINE_STEP -> {
                    val step = intent.getStringExtra(StealthRecallService.EXTRA_STEP) ?: return
                    _recallPipelineStatus.value = step
                }
            }
        }
    }

    init {
        val filter = IntentFilter().apply {
            addAction(StealthRecallService.ACTION_DONE)
            addAction(StealthRecallService.ACTION_PIPELINE_STEP)
        }
        ContextCompat.registerReceiver(
            getApplication(), stealthRecallReceiver, filter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    fun deleteVoiceRecall(recall: VoiceRecallEntity) {
        viewModelScope.launch(Dispatchers.IO) { voiceRecallDao.delete(recall) }
    }

    // ── VL screenshot analysis — lifecycle coordination ───────────────────────
    // ScreenshotObserverService broadcasts ACTION_FORCE_UNLOAD_FOR_VL before
    // loading the vision model; we unload the chat LLM and reply with VL_READY.
    // After VL analysis completes (VL_DONE) we reload the chat model.

    private val vlCoordinationReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                ScreenshotObserverService.ACTION_FORCE_UNLOAD_FOR_VL -> {
                    viewModelScope.launch(Dispatchers.IO) {
                        runCatching {
                            llm.unload()
                            _isModelLoaded.value = false
                            Log.i(TAG, "LLM unloaded for VL screenshot analysis")
                        }
                        getApplication<Application>().sendBroadcast(
                            Intent(ScreenshotObserverService.ACTION_VL_READY).apply {
                                `package` = getApplication<Application>().packageName
                            }
                        )
                    }
                }
                ScreenshotObserverService.ACTION_VL_DONE -> {
                    viewModelScope.launch(Dispatchers.IO) {
                        if (!_isModelLoaded.value) loadModelIfAvailable()
                    }
                }
            }
        }
    }

    init {
        val vlFilter = IntentFilter().apply {
            addAction(ScreenshotObserverService.ACTION_FORCE_UNLOAD_FOR_VL)
            addAction(ScreenshotObserverService.ACTION_VL_DONE)
        }
        ContextCompat.registerReceiver(
            getApplication(), vlCoordinationReceiver, vlFilter,
            ContextCompat.RECEIVER_NOT_EXPORTED
        )
    }

    // ── App Lifecycle — Model Offloading ─────────────────────────────────────
    // Called from MainActivity via ProcessLifecycleOwner.
    // Offload all models when app goes to background (recents),
    // reload LLM when app comes back to foreground.

    fun onAppBackgrounded() {
        if (_timerState.value == TimerState.RUNNING || _timerState.value == TimerState.PAUSED) {
            // Timer is active in the service — don't destroy the LLM yet,
            // it may be needed for debrief when the timer finishes.
            // But we still free RAM from the LLM since debrief is not critical.
        }
        viewModelScope.launch(Dispatchers.IO) {
            try {
                llm.unload()
                _isModelLoaded.value = false
                Log.i(TAG, "Models offloaded -- app backgrounded")
            } catch (e: Exception) {
                Log.e(TAG, "Failed to offload models on background", e)
            }
        }
    }

    fun onAppForegrounded() {
        viewModelScope.launch(Dispatchers.IO) {
            if (!_isModelLoaded.value) {
                loadModelIfAvailable()
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        saveSessionToLibrary()
        llm.destroy()
        runCatching {
            getApplication<Application>().unregisterReceiver(stealthRecallReceiver)
            getApplication<Application>().unregisterReceiver(vlCoordinationReceiver)
            getApplication<Application>().unregisterReceiver(focusTickReceiver)
        }
    }
}