# Nexus

Nexus is an experimental Android personal-assistant application designed to keep useful AI tools, personal knowledge, focus workflows, and privacy utilities on the phone. It combines a Jetpack Compose interface with an on-device GGUF language model, Python-powered tools, and local persistence.

> **Project status:** early development (`0.1.0`). APIs, data models, and feature behavior may change.

## Features

- **Chat** — local LLM chat with intent routing for general questions and supported tools.
- **Library** — save and revisit chat sessions, imported links, transcripts, and other content.
- **Watchlist** — track movies, shows, anime, games, books, and other media with metadata, status, ratings, and notes.
- **FlowState** — focus sessions with a persistent timer, break notifications, priority contacts, call screening, SMS replies, and session debriefs.
- **Health** — store a health profile and calculate nutrition, exercise, BMR, TDEE, and macro targets.
- **Privacy** — inspect links, use a proxy-aware secure browser flow, and check Orbot status.
- **Stealth Recall** — trigger background screenshot and voice recall capture from Quick Settings, accessibility triggers, or notifications; process captured content with local models.
- **Background automation** — calendar reminders, Gmail synchronization, YouTube channel monitoring, and boot/lifecycle-aware services.

## Architecture

```text
Jetpack Compose UI
        ↕
NexusViewModel / Room / DataStore / WorkManager
        ↕
Kotlin orchestration layer
        ↕
Chaquopy Python tools     llama.cpp Android AAR / ONNX Runtime
```

The app uses a single-activity MVVM structure. `MainActivity.kt` hosts the navigation tabs, while `NexusViewModel.kt` coordinates state, database access, model lifecycle, tool calls, and workers. Python modules live under `app/src/main/python/` and are called from Kotlin through Chaquopy.

## Requirements

- Android Studio with Android SDK 35
- JDK 17
- Android 13 or newer (minSdk 33)
- An ARM64 or ARMv7 Android device/emulator (`arm64-v8a` and `armeabi-v7a` are built)
- Network access for web search, media metadata, finance quotes, and other online tools

## Getting started

1. Clone the repository and open it in Android Studio.
2. Allow Gradle to sync and install any requested Android SDK components.
3. Connect an Android 13+ device or start an emulator.
4. Build and install the debug app:

   ```bash
   ./gradlew installDebug
   ```

5. Open **Settings** in Nexus and select the model files you want to use.

The application can start without an LLM, but chat and model-backed tools remain unavailable until a compatible model is loaded.

## Model setup

Model files are selected from the device through the app and their paths are persisted locally. Depending on the features you want to use, configure:

- **Primary LLM** — a compatible `.gguf` model for chat and orchestration.
- **Whisper model** — for speech recognition in Stealth Recall.
- **LFM model** — the local vision/multimodal model used by recall processing, where supported.
- **Kokoro TTS directory** — model assets for local text-to-speech.
- **Intent model** — an optional local classifier used by the orchestration layer.

Large model files are not bundled in this repository. Select files from device storage after installation and ensure the device has sufficient memory and storage.

## Permissions and optional integrations

Several features require explicit Android permissions or system roles. Grant only the capabilities you intend to use:

- Notifications, microphone, and media/storage access for recall and notifications
- Calendar read/write access for calendar reminders
- Contacts, phone state, call screening, answer-call, and SMS permissions for FlowState call/SMS handling
- Accessibility-service access for hardware-triggered recall
- Notification-listener access for background message capture
- Display-over-other-apps access for repeat-call overlays
- Orbot installed and running for the privacy proxy workflow

Gmail synchronization uses credentials configured inside the app. Media metadata can use optional OMDb or RAWG credentials when available; keyless web fallbacks are also present for several media and research flows.

## Build commands

```bash
# Build a debug APK
./gradlew assembleDebug

# Install the debug APK on a connected device
./gradlew installDebug

# Build the minified release variant
./gradlew assembleRelease

# Run JVM unit tests
./gradlew test

# Run Android instrumentation tests on a connected device/emulator
./gradlew connectedAndroidTest

# Run Android lint
./gradlew lint
```

Host-side Python checks can be run independently:

```bash
python3 app/src/main/python/research/test_web_answer.py
python3 app/src/main/python/research/test_finance_quote.py
```

The live-network portions of those checks automatically skip when the network is unavailable.

## Repository layout

```text
app/src/main/java/com/nexus/app/
├── ai/                 Local LLM, speech, and orchestration integration
├── data/               Room entities/DAOs/database and DataStore preferences
├── features/           Compose screens for chat, library, watchlist, health, and privacy
├── workers/            WorkManager background jobs
└── *.kt                Activity, application, services, receivers, and ViewModel

app/src/main/python/
├── aggregation/        Media metadata, Q&A, and YouTube monitoring
├── extraction/         URL routing, web extraction, and YouTube transcripts
├── health/             Fitness and nutrition calculations
├── planning/           Calendar intent parsing
├── privacy/             Link safety analysis
└── research/           Web, media, and finance research tools
```

## Development notes

- Python is initialized once in `NexusApplication` and called from Kotlin through Chaquopy.
- The Room database currently uses explicit migrations. When changing entities or columns, increment the database version and add the next migration.
- Add DataStore keys in `NexusPreferences.kt` before consuming them from the ViewModel.
- Add notification channels in `NexusApplication.createNotificationChannels()` before posting notifications.
- Services and receivers that participate in system integrations must also be declared in `AndroidManifest.xml`.
- The bundled `app/libs/llama-android.aar` is part of the local on-device inference path.

## Testing

Kotlin unit tests are in `app/src/test/`, Android instrumentation tests are in `app/src/androidTest/`, and Python research checks are next to their modules. Tests involving Android services, permissions, or network access may require a device/emulator or an available network connection.

## License

No license file is currently included. Treat the project as source-available for development unless the project owner provides separate licensing terms.
