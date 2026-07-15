package com.nexus.app

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.LibraryBooks
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ProcessLifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import com.nexus.app.features.chat.ChatScreen
import com.nexus.app.features.deepwork.DeepWorkScreen
import com.nexus.app.features.detail.DetailScreen
import com.nexus.app.features.health.HealthScreen
import com.nexus.app.features.library.LibraryScreen
import com.nexus.app.features.privacy.PrivacyScreen
import com.nexus.app.features.settings.SettingsScreen
import com.nexus.app.features.watchlist.WatchlistScreen
import com.nexus.app.ui.theme.NexusTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()

        val sharedUrl = extractSharedUrl(intent)

        setContent {
            NexusTheme {
                NexusApp(sharedUrl)
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
    }

    private fun extractSharedUrl(intent: Intent?): String {
        if (intent?.action == Intent.ACTION_SEND && intent.type == "text/plain") {
            return intent.getStringExtra(Intent.EXTRA_TEXT) ?: ""
        }
        return ""
    }
}

@Composable
fun NexusApp(initialUrl: String = "") {
    val vm: NexusViewModel = viewModel()

    // ── Library / Detail ──────────────────────────────────────
    val items           by vm.allItems.collectAsState()
    val isProcessing    by vm.isProcessing.collectAsState()
    val selectedItem    by vm.selectedItem.collectAsState()
    val chatMessages    by vm.chatMessages.collectAsState()
    val isChatting      by vm.isChatting.collectAsState()

    // ── Model ─────────────────────────────────────────────────
    val isModelLoaded     by vm.isModelLoaded.collectAsState()
    val isModelLoading    by vm.isModelLoading.collectAsState()
    val modelLoadingName  by vm.modelLoadingName.collectAsState()
    val loadedModelName   by vm.loadedModelName.collectAsState()
    val loadedModelSizeMb by vm.loadedModelSizeMb.collectAsState()
    val defaultCommand    by vm.defaultCommand.collectAsState()

    // ── Screenshot / Gmail / YouTube ──────────────────────────
    val screenshotIndexingEnabled by vm.screenshotIndexingEnabled.collectAsState()
    val monitoredScreenshotPaths  by vm.monitoredScreenshotPaths.collectAsState()
    val gmailEmail        by vm.gmailEmail.collectAsState()
    val gmailAppPassword  by vm.gmailAppPassword.collectAsState()
    val gmailLabel        by vm.gmailLabel.collectAsState()
    val gmailSyncEnabled  by vm.gmailSyncEnabled.collectAsState()
    val isGmailSyncing    by vm.isGmailSyncing.collectAsState()
    val subscribedChannels  by vm.subscribedChannels.collectAsState()
    val ytMonitorEnabled    by vm.ytMonitorEnabled.collectAsState()
    val ytMonitorHour       by vm.ytMonitorHour.collectAsState()
    val ytMonitorMinute     by vm.ytMonitorMinute.collectAsState()
    val isResolvingChannel  by vm.isResolvingChannel.collectAsState()
    val channelResolveError by vm.channelResolveError.collectAsState()

    // ── Focus ─────────────────────────────────────────────────
    val timerState              by vm.timerState.collectAsState()
    val totalSeconds            by vm.totalSeconds.collectAsState()
    val remainingSeconds        by vm.remainingSeconds.collectAsState()
    val debriefMessage          by vm.debriefMessage.collectAsState()
    val isGeneratingDebrief     by vm.isGeneratingDebrief.collectAsState()
    val focusSessions           by vm.focusSessions.collectAsState()
    val focusModeType           by vm.focusModeType.collectAsState()
    val focusPriorityContacts   by vm.focusPriorityContacts.collectAsState()
    val isOnBreak               by vm.isOnBreak.collectAsState()
    val focusEndTimeFormatted   by vm.focusEndTimeFormatted.collectAsState()
    val voicemails              by vm.voicemails.collectAsState()
    val focusCallLog            by vm.focusCallLog.collectAsState()

    val streamingMessage      by vm.streamingMessage.collectAsState()

    // ── Phase 10: Global Chat + Watchlist ─────────────────────
    val globalChatMessages       by vm.globalChatMessages.collectAsState()
    val watchlistItems           by vm.watchlistItems.collectAsState()
    val isResolvingMetadata      by vm.isResolvingMetadata.collectAsState()
    val metadataError            by vm.metadataError.collectAsState()
    val pendingMetadataPreview   by vm.pendingMetadataPreview.collectAsState()
    val pendingWatchlistFromChat by vm.pendingWatchlistFromChat.collectAsState()
    val calendarEnabled      by vm.calendarEnabled.collectAsState()
    val calendarWorkerHour   by vm.calendarWorkerHour.collectAsState()
    val calendarWorkerMinute by vm.calendarWorkerMinute.collectAsState()
    val calendarPermNeeded   by vm.calendarPermissionNeeded.collectAsState()
    val isViewingOldSession  by vm.isViewingOldSession.collectAsState()

    // ── Health Tracker ────────────────────────────────────────
    val healthProfile        by vm.healthProfile.collectAsState()
    val healthTdeeResult     by vm.healthTdeeResult.collectAsState()
    val todayFoodLog         by vm.todayFoodLog.collectAsState()
    val todayExerciseLog     by vm.todayExerciseLog.collectAsState()
    val todayWaterLog        by vm.todayWaterLog.collectAsState()
    val isHealthProcessing   by vm.isHealthProcessing.collectAsState()
    val healthError          by vm.healthError.collectAsState()

    // ── Privacy Shield ────────────────────────────────────────
    val linkScanResult  by vm.linkScanResult.collectAsState()
    val isScanning      by vm.isScanning.collectAsState()
    val linkScanError   by vm.linkScanError.collectAsState()
    val scanHistory     by vm.scanHistory.collectAsState()
    val currentIp       by vm.currentIp.collectAsState()
    val ipLoading       by vm.ipLoading.collectAsState()
    val orbotInstalled  by vm.orbotInstalled.collectAsState()
    val orbotRunning    by vm.orbotRunning.collectAsState()
    val macStatus       by vm.macStatus.collectAsState()

    // ── AI Core Pipeline ──────────────────────────────────────
    val whisperModelPath     by vm.whisperModelPath.collectAsState()
    val lfmModelPath         by vm.lfmModelPath.collectAsState()
    val ttsModelDir          by vm.ttsModelDir.collectAsState()
    val intentModelPath      by vm.intentModelPath.collectAsState()
    val recallPipelineStatus by vm.recallPipelineStatus.collectAsState()

    // ── App Lifecycle — offload models on background, reload on foreground ──
    DisposableEffect(vm) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_STOP  -> vm.onAppBackgrounded()
                Lifecycle.Event.ON_START -> vm.onAppForegrounded()
                else -> {}
            }
        }
        ProcessLifecycleOwner.get().lifecycle.addObserver(observer)
        onDispose {
            ProcessLifecycleOwner.get().lifecycle.removeObserver(observer)
        }
    }

    var selectedTab by remember { mutableIntStateOf(0) }

    // DetailScreen overlays everything when an item is selected
    if (selectedItem != null) {
        DetailScreen(
            item = selectedItem!!,
            chatMessages = chatMessages,
            isChatting = isChatting,
            onBack = { vm.selectItem(null) },
            onSendMessage = { vm.sendChatMessage(it) },
            onViewInChat = if (selectedItem!!.sessionId != null) {
                {
                    vm.viewChatSession(selectedItem!!.sessionId!!)
                    vm.selectItem(null)
                    selectedTab = 0
                }
            } else null
        )
        return
    }

    val filePickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri -> if (uri != null) vm.loadModelFromUri(uri) }

    val whisperPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri -> if (uri != null) vm.loadWhisperModelFromUri(uri) }

    val lfmPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri -> if (uri != null) vm.loadLfmModelFromUri(uri) }

    val intentPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.GetContent()
    ) { uri -> if (uri != null) vm.loadIntentModelFromUri(uri) }

    val ttsDirPickerLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree()
    ) { uri -> if (uri != null) vm.loadTtsDirFromUri(uri) }

    val calendarPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { permissions ->
        val granted = permissions[android.Manifest.permission.WRITE_CALENDAR] == true &&
                      permissions[android.Manifest.permission.READ_CALENDAR] == true
        vm.onCalendarPermissionResult(granted)
    }

    LaunchedEffect(calendarPermNeeded) {
        if (calendarPermNeeded) {
            calendarPermLauncher.launch(arrayOf(
                android.Manifest.permission.READ_CALENDAR,
                android.Manifest.permission.WRITE_CALENDAR
            ))
            vm.clearCalendarPermissionRequest()
        }
    }

    Scaffold(
        bottomBar = {
            NavigationBar {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick  = { selectedTab = 0 },
                    icon     = { Icon(Icons.Default.Chat, "Chat") },
                    label    = { Text("Chat") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick  = { selectedTab = 1 },
                    icon     = { Icon(Icons.AutoMirrored.Filled.LibraryBooks, "Library") },
                    label    = { Text("Library") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick  = { selectedTab = 2 },
                    icon     = { Icon(Icons.Default.Bookmarks, "Watchlist") },
                    label    = { Text("Watchlist") }
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick  = { selectedTab = 3 },
                    icon     = { Icon(Icons.Default.Timer, "FlowState") },
                    label    = { Text("FlowState") }
                )
                NavigationBarItem(
                    selected = selectedTab == 4,
                    onClick  = { selectedTab = 4 },
                    icon     = { Icon(Icons.Default.FitnessCenter, "Health") },
                    label    = { Text("Health") }
                )
                NavigationBarItem(
                    selected = selectedTab == 5,
                    onClick  = { selectedTab = 5 },
                    icon     = { Icon(Icons.Default.Security, "Privacy") },
                    label    = { Text("Privacy") }
                )
                NavigationBarItem(
                    selected = selectedTab == 6,
                    onClick  = { selectedTab = 6 },
                    icon     = { Icon(Icons.Default.Settings, "Settings") },
                    label    = { Text("Settings") }
                )
            }
        }
    ) { padding ->
        Box(Modifier.padding(padding)) {
            when (selectedTab) {
                0 -> ChatScreen(
                    isModelLoaded        = isModelLoaded,
                    isModelLoading       = isModelLoading,
                    modelLoadingName     = modelLoadingName,
                    messages             = globalChatMessages,
                    isSending            = isProcessing,
                    initialUrl           = initialUrl,
                    streamingMessage     = streamingMessage,
                    pendingWatchlistFromChat = pendingWatchlistFromChat,
                    isViewingOldSession  = isViewingOldSession,
                    onSendMessage        = {
                        if (isViewingOldSession) vm.returnToCurrentSession()
                        vm.sendGlobalChatMessage(it)
                    },
                    onLoadModel          = { filePickerLauncher.launch("*/*") },
                    onViewLibraryItem    = { id ->
                        items.find { it.id == id }?.let { vm.selectItem(it) }
                    },
                    onConfirmWatchlist   = { vm.confirmWatchlistFromChat() },
                    onCancelWatchlist    = { vm.cancelWatchlistFromChat() },
                    onReturnToCurrentSession = { vm.returnToCurrentSession() }
                )
                1 -> LibraryScreen(
                    items                = items,
                    onItemClick          = { vm.selectItem(it) },
                    onDeleteItem         = { vm.deleteItem(it) },
                    recallPipelineStatus = recallPipelineStatus
                )
                2 -> WatchlistScreen(
                    items                  = watchlistItems,
                    isResolvingMetadata    = isResolvingMetadata,
                    metadataError          = metadataError,
                    pendingMetadataPreview = pendingMetadataPreview,
                    onSearchMetadata       = { title, type -> vm.searchWatchlistMetadata(title, type) },
                    onConfirmAdd           = { vm.confirmAddWatchlistItem() },
                    onClearPending         = { vm.clearPendingMetadata() },
                    onClearError           = { vm.clearMetadataError() },
                    onUpdateStatus         = { item, status -> vm.updateWatchlistStatus(item, status) },
                    onUpdateRating         = { id, rating -> vm.updateWatchlistRating(id, rating) },
                    onUpdateNotes          = { id, notes -> vm.updateWatchlistNotes(id, notes) },
                    onDelete               = { vm.deleteWatchlistItem(it) }
                )
                3 -> DeepWorkScreen(
                    timerState              = timerState,
                    totalSeconds            = totalSeconds,
                    remainingSeconds        = remainingSeconds,
                    debriefMessage          = debriefMessage,
                    isGeneratingDebrief     = isGeneratingDebrief,
                    sessions                = focusSessions,
                    focusModeType           = focusModeType,
                    focusPriorityContacts   = focusPriorityContacts,
                    isOnBreak               = isOnBreak,
                    focusEndTime            = focusEndTimeFormatted,
                    onSetFocusDuration      = { vm.setFocusDuration(it) },
                    onStart                 = { vm.startTimer() },
                    onPause                 = { vm.pauseTimer() },
                    onResume                = { vm.resumeTimer() },
                    onStop                  = { vm.stopTimer() },
                    onReset                 = { vm.resetTimer() },
                    voicemails              = voicemails,
                    onSetFocusModeType      = { vm.setFocusModeType(it) },
                    onAddPriorityContact    = { vm.addFocusPriorityContact(it) },
                    onRemovePriorityContact = { vm.removeFocusPriorityContact(it) },
                    onStartBreak            = { vm.startBreak() },
                    onEndBreak              = { vm.endBreak() },
                    onDeleteVoicemail       = { vm.deleteVoicemail(it) },
                    onRefreshVoicemails     = { vm.refreshVoicemails() },
                    focusCallLog            = focusCallLog
                )
                4 -> HealthScreen(
                    healthProfile      = healthProfile,
                    tdeeResultJson     = healthTdeeResult,
                    foodLog            = todayFoodLog,
                    exerciseLog        = todayExerciseLog,
                    waterLog           = todayWaterLog,
                    isProcessing       = isHealthProcessing,
                    healthError        = healthError,
                    onSaveProfile      = { w, h, a, m, al, g -> vm.saveHealthProfile(w, h, a, m, al, g) },
                    onLogFood          = { text, meal -> vm.logFoodEntry(text, meal) },
                    onLogExercises     = { vm.logExercises(it) },
                    onLogWater         = { vm.logWater(it) },
                    onDeleteFood       = { vm.deleteFoodEntry(it) },
                    onDeleteExercise   = { vm.deleteExerciseEntry(it) },
                    onDeleteWater      = { vm.deleteWaterEntry(it) },
                    onClearError       = { vm.clearHealthError() }
                )
                5 -> PrivacyScreen(
                    scanResult       = linkScanResult,
                    isScanning       = isScanning,
                    scanError        = linkScanError,
                    scanHistory      = scanHistory,
                    libraryItems     = items,
                    focusSessions    = focusSessions,
                    foodLogCount     = todayFoodLog.size,
                    watchlistItems   = watchlistItems,
                    currentIp        = currentIp,
                    ipLoading        = ipLoading,
                    orbotInstalled   = orbotInstalled,
                    orbotRunning     = orbotRunning,
                    macStatus        = macStatus,
                    onScanUrl        = { vm.scanLink(it) },
                    onClearScan      = { vm.clearLinkScan() },
                    onClearError     = { vm.clearLinkScanError() },
                    onFetchIp        = { vm.fetchCurrentIp() },
                    onCheckOrbot     = { vm.checkOrbotStatus() },
                    onHopIp          = { vm.requestOrbotNewCircuit() },
                    onRefreshMac     = { vm.refreshMacStatus() },
                )
                6 -> SettingsScreen(
                    modelName                    = loadedModelName,
                    modelSizeMb                  = loadedModelSizeMb,
                    defaultCommand               = defaultCommand,
                    screenshotIndexingEnabled    = screenshotIndexingEnabled,
                    monitoredScreenshotPaths     = monitoredScreenshotPaths,
                    onAddMonitoredPath           = { vm.addMonitoredPath(it) },
                    onRemoveMonitoredPath        = { vm.removeMonitoredPath(it) },
                    gmailEmail                   = gmailEmail,
                    gmailAppPassword             = gmailAppPassword,
                    gmailLabel                   = gmailLabel,
                    gmailSyncEnabled             = gmailSyncEnabled,
                    isGmailSyncing               = isGmailSyncing,
                    onChangeModel                = { filePickerLauncher.launch("*/*") },
                    onUnloadModel                = { vm.unloadModel() },
                    onSetDefaultCommand          = { vm.setDefaultCommand(it) },
                    onSetScreenshotIndexingEnabled = { vm.setScreenshotIndexingEnabled(it) },
                    onSetGmailCredentials        = { e, p -> vm.setGmailCredentials(e, p) },
                    onSetGmailLabel              = { vm.setGmailLabel(it) },
                    onSetGmailSyncEnabled        = { vm.setGmailSyncEnabled(it) },
                    onSyncGmailNow               = { vm.syncGmailNow() },
                    subscribedChannels           = subscribedChannels,
                    ytMonitorEnabled             = ytMonitorEnabled,
                    ytMonitorHour                = ytMonitorHour,
                    ytMonitorMinute              = ytMonitorMinute,
                    isResolvingChannel           = isResolvingChannel,
                    channelResolveError          = channelResolveError,
                    onSetYtMonitorEnabled        = { vm.setYtMonitorEnabled(it) },
                    onSetYtMonitorTime           = { h, m -> vm.setYtMonitorTime(h, m) },
                    onAddChannel                 = { vm.addSubscribedChannel(it) },
                    onRemoveChannel              = { vm.removeSubscribedChannel(it) },
                    onImportCsv                  = { vm.importChannelsFromCsv(it) },
                    onClearChannelError          = { vm.clearChannelResolveError() },
                    calendarEnabled              = calendarEnabled,
                    calendarWorkerHour           = calendarWorkerHour,
                    calendarWorkerMinute         = calendarWorkerMinute,
                    onCalendarEnabledChange      = { vm.setCalendarEnabled(it) },
                    onCalendarTimeSelected       = { h, m -> vm.setCalendarWorkerTime(h, m) },
                    onClearAllData               = { vm.clearAllData() },
                    whisperModelPath             = whisperModelPath,
                    lfmModelPath                 = lfmModelPath,
                    ttsModelDir                  = ttsModelDir,
                    intentModelPath              = intentModelPath,
                    onPickWhisperModel           = { whisperPickerLauncher.launch("*/*") },
                    onPickLlmModel               = { filePickerLauncher.launch("*/*") },
                    onPickLfmModel               = { lfmPickerLauncher.launch("*/*") },
                    onPickTtsDir                 = { ttsDirPickerLauncher.launch(null) },
                    onPickIntentModel            = { intentPickerLauncher.launch("*/*") },
                    onClearWhisperModel          = { vm.clearWhisperModelPath() },
                    onClearLfmModel              = { vm.clearLfmModelPath() },
                    onClearTtsDir                = { vm.clearTtsModelDir() },
                    onClearIntentModel           = { vm.clearIntentModelPath() }
                )
            }
        }
    }
}
