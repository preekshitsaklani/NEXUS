package com.nexus.app

import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.IBinder
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Foreground service that runs the focus timer countdown independently of
 * the app process. Survives app removal from recents via START_STICKY.
 *
 * Broadcasts ACTION_TICK every second so the ViewModel can update the UI.
 * Break reminders (body every 45 min, eye every 15 min in computer mode)
 * are posted directly from this service.
 */
class FocusTimerService : Service() {

    companion object {
        const val ACTION_START  = "com.nexus.app.FOCUS_START"
        const val ACTION_PAUSE  = "com.nexus.app.FOCUS_PAUSE"
        const val ACTION_RESUME = "com.nexus.app.FOCUS_RESUME"
        const val ACTION_STOP   = "com.nexus.app.FOCUS_STOP"
        const val ACTION_TICK   = "com.nexus.app.FOCUS_TICK"

        const val EXTRA_REMAINING    = "remaining"
        const val EXTRA_TOTAL        = "total"
        const val EXTRA_STATE        = "state"
        const val EXTRA_COMPUTER_MODE = "computer_mode"

        private const val TAG = "FocusTimerService"
        private const val FOCUS_CHANNEL_ID   = "focus_timer"
        private const val BREAK_CHANNEL_ID   = "focus_breaks"
        private const val FOCUS_NOTIF_ID     = 1001
        private const val BREAK_NOTIF_BODY_ID = 1002
        private const val BREAK_NOTIF_EYE_ID  = 1003

        private const val BODY_BREAK_INTERVAL = 45 * 60
        private const val EYE_BREAK_INTERVAL  = 15 * 60
    }

