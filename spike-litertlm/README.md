# spike-litertlm (batch N-00)

A throwaway app that answers one question: **does a useful on-device model run acceptably on your
phone?** It loads a LiteRT-LM model, streams a reply, stops on demand, and logs real measurements.
Nothing here is reused by NEXUS; only `SPIKE_REPORT.md` and the CSV results are kept.

> **Status.** The app compiles and builds an APK (see the PR for the build log). It has **never been run
> on a device**. No number in this folder, in the report template or in the PR comes from a measurement
> yet; every figure has to come from your phone.

## What is in here

| Path | What it is |
|---|---|
| `app/src/main/java/dev/nexus/spike/MainActivity.kt` | The whole app: load, Send, Stop, 10×3 benchmark, 15-minute sustained run, CSV logging |
| `app/src/main/java/dev/nexus/spike/Prompts.kt` | The fixed 10-prompt set (Plan 1B section 9). Do not edit between runs you want to compare |
| `scripts/capture_metrics.sh` | adb side: OS view of the app's memory, free RAM, battery, thermal state, as CSV plus raw dumps |
| `scripts/summarize.py` | Merges the CSVs into the tables for the report and checks "all 30 runs, no blank fields" |
| `SPIKE_REPORT.md` | The report to fill in |
| `results/` | Put your raw CSVs and raw dumps here and commit them with the report |

## 1. Get the APK

Either download it, or build it.

- **Download.** The `spike-apk` workflow builds it on every push to `batch/N-00`. Open the latest run in
  the Actions tab, download the `nexus-spike-debug-apk` artifact and unzip it.
- **Build locally.** Needs JDK 17 or newer, and the Android SDK with `platforms;android-36` and
  `build-tools;36.0.0`. Put `sdk.dir=/path/to/Android/Sdk` in `spike-litertlm/local.properties`, then:

```bash
cd spike-litertlm && ./gradlew assembleDebug
```

Install on the phone (USB debugging on):

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

Launch the app **once** before pushing a model: that is what creates the folder the model goes in.

## 2. Get a model

You download the weights yourself; NEXUS never bundles them. Some repositories ask you to log in to
Hugging Face and accept a licence first; read each model card. Sizes below were listed from the
repositories on 2026-12-16.

| Order | Model | File | Size | Notes |
|---|---|---|---|---|
| 1 | Gemma 3 1B, 4-bit | `gemma3-1b-it-int4.litertlm` in `litert-community/Gemma3-1B-IT` | 584 MB | Baseline; should run comfortably |
| 2 | Gemma 4 E2B | `gemma-4-E2B-it.litertlm` in `litert-community/gemma-4-E2B-it-litert-lm` | 2.48 GB | Also try `gemma-4-E2B-it-gpu.litertlm` (2.34 GB) for the GPU backend |
| 3 | Gemma 4 E4B | `gemma-4-E4B-it.litertlm` in `litert-community/gemma-4-E4B-it-litert-lm` | 3.49 GB | The High-tier chat model. With about 4 GiB of free RAM this may not fit: that is the finding to record |

Check the SHA-256 the Hub shows against your copy (`sha256sum model.litertlm`) and write it in the report.

Push it into the app's own folder (no permission needed, and the app can read it):

```bash
adb push gemma3-1b-it-int4.litertlm /sdcard/Android/data/dev.nexus.spike/files/model.litertlm
```

If that is refused (some builds block `adb` from `Android/data`), copy through the debug app's private
folder instead and put `/data/data/dev.nexus.spike/files/model.litertlm` in the path field:

```bash
adb push gemma3-1b-it-int4.litertlm /data/local/tmp/model.litertlm
adb shell run-as dev.nexus.spike cp /data/local/tmp/model.litertlm files/model.litertlm
```

## 3. Measure (the protocol, Plan 1B section 9)

Conditions, so the numbers are comparable: airplane mode on, screen brightness fixed, battery between
50 and 80 percent **and unplugged**, phone rested for 5 minutes, note the room temperature. Close other
apps first.

**A USB cable charges the phone and distorts battery and heat.** For the 10×3 and 15-minute runs use
wireless debugging (`adb pair` then `adb connect`, Developer options → Wireless debugging) and unplug the cable.

Then, per model and backend:

1. In the app: pick the backend with the first button (GPU / CPU / NPU), set the context (start at
   4096), tap **Load**. The output shows the init time. Record the phone's free RAM before and after
   with `./scripts/capture_metrics.sh before_load` and `after_load`.
2. Tap **Send** with the default prompt to see streaming. Tap **Stop** mid-reply; the stats line shows
   "stop took N ms". Repeat 10 times and record the median (the acceptance bar is about 500 ms).
3. In a second terminal start `./scripts/capture_metrics.sh -i 5 gemma3_1b_gpu`, then tap **10x3**.
   It runs the 10 prompts three times each and appends one row per run to
   `/sdcard/Android/data/dev.nexus.spike/files/runs.csv`. Stop the sampler when it prints "Done".
4. Let the phone cool, then tap **15 min** (with the sampler running) for the sustained test.
5. Pull the results and summarize:

```bash
adb pull /sdcard/Android/data/dev.nexus.spike/files/runs.csv results/runs_gemma3_1b_gpu.csv
python3 scripts/summarize.py results/runs_gemma3_1b_gpu.csv results/system_samples.csv
```

