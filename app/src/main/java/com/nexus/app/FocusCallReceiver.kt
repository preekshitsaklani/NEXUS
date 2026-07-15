package com.nexus.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.telephony.TelephonyManager
import android.util.Log
import com.nexus.app.data.db.FocusCallLogEntity
import com.nexus.app.data.db.NexusDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Fires on ACTION_PHONE_STATE_CHANGED during Focus Mode. When
 * [FocusCallScreeningService] has silenced a non-priority known caller it leaves
 * `pending_focus_call_*` flags in SharedPrefs; this receiver logs the call and
 * texts the caller the focus-mode auto-reply. The caller's SMS reply (if any) is
 * captured later by [FocusSmsReplyReceiver].
 *
 * The work runs under goAsync() rather than a foreground service — sending an SMS
 * and inserting one row is well within the broadcast dispatch window, and it
 * avoids the background foreground-service-start restrictions.
 */
class FocusCallReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != TelephonyManager.ACTION_PHONE_STATE_CHANGED) return
        val state = intent.getStringExtra(TelephonyManager.EXTRA_STATE) ?: return
        if (state != TelephonyManager.EXTRA_STATE_RINGING) return

        val prefs = context.getSharedPreferences("focus_mode", Context.MODE_PRIVATE)
        if (!prefs.getBoolean("active", false)) return

        val number = prefs.getString("pending_focus_call_number", null) ?: return
        val display = prefs.getString("pending_focus_call_display", null) ?: number
        val sessionId = prefs.getLong("focus_session_id", 0L)

        // Consume the flags so a later state change doesn't double-text.
        prefs.edit()
            .remove("pending_focus_call_number")
            .remove("pending_focus_call_display")
            .remove("pending_repeat_call")
            .remove("pending_urgent_repeat")
            .apply()

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val dao = NexusDatabase.get(context).focusCallLogDao()
                val now = System.currentTimeMillis()
                val existing = dao.getLastCallFrom(number, sessionId)
                if (existing == null) {
                    val id = dao.insert(
                        FocusCallLogEntity(
                            focusSessionId = sessionId,
                            callerNumber = number,
                            callerDisplay = display,
                            callTimestamp = now,
                            voicemailPath = null,
                            transcription = null,
                            summary = null,
                            callCount = 1,
                            lastCallTimestamp = now,
                            processed = false,
                            smsReply = null
                        )
                    )
                    val sent = FocusSmsResponder.send(context, number)
                    Log.i(TAG, "logged call id=$id session=$sessionId num='$number' smsSent=$sent")
                } else {
                    dao.incrementCallCount(existing.id, now)
                    Log.i(TAG, "repeat call from '$number' (id=${existing.id}); not re-texting")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Failed to handle focus call from $number", e)
            } finally {
                pending.finish()
            }
        }
    }

    companion object {
        private const val TAG = "FocusCallReceiver"
    }
}
