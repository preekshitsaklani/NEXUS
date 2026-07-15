package com.nexus.app.workers

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.chaquo.python.Python
import com.nexus.app.data.db.ContentItemEntity
import com.nexus.app.data.db.NexusDatabase
import com.nexus.app.data.prefs.PreferencesKeys
import com.nexus.app.data.prefs.dataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class GmailSyncWorker(
    private val context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        val prefs = context.dataStore.data.first()
        val email    = prefs[PreferencesKeys.GMAIL_EMAIL] ?: return Result.failure()
        val password = prefs[PreferencesKeys.GMAIL_APP_PASSWORD] ?: return Result.failure()
        val label    = prefs[PreferencesKeys.GMAIL_LABEL] ?: "INBOX"

        if (email.isBlank() || password.isBlank()) return Result.failure()

        return withContext(Dispatchers.IO) {
            try {
                val py = Python.getInstance()
                val extractor = py.getModule("extraction.gmail_extractor")
                val jsonString = extractor.callAttr(
                    "fetch_newsletters_as_json",
                    "imap.gmail.com", "993", email, password, label, "15"
                ).toString()

                val dao = NexusDatabase.get(context).contentItemDao()
                val jsonArray = org.json.JSONArray(jsonString)

                for (i in 0 until jsonArray.length()) {
                    val item = jsonArray.getJSONObject(i)
                    if (!item.optBoolean("success", false)) continue

                    val uid    = item.optString("uid", "")
                    val text   = item.optString("text", "")
                    val title  = item.optString("title", "")
                    val sender = item.optString("sender", "")
                    val date   = item.optString("date", "")

                    if (uid.isBlank() || text.isBlank()) continue
                    if (dao.getBySourceUrl(uid) != null) continue

                    dao.insert(
                        ContentItemEntity(
                            sourceUrl = uid,
                            sourceType = "email",
                            title = title.ifBlank { "Newsletter from $sender" },
                            extractedText = buildString {
                                if (sender.isNotBlank()) appendLine("From: $sender")
                                if (date.isNotBlank())   appendLine("Date: $date")
                                appendLine()
                                append(text)
                            }
                        )
                    )
                }

                Result.success()
            } catch (e: Exception) {
                if (runAttemptCount < 2) Result.retry() else Result.failure()
            }
        }
    }
}