    private var timerJob: Job? = null
    private var remainingSeconds = 0
    private var totalSeconds = 0
    private var isPaused = false
    private var computerMode = false
    private var secondsSinceBodyBreak = 0
    private var secondsSinceEyeBreak = 0
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                totalSeconds = intent.getIntExtra(EXTRA_TOTAL, 25 * 60)
                remainingSeconds = totalSeconds
                computerMode = intent.getBooleanExtra(EXTRA_COMPUTER_MODE, false)
                isPaused = false
                secondsSinceBodyBreak = 0
                secondsSinceEyeBreak = 0
                startForeground(FOCUS_NOTIF_ID, buildTimerNotification())
                startCountdown()
                broadcastTick("RUNNING")
            }
            ACTION_PAUSE -> {
                isPaused = true
                updateNotification()
                broadcastTick("PAUSED")
            }
            ACTION_RESUME -> {
                isPaused = false
                updateNotification()
                broadcastTick("RUNNING")
            }
            ACTION_STOP -> {
                stopCountdown()
                clearFocusCallState()
                broadcastTick("STOPPED")
                stopForeground(STOP_FOREGROUND_REMOVE)
                stopSelf()
            }
        }
        return START_STICKY
    }

    private fun startCountdown() {
        timerJob?.cancel()
        timerJob = scope.launch {
            while (remainingSeconds > 0) {
                delay(1000L)
                if (!isPaused) {
                    remainingSeconds--
                    secondsSinceBodyBreak++
                    if (computerMode) secondsSinceEyeBreak++

                    if (secondsSinceBodyBreak >= BODY_BREAK_INTERVAL) {
                        secondsSinceBodyBreak = 0
                        postBreakNotification(isEye = false)
                    }
                    if (computerMode && secondsSinceEyeBreak >= EYE_BREAK_INTERVAL) {
                        secondsSinceEyeBreak = 0
                        postBreakNotification(isEye = true)
                    }

                    broadcastTick("RUNNING")
                    if (remainingSeconds % 60 == 0 || remainingSeconds <= 10) {
                        updateNotification()
                    }
                }
            }
            // Timer finished
            clearFocusCallState()
            broadcastTick("FINISHED")
            postFinishedNotification()
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    private fun stopCountdown() {
        timerJob?.cancel()
        timerJob = null
    }

    /**
     * Ends the focus session's call handling no matter how it stopped (app UI,
     * notification Stop button, or natural finish) — this service always runs,
     * whereas the ViewModel dies with the activity. Fires the per-caller debrief
     * (idempotent: stable notification ids dedupe if the ViewModel also fires it)
     * and then clears the screening flags.
     */
    private fun clearFocusCallState() {
        val prefs = getSharedPreferences("focus_mode", Context.MODE_PRIVATE)
        val endedSessionId = prefs.getLong("focus_session_id", 0L)
        Log.i(TAG, "clearFocusCallState: endedSessionId=$endedSessionId -> running debrief")
        if (endedSessionId > 0L) {
            val app = applicationContext
            scope.launch(Dispatchers.IO) {
                runCatching { FocusCallDebrief.run(app, endedSessionId) }
                    .onFailure { Log.e(TAG, "Focus call debrief failed", it) }
            }
        }
        prefs.edit().apply {
            putBoolean("active", false)
            putLong("focus_session_id", 0L)
            prefs.all.keys.filter {
                it.startsWith("last_call_") || it.startsWith("pending_")
            }.forEach { remove(it) }
        }.apply()
    }

    private fun broadcastTick(state: String) {
        val intent = Intent(ACTION_TICK).apply {
            setPackage(packageName)
            putExtra(EXTRA_REMAINING, remainingSeconds)
            putExtra(EXTRA_TOTAL, totalSeconds)
            putExtra(EXTRA_STATE, state)
        }
        sendBroadcast(intent)
    }

    private fun buildTimerNotification(): android.app.Notification {
        val mins = remainingSeconds / 60
        val secs = remainingSeconds % 60
        val timeText = "FlowState: %02d:%02d remaining".format(mins, secs)

        val openIntent = packageManager.getLaunchIntentForPackage(packageName)?.apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP
        }
        val openPending = PendingIntent.getActivity(
            this, 0, openIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val builder = NotificationCompat.Builder(this, FOCUS_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("FlowState Session Active")
            .setContentText(timeText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(timeText))
            .setContentIntent(openPending)
            .setPriority(NotificationCompat.PRIORITY_LOW)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)

        // Pause / Resume action
        if (isPaused) {
            val resumeIntent = Intent(this, FocusTimerService::class.java).apply {
                action = ACTION_RESUME
            }
            val resumePending = PendingIntent.getService(
                this, 1, resumeIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                android.R.drawable.ic_media_play, "Resume", resumePending
            )
        } else {
            val pauseIntent = Intent(this, FocusTimerService::class.java).apply {
                action = ACTION_PAUSE
            }
            val pausePending = PendingIntent.getService(
                this, 1, pauseIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
            builder.addAction(
                android.R.drawable.ic_media_pause, "Pause", pausePending
            )
        }

        // Stop action
        val stopIntent = Intent(this, FocusTimerService::class.java).apply {
            action = ACTION_STOP
        }
        val stopPending = PendingIntent.getService(
            this, 2, stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )
        builder.addAction(
            android.R.drawable.ic_delete, "Stop", stopPending
        )

        return builder.build()
    }

    private fun updateNotification() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.notify(FOCUS_NOTIF_ID, buildTimerNotification())
    }

    private fun postFinishedNotification() {
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) return
        val nm = getSystemService(NotificationManager::class.java)
        val notif = NotificationCompat.Builder(this, FOCUS_CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle("Session complete!")
            .setContentText("Great work. Check your debrief in NEXUS.")
            .setPriority(NotificationCompat.PRIORITY_DEFAULT)
            .setCategory(NotificationCompat.CATEGORY_ALARM)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setAutoCancel(true)
            .build()
        nm.notify(FOCUS_NOTIF_ID, notif)
    }

    private fun postBreakNotification(isEye: Boolean) {
        if (ContextCompat.checkSelfPermission(this, android.Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED) return
        val nm = getSystemService(NotificationManager::class.java)
        val notif = if (isEye) {
            NotificationCompat.Builder(this, BREAK_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Posture & Eye Check - 1 min")
                .setContentText("Sit straight, push your chair back, look 20ft away and blink slowly.")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .build()
        } else {
            NotificationCompat.Builder(this, BREAK_CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Break Time - 5 min")
                .setContentText("Stand up, stretch your body, walk around, drink 250ml of water.")
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setAutoCancel(true)
                .build()
        }
        nm.notify(if (isEye) BREAK_NOTIF_EYE_ID else BREAK_NOTIF_BODY_ID, notif)
    }

    override fun onDestroy() {
        super.onDestroy()
        timerJob?.cancel()
        Log.i(TAG, "FocusTimerService destroyed")
    }
}
