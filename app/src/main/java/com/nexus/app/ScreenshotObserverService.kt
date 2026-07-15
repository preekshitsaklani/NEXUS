package com.nexus.app

import android.app.Notification
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.database.ContentObserver
import android.net.Uri
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.MediaStore
import android.util.Log
import java.io.File
import androidx.core.app.NotificationCompat
import com.nexus.app.ai.NexusLLM
import com.nexus.app.data.db.NexusDatabase
import com.nexus.app.data.db.ContentItemEntity
import com.nexus.app.data.prefs.PreferencesKeys
import com.nexus.app.data.prefs.dataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull

/**
 * Persistent foreground service that:
 *   1. Watches MediaStore for new screenshots via ContentObserver.
 *   2. On each screenshot: coordinates with NexusViewModel to unload the chat LLM,
 *      loads the VL model, runs image analysis with the full VL prompt, unloads.
 *   3. Detects a rapid SCREEN_OFF → SCREEN_ON sequence (50–500 ms) as a
 *      "double power-press" to toggle Stealth Recall (reliable on all Android 13+ devices
 *      since screen-state broadcasts are never intercepted by the OS).
 *
 * All three components share this one foreground service so NEXUS needs only a single
 * persistent notification while idle.
 */
class ScreenshotObserverService : Service() {

    companion object {
        private const val TAG = "ScreenshotObserver"
        const val NOTIF_ID = 3001

        const val PREFS_NAME = "screenshot_observer"
        const val KEY_LAST_SCREENSHOT_TIME = "last_screenshot_time"
        const val KEY_LAST_SCREENSHOT_PATH = "last_screenshot_path"
        const val KEY_VL_PROCESSING = "vl_processing"

        const val ACTION_SCREENSHOT_DETECTED = "com.nexus.app.SCREENSHOT_DETECTED"
        const val EXTRA_SCREENSHOT_PATH = "screenshot_path"

        // VL lifecycle coordination — see NexusViewModel.vlCoordinationReceiver
        const val ACTION_FORCE_UNLOAD_FOR_VL = "com.nexus.app.FORCE_UNLOAD_FOR_VL"
        const val ACTION_VL_READY            = "com.nexus.app.VL_READY"
        const val ACTION_VL_DONE             = "com.nexus.app.VL_DONE"

        const val KEY_SCREENSHOT_CAPTURE_TIME = "screenshot_capture_time"
        const val AUDIO_CORRELATION_WINDOW_MS = 2 * 60 * 1_000L

        private val VL_PROMPT = """
You are the world's most advanced Vision Language Model. Your primary capability is to see, understand, and analyze images with unprecedented depth, precision, and nuance. You do not merely describe what is visible; you deconstruct the visual data into granular details and synthesize those details into profound, logical deductions about the image's context, purpose, and story.

Analyze the provided image and extract every possible visual detail. Organize these details logically, and conclude with a highly perceptive "intuition" analysis that deduces the environment, the likely purpose of the image, and the contextual narrative surrounding the primary subject(s). Your entire response must be strictly formatted as a valid JSON object.

When processing an image, systematically evaluate:
1) Primary Subject(s): Identify the main focus. Detail appearance, clothing, expressions, posture, physical characteristics.
2) Environment & Background: Describe setting exhaustively. Indoor/outdoor? Architecture, nature, spatial characteristics.
3) Objects & Props: List all secondary/tertiary items. Note placement, condition, relationship to subject.
4) Lighting & Composition: Analyze light source, shadows, color palette, camera angle, depth of field, framing.
5) Text & Symbols (OCR): Transcribe any visible text, logos, or symbols with context and placement.

Based on extracted visual data, formulate an intuition profile:
1) Subject-Environment Relationship: How does the subject interact with surroundings?
2) Likely Purpose: Why was this image taken? (social media, professional, ecommerce, journalism, security, etc.)
3) Contextual Depiction: What is the deeper narrative?

Output ONLY this JSON (no markdown, no extra text):
{
  "visual_analysis": {
    "primary_subject": {
      "identity_or_type": "string",
      "detailed_description": "string",
      "clothing_and_styling": "string",
      "expression_and_body_language": "string"
    },
    "environment": {
      "setting_type": "string",
      "background_details": "string",
      "weather_or_atmosphere": "string"
    },
    "objects_and_props": [
      {
        "item": "string",
        "description_and_placement": "string"
      }
    ],
    "technical_elements": {
      "lighting": "string",
      "color_palette": "string",
      "camera_angle_and_framing": "string"
    },
    "text_and_symbols": ["string"]
  },
  "intuition_and_deduction": {
    "environmental_deduction": "string",
    "contextual_depiction": "string",
    "likely_purpose": "string"
  }
}
""".trimIndent()
    }

