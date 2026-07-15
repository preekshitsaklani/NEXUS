package com.nexus.app.workers

import android.Manifest
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.provider.CalendarContract
import androidx.core.app.NotificationCompat
import androidx.core.content.ContextCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import java.text.SimpleDateFormat
import java.util.*

class CalendarReminderWorker(
    context: Context,
    params: WorkerParameters
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        if (ContextCompat.checkSelfPermission(
                applicationContext, Manifest.permission.READ_CALENDAR
            ) != PackageManager.PERMISSION_GRANTED
        ) return Result.success()

        val now      = System.currentTimeMillis()
        val endOfDay = now + 86_400_000L
        val proj     = arrayOf(CalendarContract.Events.TITLE, CalendarContract.Events.DTSTART)
        val events   = mutableListOf<Pair<String, Long>>()

        applicationContext.contentResolver.query(
            CalendarContract.Events.CONTENT_URI, proj,
            "${CalendarContract.Events.DTSTART} >= ? AND ${CalendarContract.Events.DTSTART} <= ?",
            arrayOf(now.toString(), endOfDay.toString()),
            "${CalendarContract.Events.DTSTART} ASC"
        )?.use { c ->
            while (c.moveToNext()) {
                events += (c.getString(0) ?: "") to c.getLong(1)
            }
        }

        if (events.isNotEmpty()) {
            val df      = SimpleDateFormat("h:mm a", Locale.getDefault())
            val summary = buildString {
                events.forEach { (title, start) -> appendLine("• $title — ${df.format(Date(start))}") }
            }.trim()

            val nm = applicationContext.getSystemService(NotificationManager::class.java)
            val notif = NotificationCompat.Builder(applicationContext, CHANNEL_ID)
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentTitle("Today's schedule — ${events.size} event${if (events.size > 1) "s" else ""}")
                .setStyle(NotificationCompat.BigTextStyle().bigText(summary))
                .setPriority(NotificationCompat.PRIORITY_DEFAULT)
                .setAutoCancel(true)
                .build()
            nm.notify(NOTIF_ID, notif)
        }

        return Result.success()
    }

    companion object {
        const val CHANNEL_ID = "calendar_reminder"
        const val NOTIF_ID   = 1002
    }
}
