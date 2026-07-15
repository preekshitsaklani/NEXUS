package com.nexus.app

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.nexus.app.data.db.NexusDatabase
import com.nexus.app.util.PhoneNumbers

/**
 * Shared logic for capturing a caller's reply to the Focus-Mode auto-text,
 * regardless of transport: plain SMS (via [FocusSmsReplyReceiver]) or an
 * RCS/chat message (via [FocusMessageListenerService], which reads the
 * messaging app's notification because RCS never reaches the SMS provider).
 *
 * A reply is matched to the most recent *unanswered* focus call in the last six
 * hours, so once stored a call is never re-matched — this dedupes naturally when
 * both the SMS receiver and the notification listener see the same message.
 */
object FocusReplyStore {

    private const val TAG = "FocusReplyStore"
    private const val WINDOW_MS = 6L * 60 * 60 * 1000

    /**
     * Records [body] as the reply from [sender] (a phone number or a contact
     * display name). Returns true if it matched an unanswered focus call.
     */
    suspend fun record(context: Context, sender: String, body: String): Boolean {
        val reply = body.trim()
        val from = sender.trim()
        if (from.isEmpty() || reply.isEmpty()) return false

        val dao = NexusDatabase.get(context).focusCallLogDao()
        val candidates = dao.getUnansweredSince(System.currentTimeMillis() - WINDOW_MS)
        val entry = candidates.firstOrNull { matches(from, it.callerNumber, it.callerDisplay) }
        if (entry == null) {
            Log.w(TAG, "no unanswered focus call matches '$from' among " +
                candidates.map { "${it.callerDisplay}/${it.callerNumber}" })
            return false
        }

        dao.updateSmsReply(entry.id, reply)
        Log.i(TAG, "stored reply for call id=${entry.id} (${entry.callerDisplay})")
        postReplyNotification(context, entry.id, entry.callerDisplay, reply)
        return true
    }

    /** A message matches a call if the sender is the same number, or the same contact name. */
    private fun matches(sender: String, callerNumber: String, callerDisplay: String): Boolean =
        PhoneNumbers.sameNumber(sender, callerNumber) ||
            sender.equals(callerDisplay.trim(), ignoreCase = true)

    private fun postReplyNotification(
        context: Context,
        entryId: Long,
        callerDisplay: String,
        replyText: String
    ) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = context.getSystemService(NotificationManager::class.java)
        val notif = NotificationCompat.Builder(context, "focus_calls")
            .setSmallIcon(android.R.drawable.ic_dialog_email)
            .setContentTitle("Reply from $callerDisplay")
            .setContentText(replyText)
            .setStyle(NotificationCompat.BigTextStyle().bigText(replyText))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        nm.notify("focus_reply_$entryId".hashCode(), notif)
    }
}
