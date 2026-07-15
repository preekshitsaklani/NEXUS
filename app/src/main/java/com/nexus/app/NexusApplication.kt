package com.nexus.app

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Intent
import com.chaquo.python.android.AndroidPlatform
import com.chaquo.python.Python

class NexusApplication : Application() {

    override fun onCreate() {
        super.onCreate()
        if (!Python.isStarted()) {
            Python.start(AndroidPlatform(this))
        }
        createNotificationChannels()

        // Start persistent screenshot observer (replaces the old inline ContentObserver)
        startForegroundService(Intent(this, ScreenshotObserverService::class.java))
    }

    private fun createNotificationChannels() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(
                "focus_timer",
                "FlowState Timer",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Shows active FlowState session countdown"
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                com.nexus.app.workers.CalendarReminderWorker.CHANNEL_ID,
                "Calendar Reminders",
                NotificationManager.IMPORTANCE_DEFAULT
            )
        )
        nm.createNotificationChannel(
            NotificationChannel(
                "focus_breaks",
                "FlowState Break Reminders",
                NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "Body and eye break reminders during FlowState sessions" }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                "focus_calls",
                "FlowState Call Alerts",
                NotificationManager.IMPORTANCE_HIGH
            ).apply { description = "Blocked call notifications during FlowState" }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                "stealth_recall",
                "Stealth Recall",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Background voice capture and transcription"
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                "recall_trigger_hint",
                "Recall Trigger Hint",
                NotificationManager.IMPORTANCE_LOW
            ).apply {
                description = "Reminds you how to trigger Stealth Recall"
                setShowBadge(false)
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                "mic_permission",
                "Microphone Permission",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Alerts when microphone permission is missing"
            }
        )
        nm.createNotificationChannel(
            NotificationChannel(
                "background_observer",
                "Background Observer",
                NotificationManager.IMPORTANCE_MIN
            ).apply {
                description = "Persistent screenshot watcher — barely visible"
                setShowBadge(false)
            }
        )
    }
}
