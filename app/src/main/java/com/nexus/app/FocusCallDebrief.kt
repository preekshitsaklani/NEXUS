package com.nexus.app

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import com.nexus.app.data.db.NexusDatabase

/**
 * End-of-FlowState-session call report.
 *
 * Non-priority known callers are silenced and auto-texted during the session
 * (see [FocusCallScreeningService] / [FocusCallReceiver]); their SMS replies are
 * captured by [FocusSmsReplyReceiver]. When the session ends this posts one
 * notification per caller summarising who called and what they wanted.
 *
 * The pure text builder [notificationBody] lives here so it can be unit tested.
 */
object FocusCallDebrief {

    private const val TAG = "FocusCallDebrief"
    private const val REPLY_NOTIF_LIMIT = 240

    fun notificationTitle(callerDisplay: String): String =
        "Call during FlowState — $callerDisplay"

    /**
     * The notification body for one screened caller.
     * @param smsReply the caller's SMS reply, or null/blank if they didn't reply.
     * @param callCount how many times they called this session.
     */
    fun notificationBody(smsReply: String?, callCount: Int): String {
        val reply = smsReply?.trim().orEmpty()
        val base = if (reply.isNotEmpty()) {
            val shown =
                if (reply.length > REPLY_NOTIF_LIMIT) reply.take(REPLY_NOTIF_LIMIT) + "…"
                else reply
            "They replied: \"$shown\""
        } else {
            "I texted them that you were busy — no reply yet."
        }
        return if (callCount > 1) "$base (called ${callCount}×)" else base
    }

    /**
     * Posts one notification per caller screened during [sessionId]. Runs after
     * DnD is lifted, so the notifications reach the user.
     */
    suspend fun run(context: Context, sessionId: Long) {
        if (sessionId <= 0L) return
        val dao = NexusDatabase.get(context).focusCallLogDao()
        val calls = try {
            dao.getAllForSession(sessionId)
        } catch (e: Exception) {
            Log.e(TAG, "Debrief query failed for session $sessionId", e)
            return
        }
        Log.i(TAG, "debrief session=$sessionId calls=${calls.size}")
        for (call in calls) {
            Log.i(TAG, "  notify call id=${call.id} '${call.callerDisplay}' hasReply=${call.smsReply != null}")
            postNotification(
                context,
                call.callerDisplay,
                notificationBody(call.smsReply, call.callCount),
                call.id
            )
        }
    }

    private fun postNotification(context: Context, callerDisplay: String, body: String, callId: Long) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) return
        val nm = context.getSystemService(NotificationManager::class.java)
        val notif = NotificationCompat.Builder(context, "focus_calls")
            .setSmallIcon(android.R.drawable.ic_menu_call)
            .setContentTitle(notificationTitle(callerDisplay))
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setAutoCancel(true)
            .build()
        nm.notify("focus_debrief_$callId".hashCode(), notif)
    }
}
