# N-00 Spike report: does a useful model run acceptably on my phone?

**Rule for this file.** Every number must come from your own device and have its raw data in
`results/`. `TODO` means not measured yet. Do not round a failure into a success, and do not delete a
failed run: a model that cannot load is a result.

Status: **NOT MEASURED YET.** Last updated: TODO

---

## 1. Device

| Field | Value | Source |
|---|---|---|
| Phone | Samsung Galaxy S25 (replaces the Nothing Phone (1) the plan assumed) | Owner |
| Exact model number | TODO (`adb shell getprop ro.product.model`) | adb |
| SoC | Expected Snapdragon 8 Elite, `SM8750`. TODO confirm (`adb shell getprop ro.soc.model`) | adb |
| RAM | 12 GiB | Owner; TODO confirm (`MemTotal` in `/proc/meminfo`) |
| Free RAM | "Around 4 GiB always free" | Owner's observation. TODO measure `MemAvailable` at idle, after a cold boot, and with your usual apps open |
| Android / One UI build | TODO (`adb shell getprop ro.build.version.release`, `ro.build.fingerprint`) | adb |
| Free storage | TODO | Settings |
| Conditions | Airplane mode, fixed brightness, 50-80% battery, unplugged (wireless adb), rested 5 min. Room temperature: TODO | You |

Why this matters: the plan's tiers are Low (up to 6 GB), Mid (8 GB), High (12 GB or more). The S25 is High
by RAM, but about 4 GiB free is the Mid tier's whole 4 GB peak-memory budget. The question this spike
answers is which budget is real.

## 2. Runtime and tooling