    private var screenshotObserver: ContentObserver? = null
    private var vlJob: Job? = null
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var sharedPrefs: SharedPreferences
    private var audioCorrelationReceiver: BroadcastReceiver? = null

    // ── Double power-press detection ─────────────────────────────────────────
    // Rapid SCREEN_OFF → SCREEN_ON (gap 50–800 ms) = double press.
    // This fires even when the OEM intercepts KEYCODE_POWER in AccessibilityService.
    //
    // recallActive is always re-read from SharedPreferences (the single source of
    // truth shared with RecallTileService and StealthRecallService) so we never
    // desync when the pipeline finishes and the service stops itself.
    private var lastScreenOffTime = 0L

    private val screenStateReceiver = object : BroadcastReceiver() {
        override fun onReceive(ctx: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_SCREEN_OFF -> lastScreenOffTime = System.currentTimeMillis()
                Intent.ACTION_SCREEN_ON  -> {
                    val gap = System.currentTimeMillis() - lastScreenOffTime
                    // Reset so a stale OFF timestamp can't cause a false positive
                    // on the next unrelated SCREEN_ON event.
                    lastScreenOffTime = 0L
                    if (gap in 50..800) onDoublePowerPress()
                }
            }
        }
    }

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        sharedPrefs = getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
        registerReceiver(screenStateReceiver, IntentFilter().apply {
            addAction(Intent.ACTION_SCREEN_OFF)
            addAction(Intent.ACTION_SCREEN_ON)
        }, Context.RECEIVER_NOT_EXPORTED)

        // Cancel VL analysis if audio recording starts within 2 min of a screenshot.
        // NOTE: StealthRecallService must sendBroadcast(Intent(ACTION_START)) when it
        // begins recording for this correlation to fire.
        audioCorrelationReceiver = object : BroadcastReceiver() {
            override fun onReceive(ctx: Context, intent: Intent) {
                val captureTime = sharedPrefs.getLong(KEY_SCREENSHOT_CAPTURE_TIME, 0L)
                val elapsed = System.currentTimeMillis() - captureTime
                if (elapsed in 0..AUDIO_CORRELATION_WINDOW_MS && vlJob?.isActive == true) {
                    Log.i(TAG, "Audio recording started within 2-min window — cancelling VL analysis")
                    vlJob?.cancel()
                    vlJob = null
                    sharedPrefs.edit().putBoolean(KEY_VL_PROCESSING, false).apply()
                    updateNotification("Watching for screenshots...")
                }
            }
        }
        registerReceiver(
            audioCorrelationReceiver!!,
            IntentFilter(StealthRecallService.ACTION_START),
            Context.RECEIVER_NOT_EXPORTED
        )
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        startForeground(NOTIF_ID, buildNotification("Watching for screenshots..."))
        registerScreenshotObserver()
        return START_STICKY
    }

    // ── Screenshot detection ─────────────────────────────────────────────────

    private fun registerScreenshotObserver() {
        if (screenshotObserver != null) return
        screenshotObserver = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean, uri: Uri?) {
                uri ?: return
                scope.launch { handleNewImage(uri) }
            }
        }
        contentResolver.registerContentObserver(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI, true, screenshotObserver!!
        )
        Log.i(TAG, "ContentObserver registered on MediaStore.Images")
    }

    private suspend fun handleNewImage(uri: Uri) = withContext(Dispatchers.IO) {
        kotlinx.coroutines.delay(800L)

        val indexingEnabled = applicationContext.dataStore.data.first()[PreferencesKeys.SCREENSHOT_INDEXING_ENABLED] ?: false
        if (!indexingEnabled) return@withContext

        val (itemUri, relativePath, displayName) = resolveScreenshot(uri) ?: return@withContext
        val isScreenshot = relativePath.contains("screenshot", ignoreCase = true) ||
                displayName.lowercase().startsWith("screenshot")
        if (!isScreenshot) return@withContext

        val absolutePath = resolveToFilePath(itemUri) ?: return@withContext
        Log.i(TAG, "Screenshot detected: $absolutePath")

        sharedPrefs.edit()
            .putLong(KEY_LAST_SCREENSHOT_TIME, System.currentTimeMillis())
            .putString(KEY_LAST_SCREENSHOT_PATH, absolutePath)
            .putBoolean(KEY_VL_PROCESSING, true)
            .putLong(KEY_SCREENSHOT_CAPTURE_TIME, System.currentTimeMillis())
            .apply()

        sendBroadcast(Intent(ACTION_SCREENSHOT_DETECTED).apply {
            putExtra(EXTRA_SCREENSHOT_PATH, absolutePath)
            `package` = packageName
        })

        updateNotification("Analyzing screenshot...")
        onScreenshotDetected(absolutePath)
    }

    // ── VL analysis pipeline ─────────────────────────────────────────────────

    private fun onScreenshotDetected(path: String) {
        vlJob?.cancel()
        vlJob = scope.launch {
            try {
                val prefs = applicationContext.dataStore.data.first()
                val lfmPath = prefs[PreferencesKeys.LFM_MODEL_PATH]

                if (lfmPath.isNullOrBlank()) {
                    Log.w(TAG, "LFM model path not set — skipping VL analysis")
                    saveScreenshotContext(path, null)
                    return@launch
                }

                // Step 1: Ask NexusViewModel to unload its chat LLM so we can load the VL model.
                // The engine is a process-wide singleton; two models can't be loaded simultaneously.
                val readyChannel = Channel<Unit>(1)
                val readyReceiver = object : BroadcastReceiver() {
                    override fun onReceive(c: Context, i: Intent) {
                        if (i.action == ACTION_VL_READY) scope.launch { readyChannel.trySend(Unit) }
                    }
                }
                registerReceiver(
                    readyReceiver,
                    IntentFilter(ACTION_VL_READY),
                    RECEIVER_NOT_EXPORTED
                )
                sendBroadcast(Intent(ACTION_FORCE_UNLOAD_FOR_VL).apply { `package` = packageName })
                // Allow up to 4 s for the ViewModel to respond (it might not be alive if app is killed)
                withTimeoutOrNull(4_000L) { readyChannel.receive() }
                runCatching { unregisterReceiver(readyReceiver) }

                // Step 2: Load VL model and analyze the screenshot
                val llm = NexusLLM(applicationContext)
                try {
                    llm.loadModel(lfmPath)
                    val analysis = llm.analyzeImageFromFile(path, VL_PROMPT)
                    llm.unload()
                    saveScreenshotContext(path, buildVlContextJson(analysis))
                } catch (e: Exception) {
                    Log.e(TAG, "VL analysis failed", e)
                    runCatching { llm.unload() }
                    saveScreenshotContext(path, null)
                }
            } finally {
                // Notify ViewModel it can reload its chat model
                sendBroadcast(Intent(ACTION_VL_DONE).apply { `package` = packageName })
                sharedPrefs.edit().putBoolean(KEY_VL_PROCESSING, false).apply()
                updateNotification("Watching for screenshots...")
            }
        }
    }

    private fun buildVlContextJson(analysis: String): String {
        val headline = analysis.lines().firstOrNull { it.isNotBlank() }?.take(80) ?: "Screenshot analyzed"
        val safeAnalysis = analysis.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n").replace("\r", "")
        val safeHeadline = headline.replace("\\", "\\\\").replace("\"", "\\\"")
        return """{"headline":"$safeHeadline","vl_analysis":"$safeAnalysis","category":"screenshot","key_points":[],"people_mentioned":[],"actionable":false,"action_summary":""}"""
    }

    private suspend fun saveScreenshotContext(path: String, contextJson: String?) {
        val title = "Screenshot — " + java.text.SimpleDateFormat("MMM d, HH:mm", java.util.Locale.getDefault())
            .format(java.util.Date())
        NexusDatabase.get(applicationContext).contentItemDao().insert(
            ContentItemEntity(
                sourceUrl = path,
                sourceType = "screenshot",
                title = title,
                extractedText = contextJson ?: "",
                summaryJson = contextJson
            )
        )
        Log.i(TAG, "Screenshot saved to library: $path")
    }

    // ── Double power-press → StealthRecall toggle ────────────────────────────

    /**
     * Read recall state from the SharedPreferences that [RecallTileService] and
     * [StealthRecallService] both write to. This is the single source of truth;
     * it stays correct even after the pipeline finishes and StealthRecallService
     * calls stopSelf().
     */
    private fun isRecallActive(): Boolean =
        getSharedPreferences(RecallTileService.PREFS_NAME, Context.MODE_PRIVATE)
            .getBoolean(RecallTileService.KEY_ACTIVE, false)

    private fun onDoublePowerPress() {
        scope.launch {
            val enabled = applicationContext.dataStore.data
                .first()[PreferencesKeys.NEXUS_VOLUME_TRIGGER_ENABLED] ?: true
            if (!enabled) return@launch

            if (!isRecallActive()) {
                Log.i(TAG, "Double power-press — starting Stealth Recall")
                startForegroundService(
                    Intent(this@ScreenshotObserverService, StealthRecallService::class.java)
                        .apply { action = StealthRecallService.ACTION_START }
                )
            } else {
                Log.i(TAG, "Double power-press — stopping Stealth Recall")
                startService(
                    Intent(this@ScreenshotObserverService, StealthRecallService::class.java)
                        .apply { action = StealthRecallService.ACTION_STOP }
                )
            }
        }
    }

    // ── MediaStore helpers ───────────────────────────────────────────────────

    /**
     * Given a URI from ContentObserver (which may be a specific item URI or the
     * collection root on some OEMs), resolve it to a (itemUri, relativePath, displayName)
     * triple. Falls back to querying the most recently added image.
     */
    private fun resolveScreenshot(uri: Uri): Triple<Uri, String, String>? {
        val projection = arrayOf(
            MediaStore.Images.Media._ID,
            MediaStore.Images.Media.RELATIVE_PATH,
            MediaStore.Images.Media.DISPLAY_NAME
        )

        // Try the specific item URI first
        contentResolver.query(uri, projection, null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) {
                return Triple(
                    uri,
                    cursor.getString(1)?.lowercase() ?: "",
                    cursor.getString(2) ?: ""
                )
            }
        }

        // Fallback: query the most recently added image (handles collection URI case)
        contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            projection, null, null,
            "${MediaStore.Images.Media.DATE_ADDED} DESC"
        )?.use { cursor ->
            if (cursor.moveToFirst()) {
                val id = cursor.getLong(0)
                val itemUri = android.content.ContentUris.withAppendedId(
                    MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id
                )
                return Triple(
                    itemUri,
                    cursor.getString(1)?.lowercase() ?: "",
                    cursor.getString(2) ?: ""
                )
            }
        }
        return null
    }

    /**
     * Resolve a MediaStore content URI to a file path usable by BitmapFactory.
     * Tries the deprecated DATA column first (still works on most devices), then
     * falls back to copying the image bytes to a cache file via ContentResolver.
     */
    private fun resolveToFilePath(uri: Uri): String? {
        // Approach 1: DATA column (fast, zero-copy)
        runCatching {
            contentResolver.query(uri, arrayOf(MediaStore.Images.Media.DATA), null, null, null)
                ?.use { cursor ->
                    if (cursor.moveToFirst()) {
                        val path = cursor.getString(0)
                        if (!path.isNullOrBlank() && File(path).canRead()) return path
                    }
                }
        }

        // Approach 2: copy via ContentResolver InputStream (works on all API 33+ devices)
        return runCatching {
            val cacheFile = File(cacheDir, "screenshot_capture_${System.currentTimeMillis()}.jpg")
            contentResolver.openInputStream(uri)?.use { input ->
                cacheFile.outputStream().use { output -> input.copyTo(output) }
            }
            if (cacheFile.exists() && cacheFile.length() > 0) cacheFile.absolutePath else null
        }.getOrNull()
    }

    // ── Notification helpers ─────────────────────────────────────────────────

    private fun buildNotification(text: String): Notification =
        NotificationCompat.Builder(this, "background_observer")
            .setSmallIcon(android.R.drawable.ic_menu_camera)
            .setContentTitle("NEXUS")
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_MIN)
            .setOngoing(true)
            .setSilent(true)
            .build()

    private fun updateNotification(text: String) {
        getSystemService(android.app.NotificationManager::class.java)
            .notify(NOTIF_ID, buildNotification(text))
    }

    override fun onDestroy() {
        super.onDestroy()
        screenshotObserver?.let { contentResolver.unregisterContentObserver(it) }
        screenshotObserver = null
        runCatching { unregisterReceiver(screenStateReceiver) }
        audioCorrelationReceiver?.let { runCatching { unregisterReceiver(it) } }
        audioCorrelationReceiver = null
        vlJob?.cancel()
        scope.cancel()
        Log.i(TAG, "Service destroyed")
    }
}
