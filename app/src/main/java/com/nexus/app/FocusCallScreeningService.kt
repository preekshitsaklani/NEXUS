package com.nexus.app

import android.content.Context
import android.provider.ContactsContract
import android.telecom.Call
import android.telecom.CallScreeningService
import com.nexus.app.util.PhoneNumbers

/**
 * Screens incoming calls during Focus Mode.
 *
 * - Priority contacts -> ring through.
 * - Unknown callers (not in the phonebook) -> ring through.
 * - Known non-priority callers:
 *     1st call this session -> silence the ringer and flag the call so
 *       [FocusCallReceiver] texts the caller the focus auto-reply.
 *     Repeat call within 5 min -> ring through (a persistent caller may be
 *       urgent), and do NOT text again.
 *
 * All decisions are synchronous — a screening service has a short response
 * budget, so DB work is deferred to [FocusCallReceiver].
 */
class FocusCallScreeningService : CallScreeningService() {

    override fun onScreenCall(callDetails: Call.Details) {
        val focusPrefs = getSharedPreferences("focus_mode", Context.MODE_PRIVATE)
        if (!focusPrefs.getBoolean("active", false)) {
            respondToCall(callDetails, CallResponse.Builder().build())
            return
        }

        val priorityContacts = focusPrefs.getStringSet("priority_contacts", emptySet()) ?: emptySet()
        val callerNumber = callDetails.handle?.schemeSpecificPart ?: ""

        // Priority contacts and unknown callers -> ring through
        if (isPriorityContact(callerNumber, priorityContacts) || isUnknownCaller(callerNumber)) {
            respondToCall(callDetails, CallResponse.Builder().build())
            return
        }

        // Known non-priority -> repeat detection via SharedPrefs (synchronous)
        val callerDisplay = callDetails.callerDisplayName?.takeIf { it.isNotBlank() }
            ?: resolveContactName(callerNumber) ?: callerNumber
        val lastCallKey = "last_call_${PhoneNumbers.normalized(callerNumber).takeLast(10)}"
        val lastCallTime = focusPrefs.getLong(lastCallKey, 0L)
        val now = System.currentTimeMillis()
        val isRepeatCall = lastCallTime > 0L && (now - lastCallTime) < 300_000L

        focusPrefs.edit().putLong(lastCallKey, now).apply()

        if (isRepeatCall) {
            // Persistent caller -> let it ring through in case it's urgent.
            respondToCall(callDetails, CallResponse.Builder().build())
            return
        }

        // First call this session -> silence and flag for the auto-reply.
        focusPrefs.edit()
            .putString("pending_focus_call_number", callerNumber)
            .putString("pending_focus_call_display", callerDisplay)
            .apply()

        respondToCall(callDetails, CallResponse.Builder().setSilenceCall(true).build())
    }

    private fun isPriorityContact(callerNumber: String, priorityContacts: Set<String>): Boolean =
        priorityContacts.any { saved -> PhoneNumbers.sameNumber(callerNumber, saved) }

    private fun isUnknownCaller(callerNumber: String): Boolean {
        if (PhoneNumbers.normalized(callerNumber).length < 7) return true
        val cursor = contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(ContactsContract.CommonDataKinds.Phone.NUMBER),
            null, null, null
        ) ?: return true
        cursor.use {
            while (it.moveToNext()) {
                val saved = it.getString(0) ?: continue
                if (PhoneNumbers.sameNumber(callerNumber, saved)) return false
            }
        }
        return true
    }

    private fun resolveContactName(number: String): String? {
        if (PhoneNumbers.normalized(number).length < 7) return null
        val cursor = contentResolver.query(
            ContactsContract.CommonDataKinds.Phone.CONTENT_URI,
            arrayOf(
                ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                ContactsContract.CommonDataKinds.Phone.NUMBER
            ),
            null, null, null
        ) ?: return null
        cursor.use {
            while (it.moveToNext()) {
                val name = it.getString(0) ?: continue
                val saved = it.getString(1) ?: continue
                if (PhoneNumbers.sameNumber(number, saved)) return name
            }
        }
        return null
    }
}