Repeat for the CPU backend, and for models 2 and 3. If the app is killed while loading a model,
that is the signal that memory is too tight; write it down, it is a result.

## 3b. No laptop: phone only

The app can do the laptop's two jobs itself: getting the model in and the CSV out. Use an APK from a CI
run that includes the **Pick model** and **Export CSV** buttons. Being unplugged is automatic, so this path
also meets the battery condition.

1. **Install.** On the phone open the repository on GitHub, Actions, the latest `spike-apk` run, and
   download `nexus-spike-debug-apk`. Unzip it in the Files app, tap `app-debug.apk`, and allow installs
   from that app when asked. Play Protect may warn about an unknown debug build; that is expected.
2. **Get the model** with the phone's browser while online (log in to Hugging Face and accept the
   licence if the page asks). Start with the 584 MB Gemma 3 1B file from the table above.
3. **Open the spike app**, tap **Pick model**, choose the downloaded file. The app copies it into its own
   folder (free space needed = model size, so about 0.6 GB for model 1 and 3.5 GB for model 3). When it
   says "Model ready", delete the original from Downloads.
4. **Go offline**: airplane mode on, brightness fixed, 50 to 80 percent battery, rest 5 minutes.
5. **Measure** as in section 3 (Load, Send, Stop, 10x3, 15 min), minus the `capture_metrics.sh` steps.
6. **Export**: after each model and backend, tap **Export CSV**. A file named `nexus-spike-runs-<time>.csv`
   appears in Downloads. `runs.csv` keeps growing across configurations and `summarize.py` groups by
   model, backend and context, so exporting once at the end also works. Share the file from the Files app.

What you lose: the system-wide `MemAvailable` and `PSS` samples from `capture_metrics.sh`. The per-run
columns `pss_mb`, `battery_pct`, `battery_temp_c` and `thermal_status` are still logged by the app, and
the decision gate only needs `decode_tps`. Not yet verified on a device: the picker and export are new code.

### What the CSV columns mean

`ttft_app_s` is measured by the app from the moment it sends the prompt to the first piece of text.
`ttft_engine_s`, `prefill_tok`, `decode_tok`, `prefill_tps`, `decode_tps` come from the engine's own
counters (`Conversation.getBenchmarkInfo()`); `-1` means the engine did not provide it. `chunks` is the
number of streamed pieces the app saw, which is not the same as tokens. `pss_mb` is the app's total
proportional set size at the end of the run (a sample, not the peak: the adb sampler finds peaks).

## 4. Things already learned while building (from the library artifact, not from a device)

These are facts about `litertlm-android` **0.20.1**, checked by building against it and reading its AAR.
They matter for later batches, so they are repeated in `SPIKE_REPORT.md`.

1. **API names differ between the docs.** The developers.google.com guide and the 0.20.1 binary use
   `Conversation.sendMessageAsync(...)` returning a `Flow<Message>`; the GitHub `main` docs use
   `sendMessageStream`, a newer API. `cancelProcess()` cancels a running turn.
2. **The engine counts tokens itself.** `ExperimentalFlags.enableBenchmark` plus
   `Conversation.getBenchmarkInfo()` give time to first token and prefill/decode tokens and speed, so
   N-03 does not need to count streamed text pieces as tokens.
3. **A function, not a property.** `getBenchmarkInfo()` is a plain Kotlin function; `conversation.benchmarkInfo`
   does not compile.
4. **It is not a small dependency.** The 0.20.1 AAR needs minSdk 24, ships `arm64-v8a` and `x86_64`
   native code, and pulls in AndroidX (lifecycle, WorkManager, startup, Room), Google Play Core asset-pack
   libraries (`play-services-basement`, `ai-delivery`, `asset-delivery`), kotlin-reflect 2.4 and
   coroutines 1.11. The APK is about 34 MB before any model.
5. **It adds manifest entries you did not write.** The spike declares no permissions, yet the merged
   manifest contains `FOREGROUND_SERVICE`, `FOREGROUND_SERVICE_DATA_SYNC`, `WAKE_LOCK`,
   `RECEIVE_BOOT_COMPLETED`, `ACCESS_NETWORK_STATE`, and 19 services, receivers, providers and
   activities, two of them exported by the Play asset-pack code (`AssetPackExtractionService`,
   `SessionStateBroadcastReceiver`). `INTERNET` is **not** among the permissions. NEXUS rules R1 and R7
   and the N-01 acceptance criterion "merged manifest contains zero permissions" will therefore need
   manifest `tools:node="remove"` entries, or a dependency exclusion, in N-03, verified on a device.
6. **NPU is not a drop-in on the S25.** For Snapdragon 8 Elite (`SM8750`) Google's NPU page lists a
   prebuilt model only for Gemma 3 1B at a 1,280-token context, and the Qualcomm path also needs the
   QAIRT runtime libraries and a Bazel-built dispatch library. Treat NPU as research; GPU and CPU are
   the real paths. The app still has an NPU button so that you can record exactly how it fails.

## Exercises (from the N-00 card, adjusted)

The card's first exercise, "print tokens per second after each reply", is already done by this app, so
do this one instead: compute tokens per second yourself from `chunks` and `total_s`, compare with the
engine's `decode_tps`, and write down why they differ. Then explain why the first run of a prompt is
slower than the second.
