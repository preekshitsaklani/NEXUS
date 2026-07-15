package com.nexus.app

import android.Manifest
import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.media.AudioFormat
import android.media.AudioRecord
import android.media.MediaRecorder
import android.net.Uri
import android.os.IBinder
import android.provider.Settings
import android.util.Log
import androidx.core.app.NotificationCompat
import com.nexus.app.ai.NexusLLM
import com.nexus.app.ai.WhisperOnnx
import com.nexus.app.data.db.NexusDatabase
import com.nexus.app.data.db.ContentItemEntity
import com.nexus.app.data.db.VoiceRecallEntity
import com.nexus.app.data.prefs.PreferencesKeys
import com.nexus.app.data.prefs.dataStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

/**
 * Stealth Recall Service — Phase 2
 *
 * Triggered by [NexusAccessibilityService] when the user double-presses and
 * holds the Power button.  Runs the sequential model pipeline:
 *
 *   1. Record mic → temp_audio.wav
 *   2. Load Whisper ONNX → transcribe → FREE Whisper
 *   3. Check screenshot timestamp (2-minute rule):
 *      - Within 2 min: Load LLM vision analysis → extract JSON → FREE LLM
 *   4. Store [VoiceRecallEntity] in Room
 *   5. Delete temp_audio.wav, broadcast DONE, stop self
 *
 * The service runs as a foreground service with the "stealth_recall" channel.
 */
class StealthRecallService : Service() {