| Item | Value |
|---|---|
| Runtime | LiteRT-LM `litertlm-android` **0.20.1** (Google Maven; the rebuild plan's 0.17.1 is out of date) |
| Build | AGP 9.5.3, Kotlin 2.5.0, Gradle 9.9.4, compileSdk/targetSdk 36, minSdk 31 |
| App commit | TODO (`git rev-parse HEAD`) |
| Sampler config | topK 40, topP 0.95, temperature 0.8, seed 42; max 256 output tokens per run |
| Prompt set | `v1`, 10 text prompts (the image-description prompt of the protocol is skipped) |

## 3. Models tested

| # | Model file | Size (bytes) | SHA-256 | Source | Licence terms read |
|---|---|---|---|---|---|
| 1 | `gemma3-1b-it-int4.litertlm` | 584,417,280 (Hub listing) | TODO | `litert-community/Gemma3-1B-IT` | TODO |
| 2 | `gemma-4-E2B-it.litertlm` | 2,481,831,936 (Hub listing) | TODO | `litert-community/gemma-4-E2B-it-litert-lm` | TODO |
| 3 | `gemma-4-E4B-it.litertlm` | 3,486,040,064 (Hub listing) | TODO | `litert-community/gemma-4-E4B-it-litert-lm` | TODO |

## 4. Results

Paste the output of `scripts/summarize.py` for each model and backend under its own heading and commit the raw
CSVs. Summary table (medians of non-warm-up runs; ranges in the raw tables):

| Model | Backend | Context | Loaded? | Init s | TTFT s (engine) | Decode tok/s | Peak PSS MB | Notes |
|---|---|---|---|---|---|---|---|---|
| 1 | CPU | 4096 | TODO | TODO | TODO | TODO | TODO | TODO |
| 1 | GPU | 4096 | TODO | TODO | TODO | TODO | TODO | TODO |
| 2 | CPU | 4096 | TODO | TODO | TODO | TODO | TODO | TODO |
| 2 | GPU | 4096 | TODO | TODO | TODO | TODO | TODO | TODO |
| 3 | GPU | 4096 | TODO | TODO | TODO | TODO | TODO | killed during load? TODO |
| any | NPU | n/a | TODO | n/a | n/a | n/a | n/a | Expected not to work without extra libraries (section 7). Record the exact error |

### Stop latency (acceptance: stops within about 0.5 s)

10 presses, in milliseconds, from the "stop took N ms" line: TODO. Median: TODO.

### Sustained 15-minute run (thermal behaviour)

Decode tok/s over time, from `summarize.py`, for the best model/backend: TODO. First-3-minutes vs last-3-minutes
change: TODO. Battery start/end: TODO. Highest thermal status reached: TODO.

### Memory

Peak PSS (adb sampler), lowest `MemAvailable` seen while a model was loaded, and whether Android killed
the app: TODO. Compare with the 4 GB Mid and 6 GB High budgets of Plan 1B.

## 5. Decision gate

Gate from the N-00 card, applied to the best model that fits:

| Result with the best model that fits | Decision |
|---|---|
| 10 tok/s or more | Mid or High tier; proceed as planned |
| 4 to 10 tok/s | Low tier; proceed; expect short answers and aggressive routing |
| Under 4 tok/s, or the model cannot load | Stop and choose: a different test phone, or re-scope NEXUS so chat is delegated to Athena and the phone does capture, search and embeddings only. Record the decision before any further work |

Plan 1B High tier also asks for 15 tok/s or more, first token within 2 s warm, cold load within 10 s and a
6 GB peak. Mid asks for 10 tok/s, 3 s, 15 s and 4 GB.

- Best model that fits: TODO
- Measured decode speed: TODO tok/s
- **Tier assignment: TODO (Mid / High)**, and the context cap it supports: TODO
- Chat model recommended for the Phase 1 default: TODO
- Is a multimodal model usable alongside the embedding model and speech model within the memory budget? TODO

## 6. Acceptance criteria (N-00 card)

- [ ] A model loaded from my own code streams text and stops within about half a second of pressing Stop.
- [ ] The CSV has all 30 runs with no blank fields (`summarize.py` reports "runs present: 30/30, blank cells: 0").
- [ ] A written tier decision using the Plan 1B table (section 5).

## 7. Findings from building the spike (verified from the library artifact, not from a device)

1. **Docs disagree on API names.** The Google guide and the 0.20.1 binary have `Conversation.sendMessageAsync`
   returning `Flow<Message>`; GitHub `main` has `sendMessageStream`. Pin the version and read the binary.
2. **Engine-side metrics exist.** `ExperimentalFlags.enableBenchmark` + `Conversation.getBenchmarkInfo()` (a
   function, not a property) report time to first token and prefill/decode counts and speeds. The app records both
   its own first-text timing and the engine's. TODO: do the two agree on the device?
3. **Heavy dependency footprint.** About 34 MB APK before any model; pulls AndroidX, WorkManager, Room, Play Core
   asset-pack libraries, kotlin-reflect 2.4 and coroutines 1.11. The build needs Kotlin 2.4 or newer and AndroidX enabled.
4. **Manifest entries nobody asked for.** Permissions inherited: `FOREGROUND_SERVICE`,
   `FOREGROUND_SERVICE_DATA_SYNC`, `WAKE_LOCK`, `RECEIVE_BOOT_COMPLETED`, `ACCESS_NETWORK_STATE`; 19 inherited
   components, two exported by Play asset-pack code. **No `INTERNET` permission.** NEXUS R1, R7 and the N-01
   "zero permissions" criterion need `tools:node="remove"` or a dependency exclusion, verified on a device. TODO in N-03:
   does the engine still initialise with `com.google.android.play:*` excluded?
5. **NPU on the S25.** For `SM8750` Google lists a prebuilt NPU model only for Gemma 3 1B at 1,280 context, and the
   Qualcomm route needs QAIRT libraries and a Bazel-built dispatch library. Not a drop-in; research item.
6. **Build environment.** AGP 9.5 needs Gradle 9.6 or newer, build-tools 36.0.0 or newer and JDK 17 or newer; AGP 9
   has built-in Kotlin, so the `kotlin-android` plugin is not applied, and a newer Kotlin Gradle plugin is put on the
   build classpath for the 2.4-built library.

## 8. Surprises and what I would change

TODO (what was slower or faster than expected; what went wrong; what the numbers did not explain).

## 9. Decision

TODO: one paragraph. Proceed to N-01 with tier X, model Y, context Z; or the re-scope option, with the reason.

## 10. Review questions (answer without notes)

1. What is the difference between time to first token and tokens per second, and which one does context length affect?
2. Why can a 2.6 GB model file use less than 2.6 GB of RAM?
3. What happened to speed after 10 minutes of sustained use, and why?
