package com.nexus.app

import android.app.Notification
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Captures a caller's reply that arrives over RCS/chat by reading the
 * incoming-message notification the messaging app posts. RCS messages are
 * end-to-end encrypted inside the messaging app and never reach the SMS
 * provider, so reading the notification is the only way a third-party app can
 * see them. Also catches plain SMS as a bonus.
 *
 * Requires the user to grant "Notification access" (a settings toggle) — the
 * DeepWork screen surfaces a banner linking there.
 */
class FocusMessageListenerService : NotificationListenerService() {

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        if (sbn.packageName !in MESSAGING_PACKAGES) return

        val n = sbn.notification ?: return
        // Skip the "N new messages" group summary — the real message is a child.
        if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) return

        val extras = n.extras ?: return
        val title = extras.getCharSequence(Notification.EXTRA_TITLE)?.toString()?.trim().orEmpty()
        val text = (extras.getCharSequence(Notification.EXTRA_TEXT)
            ?: extras.getCharSequence(Notification.EXTRA_BIG_TEXT))?.toString()?.trim().orEmpty()
        if (title.isEmpty() || text.isEmpty()) return

        Log.i(TAG, "msg notif pkg=${sbn.packageName} from='$title' len=${text.length}")
        val app = applicationContext
        CoroutineScope(Dispatchers.IO).launch {
            runCatching { FocusReplyStore.record(app, title, text) }
                .onFailure { Log.e(TAG, "record failed", it) }
        }
    }

    companion object {
        private const val TAG = "FocusMsgListener"

        // Messaging apps whose notifications carry an incoming SMS/RCS message.
        private val MESSAGING_PACKAGES = setOf(
            "com.google.android.apps.messaging", // Google Messages (SMS + RCS)
            "com.android.messaging",             // AOSP Messaging
            "com.samsung.android.messaging",     // Samsung Messages
            "com.nothing.messaging"              // Nothing Messages, if used
        )
    }
}