    companion object {
        private const val TAG = "StealthRecall"
        const val ACTION_START   = "com.nexus.app.STEALTH_RECALL_START"
        const val ACTION_STOP    = "com.nexus.app.STEALTH_RECALL_STOP"
        /** Broadcast sent back to the app when recall is saved. */
        const val ACTION_DONE    = "com.nexus.app.STEALTH_RECALL_DONE"
        const val EXTRA_RECALL_ID = "recall_id"

        /** Fine-grained pipeline step broadcasts picked up by NexusViewModel. */
        const val ACTION_PIPELINE_STEP   = "com.nexus.app.STEALTH_RECALL_STEP"
        const val EXTRA_STEP             = "step"
        const val STEP_HEARING           = "STEP_HEARING"
        const val STEP_WHISPER_DONE      = "STEP_WHISPER_DONE"
        const val STEP_VISION_LOADING    = "STEP_VISION_LOADING"
        const val STEP_VISION_PROCESSING = "STEP_VISION_PROCESSING"
        const val STEP_VISION_DONE       = "STEP_VISION_DONE"
        const val STEP_STORING           = "STEP_STORING"

        private const val NOTIF_ID  = 2001
        private const val SAMPLE_RATE = 16_000
        /** Maximum recording duration for a single recall capture. */
        private const val MAX_RECORD_MS = 30_000L
        /** Screenshot must be within 2 minutes of capture to trigger vision analysis. */
        private const val SCREENSHOT_WINDOW_MS = 2 * 60 * 1_000L
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private var recorder: AudioRecord? = null
    private var recordingJob: Job? = null
    @Volatile private var stopRecording = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_STOP -> {
                stopRecording = true
                setRecallActive(false)
                try {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                } catch (e: Exception) {
                    Log.w(TAG, "stopForeground failed (service may not be in foreground)", e)
                }
                stopSelf()
                return START_NOT_STICKY
            }
            ACTION_START -> {
                setRecallActive(true)
                sendBroadcast(Intent(ACTION_START).apply { `package` = packageName })
                startForeground(NOTIF_ID, buildNotification("Listening..."))
                scope.launch { runPipeline() }
            }
            else -> {
                // Null intent (system restart) or unknown action -- stop immediately
                Log.w(TAG, "Unexpected intent action: ${intent?.action} — stopping")
                stopSelf()
                return START_NOT_STICKY
            }
        }
        return START_NOT_STICKY
    }

    private fun setRecallActive(active: Boolean) {
        getSharedPreferences(RecallTileService.PREFS_NAME, MODE_PRIVATE)
            .edit()
            .putBoolean(RecallTileService.KEY_ACTIVE, active)
            .apply()
    }

    private suspend fun runPipeline() {
        // Guard: mic permission must be granted; services cannot show permission dialogs
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            Log.w(TAG, "RECORD_AUDIO permission not granted — aborting recall")
            showMicPermissionNotification()
            setRecallActive(false)
            stopSelf(); return
        }

        val db       = NexusDatabase.get(applicationContext)
        val recallDao = db.voiceRecallDao()
        val prefs    = applicationContext.dataStore

        // ── Step 1: Record mic to temp WAV ───────────────────────────────────
        emitStep(STEP_HEARING)
        updateNotification("Recording voice note...")
        val tempFile = File(getExternalFilesDir(null), "temp_audio.wav")
        val recorded = recordToWav(tempFile)
        if (!recorded) {
            stopSelf(); return
        }

        // temp_audio.wav is deleted in the finally block AFTER all processing completes
        try {
            // ── Step 2: Load Whisper ONNX → transcribe → free ────────────────────
            updateNotification("Transcribing (Whisper)...")
            val prefsData  = prefs.data.first()
            val whisperPath = prefsData[PreferencesKeys.WHISPER_MODEL_PATH]
            var transcription = ""

            if (whisperPath.isNullOrBlank()) {
                Log.w(TAG, "Whisper model path not set — skipping transcription")
                transcription = "[Whisper model not configured]"
            } else {
                transcription = withContext(Dispatchers.IO) {
                    val whisper = WhisperOnnx(whisperPath)
                    try {
                        whisper.load()
                        val pcm = readWavPcm(tempFile)
                        val result = whisper.transcribe(pcm)
                        Log.i(TAG, "Whisper transcript: $result")
                        result
                    } catch (e: Exception) {
                        Log.e(TAG, "Whisper transcription failed", e)
                        "[transcription error: ${e.message}]"
                    } finally {
                        whisper.release()
                    }
                }
            }
            emitStep(STEP_WHISPER_DONE)

            // ── Step 3: 2-minute rule — check for recent screenshot ──────────────
            val (screenshotPath, screenshotContextJson) = analyzeRecentScreenshot(prefsData)

            // ── Step 4: Save to Room ─────────────────────────────────────────────
            emitStep(STEP_STORING)
            updateNotification("Saving recall...")
            if (screenshotPath != null && screenshotContextJson != null) {
                // Within correlation window: merge VL + ASR into a single library entry
                val title = "Screenshot + Voice — " + java.text.SimpleDateFormat(
                    "MMM d, HH:mm", java.util.Locale.getDefault()
                ).format(java.util.Date())
                val mergedJson = buildMergedJson(transcription, screenshotContextJson)
                withContext(Dispatchers.IO) {
                    db.contentItemDao().insert(
                        ContentItemEntity(
                            sourceUrl = screenshotPath,
                            sourceType = "screenshot",
                            title = title,
                            extractedText = transcription,
                            summaryJson = mergedJson
                        )
                    )
                }
                Log.i(TAG, "Merged screenshot+voice saved to library")
            } else {
                // Audio only — save as standalone voice recall
                val entity = VoiceRecallEntity(
                    transcription = transcription,
                    screenshotPath = screenshotPath,
                    screenshotContextJson = screenshotContextJson,
                )
                val rowId = withContext(Dispatchers.IO) { recallDao.insert(entity) }
                Log.i(TAG, "Voice-only recall saved: id=$rowId")
            }

            // ── Step 5: Notify ────────────────────────────────────────────────────
            sendBroadcast(Intent(ACTION_DONE).apply {
                putExtra(EXTRA_RECALL_ID, -1L)
                `package` = packageName
            })
        } finally {
            // Always delete temp WAV after all processing, even on exception
            tempFile.delete()
        }

        setRecallActive(false)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    private fun emitStep(step: String) {
        sendBroadcast(Intent(ACTION_PIPELINE_STEP).apply {
            putExtra(EXTRA_STEP, step)
            `package` = packageName
        })
    }

    private suspend fun recordToWav(outFile: File): Boolean = withContext(Dispatchers.IO) {
        val bufSize = AudioRecord.getMinBufferSize(
            SAMPLE_RATE, AudioFormat.CHANNEL_IN_MONO, AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)

        val rec = AudioRecord(
            MediaRecorder.AudioSource.MIC,
            SAMPLE_RATE,
            AudioFormat.CHANNEL_IN_MONO,
            AudioFormat.ENCODING_PCM_16BIT,
            bufSize
        )
        if (rec.state != AudioRecord.STATE_INITIALIZED) {
            Log.e(TAG, "AudioRecord failed to initialize")
            rec.release()
            return@withContext false
        }

        recorder = rec
        val pcm     = ByteArrayOutputStream()
        val deadline = System.currentTimeMillis() + MAX_RECORD_MS
        stopRecording = false
        rec.startRecording()
        val buf = ByteArray(bufSize)
        while (System.currentTimeMillis() < deadline && !stopRecording) {
            val n = rec.read(buf, 0, bufSize)
            if (n > 0) pcm.write(buf, 0, n)
        }
        rec.stop()
        rec.release()
        recorder = null

        writeWav(outFile, pcm.toByteArray(), SAMPLE_RATE)
        outFile.exists() && outFile.length() > 44
    }

    /**
     * Check [ScreenshotObserverService]'s SharedPreferences for a recent screenshot
     * within the 2-minute window.  If the observer already processed VL analysis,
     * reuse the stored result from Room instead of loading the model again.
     * If VL is still running, poll until it completes (max ~30 s).
     *
     * Falls back to a standalone LLM vision pass when no observer data is available.
     */
    private suspend fun analyzeRecentScreenshot(
        prefsData: androidx.datastore.preferences.core.Preferences
    ): Pair<String?, String?> = withContext(Dispatchers.IO) {
        val observerPrefs = getSharedPreferences(
            ScreenshotObserverService.PREFS_NAME, Context.MODE_PRIVATE
        )
        val lastTime = observerPrefs.getLong(ScreenshotObserverService.KEY_LAST_SCREENSHOT_TIME, 0L)
        val lastPath = observerPrefs.getString(ScreenshotObserverService.KEY_LAST_SCREENSHOT_PATH, null)

        val now = System.currentTimeMillis()
        val withinWindow = lastPath != null && (now - lastTime) < SCREENSHOT_WINDOW_MS

        if (!withinWindow) {
            Log.i(TAG, "No screenshot within 2-minute window — standalone audio recall")
            return@withContext Pair(null, null)
        }

        Log.i(TAG, "Screenshot within window: $lastPath")
        emitStep(STEP_VISION_LOADING)
        updateNotification("Waiting for screenshot analysis...")

        // Wait for ScreenshotObserverService VL processing to finish (polls every 500ms, max 30s)
        var waited = 0L
        while (observerPrefs.getBoolean(ScreenshotObserverService.KEY_VL_PROCESSING, false)
            && waited < 30_000L
        ) {
            delay(500L)
            waited += 500L
        }

        emitStep(STEP_VISION_PROCESSING)

        // Retrieve the context from Room — observer saves to contentItemDao, not voiceRecallDao
        val db = NexusDatabase.get(applicationContext)
        val existingItem = db.contentItemDao().getBySourceUrl(lastPath!!)

        if (existingItem != null && !existingItem.summaryJson.isNullOrBlank()) {
            Log.i(TAG, "Reusing observer VL context for: $lastPath")
            emitStep(STEP_VISION_DONE)
            return@withContext Pair(lastPath, existingItem.summaryJson)
        }

        // Fallback: observer didn't save context yet (e.g. VL was cancelled), run VL ourselves
        Log.i(TAG, "Observer context not found — running VL analysis directly")
        val lfmPath = prefsData[PreferencesKeys.LFM_MODEL_PATH]
        val contextJson = if (!lfmPath.isNullOrBlank()) {
            val result = runVisionAnalysis(lfmPath, lastPath)
            emitStep(STEP_VISION_DONE)
            result
        } else {
            Log.w(TAG, "LFM model path not set, using placeholder context")
            emitStep(STEP_VISION_DONE)
            """{"headline":"Screenshot captured","category":"other","key_points":[],"people_mentioned":[],"actionable":false,"action_summary":""}"""
        }

        Pair(lastPath, contextJson)
    }

    /**
     * Load the LFM2.5 GGUF, analyze the screenshot at [imagePath], return JSON
     * context, then free the model from RAM before returning.
     */
    private suspend fun runVisionAnalysis(modelPath: String, imagePath: String): String {
        val llm = NexusLLM(applicationContext)
        return try {
            llm.loadModel(modelPath)
            llm.generateScreenshotContext("screenshot at: $imagePath")
        } catch (e: Exception) {
            Log.e(TAG, "Vision analysis failed", e)
            """{"headline":"Analysis failed","category":"other","key_points":[],"error":"${e.message}"}"""
        } finally {
            llm.unload()
        }
    }

    private fun buildMergedJson(transcription: String, vlContextJson: String): String {
        val safeTranscription = transcription.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")
        return """{"voice_transcription":"$safeTranscription","screenshot_analysis":$vlContextJson,"correlation":"audio_within_2min_of_screenshot"}"""
    }

    private fun readWavPcm(wavFile: File): ShortArray {
        // Skip the 44-byte WAV header and read raw PCM16
        val bytes = wavFile.readBytes()
        if (bytes.size <= 44) return ShortArray(0)
        val pcmBytes = bytes.copyOfRange(44, bytes.size)
        val shorts   = ShortArray(pcmBytes.size / 2)
        ByteBuffer.wrap(pcmBytes).order(ByteOrder.LITTLE_ENDIAN).asShortBuffer().get(shorts)
        return shorts
    }

    private fun writeWav(file: File, pcm: ByteArray, sampleRate: Int) {
        val byteRate = sampleRate * 2
        FileOutputStream(file).use { fos ->
            val h = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN).apply {
                put("RIFF".toByteArray()); putInt(36 + pcm.size)
                put("WAVE".toByteArray()); put("fmt ".toByteArray())
                putInt(16); putShort(1); putShort(1)
                putInt(sampleRate); putInt(byteRate)
                putShort(2); putShort(16)
                put("data".toByteArray()); putInt(pcm.size)
            }
            fos.write(h.array()); fos.write(pcm)
        }
    }

    /** Tappable notification directing the user to grant microphone permission in Settings. */
    private fun showMicPermissionNotification() {
        val settingsIntent = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS).apply {
            data = Uri.fromParts("package", packageName, null)
            flags = Intent.FLAG_ACTIVITY_NEW_TASK
        }
        val pi = PendingIntent.getActivity(
            this, 0, settingsIntent,
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val notif = NotificationCompat.Builder(this, "mic_permission")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("Microphone permission needed")
            .setContentText("NEXUS needs mic access for Stealth Recall. Tap to open settings.")
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setContentIntent(pi)
            .setAutoCancel(true)
            .build()
        getSystemService(android.app.NotificationManager::class.java).notify(2003, notif)
    }

    private fun buildNotification(text: String): Notification =
        NotificationCompat.Builder(this, "stealth_recall")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setContentTitle("NEXUS — Recall")
            .setContentText(text)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .build()

    private fun updateNotification(text: String) {
        val nm = getSystemService(android.app.NotificationManager::class.java)
        nm.notify(NOTIF_ID, buildNotification(text))
    }

    override fun onDestroy() {
        super.onDestroy()
        stopRecording = true
        setRecallActive(false)
        runCatching { recorder?.stop() }
        recorder?.release(); recorder = null
        recordingJob?.cancel()
        scope.cancel()
    }
}
