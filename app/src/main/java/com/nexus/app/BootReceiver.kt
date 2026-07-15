package com.nexus.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/**
 * Starts [ScreenshotObserverService] after device reboot so the persistent
 * screenshot watcher resumes without the user needing to open the app.
 */
class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED) {
            context.startForegroundService(
                Intent(context, ScreenshotObserverService::class.java)
            )
        }
    }
}
