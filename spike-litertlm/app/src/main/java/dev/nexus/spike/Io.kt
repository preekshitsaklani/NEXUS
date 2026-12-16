package dev.nexus.spike

import android.content.ContentValues
import android.content.Context
import android.net.Uri
import android.os.Environment
import android.provider.MediaStore
import java.io.File

/** Laptop-free file I/O: import a model through the system picker, export runs.csv to Downloads. No permission needed. */
object Io {
    private const val STEP = 64L * 1024 * 1024 // report progress every 64 MB

    /**
     * Copy a picked document to [dest]. Blocking: call off the UI thread. Writes `<dest>.part` first, so a cut
     * or out-of-space copy never looks like a model. Returns the bytes copied.
     */
    fun importModel(ctx: Context, src: Uri, dest: File, onProgress: (Long) -> Unit): Long {
        val part = File(dest.path + ".part")
        var total = 0L
        try {
            val input = ctx.contentResolver.openInputStream(src) ?: error("cannot open the picked file")
            input.use { i ->
                part.outputStream().use { o ->
                    val buf = ByteArray(1 shl 20); var last = 0L
                    while (true) {
                        val n = i.read(buf); if (n < 0) break
                        o.write(buf, 0, n); total += n
                        if (total - last >= STEP) { last = total; onProgress(total) }
                    }
                }
            }
            dest.delete()
            check(part.renameTo(dest)) { "rename to ${dest.name} failed" }
        } finally {
            part.delete() // no-op after a successful rename
        }
        return total
    }

    /** Copy [src] into the public Downloads folder through MediaStore. Returns the display path. */
    fun exportCsv(ctx: Context, src: File): String {
        val name = "nexus-spike-runs-${System.currentTimeMillis() / 1000}.csv"
        val values = ContentValues().apply {
            put(MediaStore.Downloads.DISPLAY_NAME, name)
            put(MediaStore.Downloads.MIME_TYPE, "text/csv")
            put(MediaStore.Downloads.RELATIVE_PATH, Environment.DIRECTORY_DOWNLOADS)
        }
        val uri = ctx.contentResolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values) ?: error("MediaStore refused the file")
        val out = ctx.contentResolver.openOutputStream(uri) ?: error("cannot write to Downloads")
        out.use { o -> src.inputStream().use { it.copyTo(o) } }
        return "Downloads/$name"
    }
}
