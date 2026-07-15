package com.nexus.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.telephony.SmsMessage
import android.util.Log
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

/**
 * Captures a caller's *plain SMS* reply to the Focus-Mode auto-text and hands it
 * to [FocusReplyStore]. RCS/chat replies never trigger SMS_RECEIVED — those are
 * caught by [FocusMessageListenerService] instead.
 */
class FocusSmsReplyReceiver : BroadcastReceiver() {

    override fun onReceive(context: Context, intent: Intent) {
        Log.i(TAG, "onReceive action=${intent.action}")
        if (intent.action != Telephony.Sms.Intents.SMS_RECEIVED_ACTION) return

        val messages: Array<SmsMessage>? = Telephony.Sms.Intents.getMessagesFromIntent(intent)
        if (messages.isNullOrEmpty()) { Log.w(TAG, "no SMS messages in intent"); return }

        // Multipart messages arrive as several SmsMessage parts; the sender is on
        // the first part and the full text is the concatenation of every part.
        val sender = messages[0].originatingAddress
        val body = messages.joinToString(separator = "") { it.messageBody.orEmpty() }
        Log.i(TAG, "SMS from '$sender' bodyLen=${body.length}")
        if (sender.isNullOrBlank() || body.isBlank()) return
        val from: String = sender

        // A receiver's process may be killed the moment onReceive returns, so keep
        // it alive across the DB work with goAsync() and release it in finally.
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                FocusReplyStore.record(context, from, body)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to record focus-mode SMS reply from $from", e)
            } finally {
                pending.finish()
            }
        }
    }

    private companion object {
        const val TAG = "FocusSmsReplyReceiver"
    }
}
