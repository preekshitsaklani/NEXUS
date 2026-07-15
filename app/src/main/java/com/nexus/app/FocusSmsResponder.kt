package com.nexus.app

import android.content.Context
import android.telephony.SmsManager
import android.util.Log

/**
 * Sends the Focus-Mode auto-reply SMS on behalf of the user.
 *
 * When the user is in a focus session, this responder texts the caller a short
 * explanation and invites them to reply with anything important.
 *
 * [send] returns `false` rather than throwing on any failure (blank number,
 * missing SMS capability, permission denied, etc.) so callers — typically
 * background services and receivers — can proceed without wrapping every call
 * in their own try/catch.
 */
object FocusSmsResponder {

    private const val TAG = "FocusSmsResponder"

    /** Returns the exact auto-reply message sent to callers during a focus session. */
    fun buildAutoReply(): String =
        "Hi, I'm the AI assistant of the person you just called. They're in a " +
            "focus session right now and will get back to you once it's done. " +
            "If it's important, reply to this message with what you need and " +
            "I'll pass it along."

    /**
     * Sends [message] to [number] via SMS.
     *
     * @return `true` if the send was dispatched, `false` if [number] is blank or
     *   any exception occurred. Never throws.
     */
    fun send(
        context: Context,
        number: String,
        message: String = buildAutoReply(),
    ): Boolean {
        if (number.isBlank()) return false
        return try {
            val smsManager = context.getSystemService(SmsManager::class.java)
            val parts = smsManager.divideMessage(message)
            if (parts.size > 1) {
                smsManager.sendMultipartTextMessage(number, null, parts, null, null)
            } else {
                smsManager.sendTextMessage(number, null, message, null, null)
            }
            true
        } catch (e: Exception) {
            Log.e(TAG, "Failed to send focus-mode auto-reply to $number", e)
            false
        }
    }
}
