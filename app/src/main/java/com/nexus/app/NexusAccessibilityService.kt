package com.nexus.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import android.util.Log
import android.view.KeyEvent
import android.view.accessibility.AccessibilityEvent
import androidx.core.app.NotificationCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import com.nexus.app.data.prefs.PreferencesKeys
import com.nexus.app.data.prefs.dataStore

/**
 * Accessibility Service for Stealth Recall triggers.
 *
 * Provides TWO hardware-button triggers:
 *
 * 1. **Volume Down hold** (800 ms) -- the reliable trigger. Works on all devices.
 *    Hold starts recording; release stops it.
 *
 * 2. **Power button double-press + hold** (best effort). Android 13+ intercepts
 *    KEYCODE_POWER at the system level before it reaches AccessibilityService on
 *    most OEMs, so this may not fire. It costs nothing to try though, and some
 *    devices / custom ROMs do forward the event.
 *
 * Additionally, the persistent notification includes a "Start Recall" action
 * button for one-tap triggering without any hardware keys.
 *
 * The RECOMMENDED primary trigger is the Quick Settings tile (RecallTileService).
 */
class NexusAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "NexusA11y"
        private const val HOLD_THRESHOLD_MS = 800L
        private const val POWER_DOUBLE_TAP_WINDOW_MS = 600L
        private const val HINT_NOTIF_ID = 4001
        private const val CHANNEL_HINT = "recall_trigger_hint"
    }

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)

    // ── Volume Down hold state ───────────────────────────────────────────────
    private var holdJob: Job? = null
    private var recallActive = false

    // ── Power button double-press state ──────────────────────────────────────
    private var lastPowerDownTime = 0L

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() { Log.w(TAG, "Accessibility service interrupted") }

    override fun onServiceConnected() {
        super.onServiceConnected()
        serviceInfo = serviceInfo.also { info ->
            info.flags = info.flags or
                AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
        }
        postHintNotification()
        Log.i(TAG, "NexusAccessibilityService connected — multi-trigger active")
    }

    /**
     * Persistent notification with an action button to start/stop Stealth Recall.
     * Shows all available trigger methods in the content text.
     */
    private fun postHintNotification() {
        try {
            val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
                ?: Intent(this, MainActivity::class.java).apply {
                    flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
                }

            val tapIntent = PendingIntent.getActivity(
                this, 0,
                launchIntent,
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val startRecallIntent = PendingIntent.getService(
                this, 1,
                Intent(this, StealthRecallService::class.java).apply {
                    action = StealthRecallService.ACTION_START
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val stopRecallIntent = PendingIntent.getService(
                this, 2,
                Intent(this, StealthRecallService::class.java).apply {
                    action = StealthRecallService.ACTION_STOP
                },
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )

            val notif = NotificationCompat.Builder(this, CHANNEL_HINT)
                .setSmallIcon(android.R.drawable.ic_btn_speak_now)
                .setContentTitle("NEXUS Recall Ready")
                .setContentText("Tap to start \u00b7 Hold Vol \u2193 0.8s \u00b7 Quick Settings tile")
                .setPriority(NotificationCompat.PRIORITY_LOW)
                .setOngoing(true)
                .setContentIntent(tapIntent)
                .addAction(
                    android.R.drawable.ic_btn_speak_now,
                    "Start Recall",
                    startRecallIntent
                )
                .addAction(
                    android.R.drawable.ic_media_pause,
                    "Stop Recall",
                    stopRecallIntent
                )
                .build()

            getSystemService(NotificationManager::class.java)
                .notify(HINT_NOTIF_ID, notif)
        } catch (e: Exception) {
            Log.e(TAG, "Failed to post hint notification", e)
        }
    }

    override fun onKeyEvent(event: KeyEvent): Boolean {
        return try {
            when (event.keyCode) {
                KeyEvent.KEYCODE_VOLUME_DOWN -> handleVolumeEvent(event)
                KeyEvent.KEYCODE_POWER -> handlePowerEvent(event)
                else -> false
            }
        } catch (e: Exception) {
            Log.e(TAG, "onKeyEvent failed for keyCode=${event.keyCode}", e)
            false
        }
    }

    // ══════════════════════════════════════════════════════════════════════════
    //  Trigger 1: Volume Down hold (reliable on all devices)
    // ══════════════════════════════════════════════════════════════════════════

    private fun handleVolumeEvent(event: KeyEvent): Boolean {
        return when (event.action) {
            KeyEvent.ACTION_DOWN -> handleVolumeDown()
            KeyEvent.ACTION_UP   -> handleVolumeUp()
            else                 -> false
        }
    }

    /**
     * On every ACTION_DOWN for Volume Down:
     *  - If recall is already active, consume the repeat event.
     *  - Otherwise, start the hold timer. Return false so the system adjusts
     *    volume normally until the threshold is hit.
     */
    private fun handleVolumeDown(): Boolean {
        if (recallActive) return true

        if (holdJob == null) {
            holdJob = scope.launch {
                try {
                    val enabled = applicationContext.dataStore.data
                        .first()[PreferencesKeys.NEXUS_VOLUME_TRIGGER_ENABLED] ?: true
                    if (!enabled) { holdJob = null; return@launch }

                    delay(HOLD_THRESHOLD_MS)

                    recallActive = true
                    Log.i(TAG, "Volume Down held ${HOLD_THRESHOLD_MS}ms — starting Stealth Recall")
                    startRecall()
                } catch (e: Exception) {
                    Log.e(TAG, "Volume hold handler failed", e)
                } finally {
                    holdJob = null
                }
            }
        }
        return false
    }

    /**
     * On ACTION_UP: cancel any pending hold job and stop recall if active.
     */
    private fun handleVolumeUp(): Boolean {
        val wasRecording = recallActive

        holdJob?.cancel()
        holdJob = null

        if (wasRecording) {
            recallActive = false
            Log.i(TAG, "Volume Down released — stopping recall")
            stopRecall()
            return true
        }
        return false
    }

    // ══════════════════════════════════════════════════════════════════════════
    //  Trigger 2: Power button double-press toggle (best-effort supplement)
    //
    //  Primary detection lives in ScreenshotObserverService via
    //  SCREEN_OFF → SCREEN_ON gap timing, which works on ALL devices.
    //  This handler is a supplementary path for devices that forward
    //  KEYCODE_POWER to AccessibilityService (some custom ROMs, older
    //  Samsung One UI builds). Most stock Android 13+ OEMs intercept
    //  the key before it reaches us — that's expected and handled.
    //
    //  Behaviour: two ACTION_DOWN events within POWER_DOUBLE_TAP_WINDOW_MS
    //  toggles Stealth Recall on/off.
    // ══════════════════════════════════════════════════════════════════════════

    private fun handlePowerEvent(event: KeyEvent): Boolean {
        try {
            // Only react on ACTION_DOWN; ignore ACTION_UP to avoid double-firing
            if (event.action != KeyEvent.ACTION_DOWN) return false

            val now = System.currentTimeMillis()
            val timeSinceLast = now - lastPowerDownTime
            lastPowerDownTime = now

            // First press — just record timestamp, pass through
            if (timeSinceLast > POWER_DOUBLE_TAP_WINDOW_MS) return false

            // Second press within window — toggle recall
            lastPowerDownTime = 0L  // reset so a third press doesn't re-trigger

            scope.launch {
                try {
                    // NEXUS_VOLUME_TRIGGER_ENABLED gates all hardware triggers (volume hold + power double-press)
                    val enabled = applicationContext.dataStore.data
                        .first()[PreferencesKeys.NEXUS_VOLUME_TRIGGER_ENABLED] ?: true
                    if (!enabled) return@launch

                    if (!isRecallActive()) {
                        Log.i(TAG, "Power double-press — starting Stealth Recall")
                        startRecall()
                    } else {
                        Log.i(TAG, "Power double-press — stopping Stealth Recall")
                        stopRecall()
                    }
                } catch (e: Exception) {
                    Log.e(TAG, "Power double-press handler failed", e)
                }
            }
            return false
        } catch (e: Exception) {
            Log.e(TAG, "handlePowerEvent failed", e)
            return false
        }
    }

    // ══════════════════════════════════════════════════════════════════════════
    //  Start / stop helpers
    // ══════════════════════════════════════════════════════════════════════════

    /** Single source of truth shared with RecallTileService + StealthRecallService. */
    private fun isRecallActive(): Boolean =
        getSharedPreferences(RecallTileService.PREFS_NAME, MODE_PRIVATE)
            .getBoolean(RecallTileService.KEY_ACTIVE, false)

    private fun startRecall() {
        try {
            startForegroundService(
                Intent(this, StealthRecallService::class.java).apply {
                    action = StealthRecallService.ACTION_START
                }
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to start StealthRecallService", e)
        }
    }

    private fun stopRecall() {
        try {
            startService(
                Intent(this, StealthRecallService::class.java).apply {
                    action = StealthRecallService.ACTION_STOP
                }
            )
        } catch (e: Exception) {
            Log.e(TAG, "Failed to stop StealthRecallService", e)
        }
    }

    override fun onDestroy() {
        super.onDestroy()
        runCatching {
            getSystemService(NotificationManager::class.java).cancel(HINT_NOTIF_ID)
        }
        scope.cancel()
    }
}
