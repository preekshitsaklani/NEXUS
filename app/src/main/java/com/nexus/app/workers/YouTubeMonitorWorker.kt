package com.nexus.app.workers

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import com.chaquo.python.Python
import com.nexus.app.ai.NexusLLM
import com.nexus.app.data.db.ContentItemEntity
import com.nexus.app.data.db.NexusDatabase
import com.nexus.app.data.prefs.PreferencesKeys
import com.nexus.app.data.prefs.dataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class YouTubeMonitorWorker(
    private val context: Context,
    workerParams: WorkerParameters
) : CoroutineWorker(context, workerParams) {

    companion object {
        private const val TAG = "YTMonitorWorker"
    }

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val prefs = context.dataStore.data.first()
        if (prefs[PreferencesKeys.YT_MONITOR_ENABLED] != true) return@withContext Result.success()

        val db         = NexusDatabase.get(context)
        val channelDao = db.subscribedChannelDao()
        val contentDao = db.contentItemDao()
        val channels   = channelDao.getAll().first()

        if (channels.isEmpty()) return@withContext Result.success()

        val py      = Python.getInstance()
        val monitor = py.getModule("aggregation.yt_channel_monitor")
        val router  = py.getModule("extraction.content_router")

        data class PendingVideo(
            val channelId: String,
            val videoId: String,
            val title: String,
            val url: String,
            val extractedText: String
        )

        val pending = mutableListOf<PendingVideo>()

        // ── Fetch new videos from RSS + extract transcripts ───────
        for (channel in channels) {
            try {
                val jsonStr = monitor.callAttr(
                    "fetch_new_videos_json",
                    channel.channelId,
                    channel.lastSeenVideoId ?: ""
                ).toString()
                val arr = org.json.JSONArray(jsonStr)

                for (i in 0 until arr.length()) {
                    val entry   = arr.getJSONObject(i)
                    val videoId = entry.optString("video_id", "")
                    val title   = entry.optString("title", "")
                    val url     = entry.optString("url", "")

                    if (videoId.isBlank() || url.isBlank()) continue
                    if (contentDao.getBySourceUrl(url) != null) continue

                    val extractJson = try {
                        router.callAttr("extract_as_json", url).toString()
                    } catch (e: Exception) {
                        Log.w(TAG, "Extraction failed for $url: ${e.message}")
                        continue
                    }

                    val extractObj = org.json.JSONObject(extractJson)
                    if (!extractObj.optBoolean("success", false)) continue
                    val text = extractObj.optString("text", "")
                    if (text.length < 100) continue

                    pending.add(PendingVideo(channel.channelId, videoId, title, url, text))
                }

            } catch (e: Exception) {
                Log.w(TAG, "RSS fetch failed for ${channel.channelId}: ${e.message}")
            }
        }

        if (pending.isEmpty()) {
            Log.i(TAG, "No new videos found.")
            return@withContext Result.success()
        }

        // ── Self-load model if needed ─────────────────────────────
        val llm = NexusLLM(context)
        val modelLoaded = try {
            if (!llm.isReady) {
                val modelsDir = java.io.File(context.getExternalFilesDir(null), "models")
                val modelFile = modelsDir.listFiles()
                    ?.filter { it.name.endsWith(".gguf") && it.length() > 1_000_000 }
                    ?.maxByOrNull { it.length() }

                if (modelFile != null) {
                    llm.loadModel(modelFile.absolutePath)
                    true
                } else {
                    Log.w(TAG, "No model file found — saving transcripts without summaries")
                    false
                }
            } else true
        } catch (e: Exception) {
            Log.w(TAG, "Model load failed: ${e.message}")
            false
        }

        // ── Generate summaries + insert to Library ────────────────
        val newestPerChannel = mutableMapOf<String, String>()

        for (video in pending) {
            try {
                val summaryJson = if (modelLoaded) {
                    try { llm.generateSummary(video.extractedText) } catch (e: Exception) { null }
                } else null

                contentDao.insert(
                    ContentItemEntity(
                        sourceUrl     = video.url,
                        sourceType    = "youtube_subscription",
                        title         = video.title,
                        extractedText = video.extractedText.take(50_000),
                        summaryJson   = summaryJson
                    )
                )

                if (!newestPerChannel.containsKey(video.channelId)) {
                    newestPerChannel[video.channelId] = video.videoId
                }

            } catch (e: Exception) {
                Log.w(TAG, "Insert failed for ${video.videoId}: ${e.message}")
            }
        }

        // ── Update lastSeenVideoId ────────────────────────────────
        for ((channelId, videoId) in newestPerChannel) {
            channelDao.updateLastSeen(channelId, videoId)
        }

        llm.destroy()
        Log.i(TAG, "Monitor complete — processed ${pending.size} new video(s).")
        Result.success()
    }
}
