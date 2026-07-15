package com.nexus.app.data.prefs

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore

val Context.dataStore: DataStore<Preferences> by preferencesDataStore(name = "nexus_prefs")

object PreferencesKeys {
    val DEFAULT_COMMAND = stringPreferencesKey("default_command")
    val SCREENSHOT_INDEXING_ENABLED = booleanPreferencesKey("screenshot_indexing_enabled")
    val GMAIL_EMAIL = stringPreferencesKey("gmail_email")
    val GMAIL_APP_PASSWORD = stringPreferencesKey("gmail_app_password")
    val GMAIL_LABEL = stringPreferencesKey("gmail_label")
    val GMAIL_SYNC_ENABLED = booleanPreferencesKey("gmail_sync_enabled")
    val SCREENSHOT_MONITORED_PATHS = stringSetPreferencesKey("screenshot_monitored_paths")
    val YT_MONITOR_ENABLED         = booleanPreferencesKey("yt_monitor_enabled")
    val YT_MONITOR_HOUR            = intPreferencesKey("yt_monitor_hour")
    val YT_MONITOR_MINUTE          = intPreferencesKey("yt_monitor_minute")
    val CALENDAR_ENABLED       = booleanPreferencesKey("calendar_enabled")
    val CALENDAR_WORKER_HOUR   = intPreferencesKey("calendar_worker_hour")
    val CALENDAR_WORKER_MINUTE = intPreferencesKey("calendar_worker_minute")
    val FOCUS_MODE_TYPE        = stringPreferencesKey("focus_mode_type")       // "computer" | "non_computer"
    val FOCUS_PRIORITY_CONTACTS = stringSetPreferencesKey("focus_priority_contacts")

    // Feature 10 — Health tracker
    val HEALTH_WEIGHT_KG       = floatPreferencesKey("health_weight_kg")
    val HEALTH_HEIGHT_CM       = floatPreferencesKey("health_height_cm")
    val HEALTH_AGE             = intPreferencesKey("health_age")
    val HEALTH_IS_MALE         = booleanPreferencesKey("health_is_male")
    val HEALTH_ACTIVITY_LEVEL  = stringPreferencesKey("health_activity_level")
    val HEALTH_GOAL            = stringPreferencesKey("health_goal")           // "cut" | "maintain" | "bulk"

    // AI Core Pipeline — model paths (user-selected via file picker)
    val WHISPER_MODEL_PATH     = stringPreferencesKey("whisper_model_path")
    val LFM_MODEL_PATH         = stringPreferencesKey("lfm_model_path")
    val INTENT_MODEL_PATH      = stringPreferencesKey("intent_model_path")

    // AI Core Pipeline — TTS asset-copy sentinel (legacy, kept for DB compat)
    val TTS_ASSETS_COPIED      = booleanPreferencesKey("tts_assets_copied")

    // AI Core Pipeline — user-selected Kokoro TTS folder (content:// URI or absolute path)
    val TTS_MODEL_DIR          = stringPreferencesKey("tts_model_dir")

    // General LLM model path (existing pattern, re-declared for clarity — key is "model_path")
    val MODEL_PATH             = stringPreferencesKey("model_path")

    // Stealth Recall — volume-button trigger toggle
    val NEXUS_VOLUME_TRIGGER_ENABLED = booleanPreferencesKey("nexus_volume_trigger_enabled")
}
