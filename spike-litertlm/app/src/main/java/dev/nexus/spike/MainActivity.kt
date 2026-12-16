package dev.nexus.spike

import android.app.Activity
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.os.Bundle
import android.os.Debug
import android.os.PowerManager
import android.os.SystemClock
import android.view.View
import android.view.WindowInsets
import android.view.WindowManager
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Conversation
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.ExperimentalApi
import com.google.ai.edge.litertlm.ExperimentalFlags
import com.google.ai.edge.litertlm.SamplerConfig
import java.io.File
import java.time.Instant
import java.util.concurrent.Executors
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** N-00 throwaway spike: load a LiteRT-LM model, stream a reply, stop it, and log measurements. */
@OptIn(ExperimentalApi::class)
class MainActivity : Activity() {
    // One thread owns the native engine: the library does not promise thread safety.
    private val engineThread = Executors.newSingleThreadExecutor { Thread(it, "litertlm") }.asCoroutineDispatcher()
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main)
    private val startedAt = SystemClock.elapsedRealtime()
    private var engine: Engine? = null
    private var conv: Conversation? = null
    private var job: Job? = null
    @Volatile private var stopAt = 0L // uptime (ms) when Stop was pressed; 0 = not stopped
    private var backend = "GPU"
    private var initS = 0.0
    private var runId = 0
    private lateinit var path: EditText
    private lateinit var ctx: EditText
    private lateinit var prompt: EditText
    private lateinit var out: TextView
    private lateinit var stats: TextView
    private lateinit var scroll: ScrollView
    private val csv by lazy { File(getExternalFilesDir(null), "runs.csv") }
    private companion object { const val PICK_MODEL = 7 }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) // sustained runs must not sleep
        ExperimentalFlags.enableBenchmark = true // makes the engine count tokens itself
        path = EditText(this).apply { setText(File(getExternalFilesDir(null), "model.litertlm").path); textSize = 12f }
        ctx = EditText(this).apply { setText("4096"); hint = "context"; inputType = 2; textSize = 12f }
        prompt = EditText(this).apply { setText("Explain what a lighthouse does in two sentences."); textSize = 14f }
        stats = TextView(this).apply { textSize = 12f; setTextIsSelectable(true) }
        out = TextView(this).apply { textSize = 14f; setTextIsSelectable(true) }
        scroll = ScrollView(this).apply { addView(out) }
        val backendBtn = button("GPU") { backend = listOf("GPU", "CPU", "NPU")[(listOf("GPU", "CPU", "NPU").indexOf(backend) + 1) % 3]; (it as Button).text = backend }
        val row0 = LinearLayout(this).apply { addView(button("Pick model") { pickModel() }); addView(button("Export CSV") { exportCsv() }) }
        val row1 = LinearLayout(this).apply { addView(backendBtn); addView(ctx, LinearLayout.LayoutParams(0, -2, 1f)); addView(button("Load") { load() }) }
        val row2 = LinearLayout(this).apply {
            addView(button("Send") { job = scope.launch { runOnce("manual", 1, prompt.text.toString()) } })
            addView(button("Stop") { stopAt = SystemClock.elapsedRealtime(); conv?.cancelProcess() })
            addView(button("10x3") { job = scope.launch { bench() } })
            addView(button("15 min") { job = scope.launch { sustain() } })
        }
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        listOf(row0, path, row1, prompt, row2, stats).forEach { root.addView(it) }
        root.addView(scroll, LinearLayout.LayoutParams(-1, 0, 1f))
        root.setOnApplyWindowInsetsListener { v, w -> // targetSdk 36 is edge-to-edge: keep clear of the bars
            val i = w.getInsets(WindowInsets.Type.systemBars()); v.setPadding(i.left + 24, i.top + 24, i.right + 24, i.bottom + 24); w
        }
        setContentView(root)
    }

    override fun onDestroy() {
        scope.cancel()
        engineThread.executor.execute { conv?.close(); engine?.close() }
        super.onDestroy()
    }

    private val modelFile get() = File(getExternalFilesDir(null), "model.litertlm")

    /** No laptop: pick the downloaded model in the system picker; it is copied into the app's own folder. */
    private fun pickModel() = startActivityForResult(Intent(Intent.ACTION_OPEN_DOCUMENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*"), PICK_MODEL)

    @Suppress("DEPRECATION")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data ?: return
        if (requestCode != PICK_MODEL || resultCode != RESULT_OK) return
        scope.launch {
            say("Copying model into the app folder (needs free space = model size) ...")
            try {
                val n = withContext(Dispatchers.IO) { Io.importModel(this@MainActivity, uri, modelFile) { say("  ${it / 1_000_000} MB ...") } }
                runOnUiThread { path.setText(modelFile.path) }
                say("Model ready: ${n / 1_000_000} MB. You can delete the original from Downloads now.")
            } catch (e: Throwable) { if (e is CancellationException) throw e; say("IMPORT FAILED: $e") }
        }
    }

    /** No laptop: copy runs.csv to Downloads so it can be shared from the Files app. */
    private fun exportCsv() = say(runCatching { "Exported to " + Io.exportCsv(this, csv) }.getOrElse { "EXPORT FAILED: $it (runs.csv exists: ${csv.exists()})" })

    private fun button(label: String, onClick: (View) -> Unit) = Button(this).apply { text = label; isAllCaps = false; setOnClickListener(onClick) }
    private fun say(s: String) = runOnUiThread { out.append("$s\n") }

    /** Initialize can take ~10 s, so it runs on the engine thread, never on the UI thread. */
    private fun load() { scope.launch {
        val file = File(path.text.toString())
        say("Loading ${file.name} (${file.length() / 1_000_000} MB) on $backend ...")
        val t = SystemClock.elapsedRealtime()
        try {
            withContext(engineThread) { conv?.close(); engine?.close(); engine = null }
            engine = withContext(engineThread) {
                val b = when (backend) { "GPU" -> Backend.GPU(); "NPU" -> Backend.NPU(applicationInfo.nativeLibraryDir); else -> Backend.CPU() }
                Engine(EngineConfig(modelPath = file.path, backend = b, maxNumTokens = ctx.text.toString().toInt(), cacheDir = cacheDir.path)).also { it.initialize() }
            }
            initS = (SystemClock.elapsedRealtime() - t) / 1000.0
            say("Loaded in %.1f s".format(initS))
        } catch (e: Throwable) {
            if (e is CancellationException) throw e
            say("LOAD FAILED: $e")
        }
    } }

    /** One prompt on a fresh conversation (no carried-over context); appends one row to runs.csv. */
    private suspend fun runOnce(id: String, idx: Int, text: String) {
        val e = engine ?: return say("Load a model first.")
        stopAt = 0L; runOnUiThread { out.text = "" }
        val start = SystemClock.elapsedRealtime(); var first = 0L; var chunks = 0; var finish = "stop"
        withContext(engineThread) {
            val c = e.createConversation(ConversationConfig(maxOutputToken = 256, samplerConfig = SamplerConfig(40, 0.95, 0.8, 42)))
            conv = c
            try {
                c.sendMessageAsync(text).collect { m ->
                    val piece = m.toString()
                    if (piece.isNotEmpty()) {
                        if (first == 0L) first = SystemClock.elapsedRealtime()
                        chunks++; runOnUiThread { out.append(piece); scroll.post { scroll.fullScroll(View.FOCUS_DOWN) } }
                    }
                }
            } catch (t: Throwable) {
                currentCoroutineContext().ensureActive() // our own cancellation must propagate; the library's cancel must not
                finish = if (stopAt > 0) "stopped" else "error:${t.javaClass.simpleName}"
                if (stopAt == 0L) say("\nERROR: $t")
            }
            val end = SystemClock.elapsedRealtime()
            val bi = runCatching { c.getBenchmarkInfo() }.getOrNull() // a plain function in Kotlin, not a property
            c.close(); conv = null
            val ttft = if (first > 0) (first - start) / 1000.0 else -1.0
            val f = { x: Double? -> "%.3f".format(x ?: -1.0) }
            val row = listOf(++runId, Instant.now(), "%.1f".format((end - startedAt) / 1000.0), SET_VERSION, id, idx, backend, ctx.text, "${File(path.text.toString()).name}",
                "%.2f".format(initS), f(ttft), f(bi?.timeToFirstTokenInSecond), bi?.lastPrefillTokenCount ?: -1, bi?.lastDecodeTokenCount ?: -1,
                f(bi?.lastPrefillTokensPerSecond), f(bi?.lastDecodeTokensPerSecond), "%.2f".format((end - start) / 1000.0), chunks, finish, device())
            if (!csv.exists()) csv.writeText("run_id,utc_time,elapsed_s,set,prompt_id,run_idx,backend,ctx,model,init_s,ttft_app_s,ttft_engine_s,prefill_tok,decode_tok,prefill_tps,decode_tps,total_s,chunks,finish,pss_mb,battery_pct,battery_temp_c,thermal_status\n")
            csv.appendText(row.joinToString(",") + "\n")
            val stop = if (stopAt > 0) " | stop took ${end - stopAt} ms" else ""
            runOnUiThread { stats.text = "$id #$idx $finish | ttft ${f(ttft)} s (engine ${f(bi?.timeToFirstTokenInSecond)}) | decode ${f(bi?.lastDecodeTokensPerSecond)} tok/s | ${bi?.lastDecodeTokenCount} tok$stop" }
        }
    }

    private suspend fun bench() {
        for (p in BENCH_PROMPTS) for (i in 1..3) { runOnce(p.id, i, p.text); if (stopAt > 0) return }
        say("\nDone: ${csv.path}")
    }

    /** Protocol step 5: keep generating for 15 minutes so thermal throttling shows up over time. */
    private suspend fun sustain() {
        val end = SystemClock.elapsedRealtime() + 15 * 60_000L; var i = 0
        while (SystemClock.elapsedRealtime() < end) { runOnce("sustained", ++i, BENCH_PROMPTS[3].text); if (stopAt > 0) return }
        say("\nSustained run finished.")
    }

    /** App-side device state at the end of a run: PSS (MB), battery %, battery temp (C), thermal status. */
    private fun device(): String {
        val b = registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
        val temp = (b?.getIntExtra(BatteryManager.EXTRA_TEMPERATURE, -1) ?: -1) / 10.0
        val pss = Debug.MemoryInfo().also { Debug.getMemoryInfo(it) }.totalPss / 1024
        return "$pss,${b?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)},$temp,${getSystemService(PowerManager::class.java).currentThermalStatus}"
    }
}
