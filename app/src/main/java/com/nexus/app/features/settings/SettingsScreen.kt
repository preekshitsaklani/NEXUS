package com.nexus.app.features.settings

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import android.provider.DocumentsContract
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Email
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.Sync
import androidx.compose.material.icons.filled.VideoLibrary
import androidx.compose.material3.TimePicker
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.ui.text.style.TextOverflow
import com.nexus.app.data.db.SubscribedChannelEntity
import androidx.compose.material3.*
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    modelName: String?,
    modelSizeMb: Long,
    defaultCommand: String,
    screenshotIndexingEnabled: Boolean,
    monitoredScreenshotPaths: Set<String>,
    onAddMonitoredPath: (String) -> Unit,
    onRemoveMonitoredPath: (String) -> Unit,
    gmailEmail: String,
    gmailAppPassword: String,
    gmailLabel: String,
    gmailSyncEnabled: Boolean,
    isGmailSyncing: Boolean,
    onChangeModel: () -> Unit,
    onUnloadModel: () -> Unit,
    onSetDefaultCommand: (String) -> Unit,
    onSetScreenshotIndexingEnabled: (Boolean) -> Unit,
    onSetGmailCredentials: (String, String) -> Unit,
    onSetGmailLabel: (String) -> Unit,
    onSetGmailSyncEnabled: (Boolean) -> Unit,
    onSyncGmailNow: () -> Unit,
    subscribedChannels: List<SubscribedChannelEntity>,
    ytMonitorEnabled: Boolean,
    ytMonitorHour: Int,
    ytMonitorMinute: Int,
    isResolvingChannel: Boolean,
    channelResolveError: String?,
    onSetYtMonitorEnabled: (Boolean) -> Unit,
    onSetYtMonitorTime: (Int, Int) -> Unit,
    onAddChannel: (String) -> Unit,
    onRemoveChannel: (SubscribedChannelEntity) -> Unit,
    onImportCsv: (String) -> Unit,
    onClearChannelError: () -> Unit,
    calendarEnabled: Boolean,
    calendarWorkerHour: Int,
    calendarWorkerMinute: Int,
    onCalendarEnabledChange: (Boolean) -> Unit,
    onCalendarTimeSelected: (Int, Int) -> Unit,
    onClearAllData: () -> Unit,
    // AI model paths (read-only display)
    whisperModelPath: String,
    lfmModelPath: String,
    ttsModelDir: String,
    intentModelPath: String,
    // AI model picker callbacks
    onPickWhisperModel: () -> Unit,
    onPickLlmModel: () -> Unit,
    onPickLfmModel: () -> Unit,
    onPickTtsDir: () -> Unit,
    onPickIntentModel: () -> Unit,
    // AI model clear callbacks
    onClearWhisperModel: () -> Unit,
    onClearLfmModel: () -> Unit,
    onClearTtsDir: () -> Unit,
    onClearIntentModel: () -> Unit
) {
    var showClearConfirm by remember { mutableStateOf(false) }
    if (showClearConfirm) {
        AlertDialog(
            onDismissRequest = { showClearConfirm = false },
            title = { Text("Clear All Data?") },
            text = { Text("This will permanently delete all saved items and chat history. This cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    onClearAllData()
                    showClearConfirm = false
                }) { Text("Clear", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { showClearConfirm = false }) { Text("Cancel") }
            }
        )
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Text("Settings", style = MaterialTheme.typography.headlineSmall)

        // ── AI Models ──────────────────────────────────────────
        SettingsSection(title = "AI Models") {
            // Language Model (LLM)
            ModelPickerRow(
                label = "Language Model (LLM)",
                subtitle = "Chat and reasoning engine (.gguf)",
                currentDisplay = modelName,
                onPick = onChangeModel,
                onUnload = onUnloadModel
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

            // Speech Recognition (ASR / Whisper)
            ModelPickerRow(
                label = "Speech Recognition (ASR/Whisper)",
                subtitle = "Voice transcription model (.onnx)",
                currentDisplay = whisperModelPath.takeIf { it.isNotBlank() }
                    ?.substringAfterLast('/'),
                onPick = onPickWhisperModel,
                onUnload = onClearWhisperModel
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

            // Text-to-Speech (TTS / Kokoro)
            ModelPickerRow(
                label = "Text-to-Speech (TTS/Kokoro)",
                subtitle = "Voice synthesis model folder",
                currentDisplay = ttsModelDir.takeIf { it.isNotBlank() }
                    ?.trimEnd('/')?.substringAfterLast('/'),
                onPick = onPickTtsDir,
                onUnload = onClearTtsDir
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

            // Vision Model (VL/LFM)
            ModelPickerRow(
                label = "Vision Model (VL/LFM)",
                subtitle = "Image understanding model (.gguf)",
                currentDisplay = lfmModelPath.takeIf { it.isNotBlank() }
                    ?.substringAfterLast('/'),
                onPick = onPickLfmModel,
                onUnload = onClearLfmModel
            )

            HorizontalDivider(modifier = Modifier.padding(vertical = 12.dp))

            // Intent Classifier
            ModelPickerRow(
                label = "Intent Classifier",
                subtitle = "Command intent classification model (.onnx)",
                currentDisplay = intentModelPath.takeIf { it.isNotBlank() }
                    ?.substringAfterLast('/'),
                onPick = onPickIntentModel,
                onUnload = onClearIntentModel
            )
        }

        // ── Screenshot Indexer ─────────────────────────────────
        SettingsSection(title = "Screenshot Indexer") {
            val ctx = LocalContext.current

            val permLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.RequestPermission()
            ) { granted ->
                if (granted) onSetScreenshotIndexingEnabled(true)
            }

            val folderPickerLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.OpenDocumentTree()
            ) { uri ->
                if (uri == null) return@rememberLauncherForActivityResult
                val relativePath = try {
                    // Tree URI doc-id format: "primary:Pictures/Screenshots"
                    val docId = DocumentsContract.getTreeDocumentId(uri)
                    val path = docId.substringAfter(':')
                    if (path.endsWith('/')) path else "$path/"
                } catch (e: Exception) {
                    null
                }
                if (!relativePath.isNullOrBlank()) onAddMonitoredPath(relativePath)
            }

            // Enable / disable toggle
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Auto-index screenshots", fontWeight = FontWeight.SemiBold)
                    Text(
                        "OCR new screenshots and save them to your Library",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = screenshotIndexingEnabled,
                    onCheckedChange = { enable ->
                        if (enable) {
                            val granted = ContextCompat.checkSelfPermission(
                                ctx, Manifest.permission.READ_MEDIA_IMAGES
                            ) == PackageManager.PERMISSION_GRANTED
                            if (granted) onSetScreenshotIndexingEnabled(true)
                            else permLauncher.launch(Manifest.permission.READ_MEDIA_IMAGES)
                        } else {
                            onSetScreenshotIndexingEnabled(false)
                        }
                    }
                )
            }

            Spacer(Modifier.height(12.dp))

            // Monitored folders
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Monitored Folders",
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f)
                )
                OutlinedButton(
                    onClick = { folderPickerLauncher.launch(null) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(Icons.Default.FolderOpen, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add Folder", style = MaterialTheme.typography.labelMedium)
                }
            }

            Spacer(Modifier.height(6.dp))

            if (monitoredScreenshotPaths.isEmpty()) {
                Text(
                    "No folders set — using auto-detection (looks for \"screenshot\" in path or filename). " +
                    "Works on most phones, but add your exact folder below if screenshots are being missed.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                monitoredScreenshotPaths.sorted().forEach { path ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.Folder,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            path,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { onRemoveMonitoredPath(path) },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Default.Close, "Remove", Modifier.size(16.dp))
                        }
                    }
                }
            }

            Spacer(Modifier.height(8.dp))

            // Warning card
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.errorContainer
                )
            ) {
                Text(
                    "⚠  Only add your screenshots folder (e.g. Pictures/Screenshots). " +
                    "Do NOT select your main Photos or DCIM folder — NEXUS will attempt to OCR every new image saved there.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onErrorContainer,
                    modifier = Modifier.padding(10.dp)
                )
            }
        }

        // ── Gmail Newsletters ──────────────────────────────────
        SettingsSection(title = "Gmail Newsletters") {
            var emailDraft    by remember(gmailEmail)       { mutableStateOf(gmailEmail) }
            var passwordDraft by remember(gmailAppPassword) { mutableStateOf(gmailAppPassword) }
            var labelDraft    by remember(gmailLabel)       { mutableStateOf(gmailLabel) }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    Icons.Default.Email,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(12.dp))
                Text("IMAP Credentials", fontWeight = FontWeight.SemiBold)
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "Use a Gmail App Password (not your Google password).\n" +
                "Create one at myaccount.google.com → Security → App passwords.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(10.dp))
            OutlinedTextField(
                value = emailDraft,
                onValueChange = { emailDraft = it },
                label = { Text("Gmail address") },
                placeholder = { Text("you@gmail.com") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = passwordDraft,
                onValueChange = { passwordDraft = it },
                label = { Text("App password") },
                placeholder = { Text("xxxx xxxx xxxx xxxx") },
                visualTransformation = PasswordVisualTransformation(),
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = labelDraft,
                onValueChange = { labelDraft = it },
                label = { Text("Gmail label / folder") },
                placeholder = { Text("INBOX") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true
            )
            Spacer(Modifier.height(10.dp))
            val credentialsDirty = emailDraft.trim() != gmailEmail ||
                    passwordDraft != gmailAppPassword ||
                    labelDraft.trim().ifBlank { "INBOX" } != gmailLabel
            Button(
                onClick = {
                    onSetGmailCredentials(emailDraft.trim(), passwordDraft)
                    onSetGmailLabel(labelDraft.trim().ifBlank { "INBOX" })
                },
                enabled = credentialsDirty && emailDraft.isNotBlank() && passwordDraft.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Save Credentials")
            }
            Spacer(Modifier.height(8.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Auto-sync newsletters", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Fetch unread newsletters once a day",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(
                    checked = gmailSyncEnabled,
                    onCheckedChange = onSetGmailSyncEnabled,
                    enabled = gmailEmail.isNotBlank() && gmailAppPassword.isNotBlank()
                )
            }
            Spacer(Modifier.height(8.dp))
            OutlinedButton(
                onClick = onSyncGmailNow,
                enabled = !isGmailSyncing && gmailEmail.isNotBlank() && gmailAppPassword.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isGmailSyncing) {
                    CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                    Spacer(Modifier.width(8.dp))
                    Text("Syncing...")
                } else {
                    Icon(Icons.Default.Sync, null, Modifier.size(18.dp))
                    Spacer(Modifier.width(8.dp))
                    Text("Sync Now")
                }
            }
        }

        // ── YouTube Monitor ────────────────────────────────────
        SettingsSection(title = "YouTube Monitor") {
            var channelUrlDraft by remember { mutableStateOf("") }
            var showTimePicker  by remember { mutableStateOf(false) }

            if (showTimePicker) {
                val timePickerState = rememberTimePickerState(
                    initialHour   = ytMonitorHour,
                    initialMinute = ytMonitorMinute,
                    is24Hour      = true
                )
                AlertDialog(
                    onDismissRequest = { showTimePicker = false },
                    title = { Text("Set monitor time") },
                    text  = { TimePicker(state = timePickerState) },
                    confirmButton = {
                        TextButton(onClick = {
                            onSetYtMonitorTime(timePickerState.hour, timePickerState.minute)
                            showTimePicker = false
                        }) { Text("OK") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showTimePicker = false }) { Text("Cancel") }
                    }
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Daily monitoring", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Check subscribed channels for new videos once a day",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = ytMonitorEnabled, onCheckedChange = onSetYtMonitorEnabled)
            }

            Spacer(Modifier.height(8.dp))

            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(
                    "Run daily at %02d:%02d".format(ytMonitorHour, ytMonitorMinute),
                    modifier = Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedButton(
                    onClick = { showTimePicker = true },
                    enabled = ytMonitorEnabled,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Text("Change", style = MaterialTheme.typography.labelMedium)
                }
            }

            Spacer(Modifier.height(12.dp))

            Text("Channels", fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(6.dp))
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                OutlinedTextField(
                    value = channelUrlDraft,
                    onValueChange = {
                        channelUrlDraft = it
                        if (channelResolveError != null) onClearChannelError()
                    },
                    placeholder = { Text("Paste YouTube channel URL") },
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    enabled = !isResolvingChannel
                )
                Button(
                    onClick = {
                        if (channelUrlDraft.isNotBlank()) {
                            onAddChannel(channelUrlDraft.trim())
                            channelUrlDraft = ""
                        }
                    },
                    enabled = channelUrlDraft.isNotBlank() && !isResolvingChannel
                ) {
                    if (isResolvingChannel) {
                        CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                    } else {
                        Text("Add")
                    }
                }
            }

            if (channelResolveError != null) {
                Spacer(Modifier.height(4.dp))
                Text(
                    channelResolveError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error
                )
            }

            Spacer(Modifier.height(8.dp))

            val ctx = LocalContext.current
            val csvLauncher = rememberLauncherForActivityResult(
                ActivityResultContracts.GetContent()
            ) { uri ->
                if (uri == null) return@rememberLauncherForActivityResult
                try {
                    val text = ctx.contentResolver.openInputStream(uri)
                        ?.bufferedReader()?.readText() ?: return@rememberLauncherForActivityResult
                    onImportCsv(text)
                } catch (_: Exception) {}
            }

            OutlinedButton(
                onClick = { csvLauncher.launch("text/*") },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.FileOpen, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Import subscriptions.csv (Google Takeout)")
            }
            Text(
                "Export from takeout.google.com → YouTube and YouTube Music → subscriptions",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            Spacer(Modifier.height(8.dp))

            if (subscribedChannels.isEmpty()) {
                Text(
                    "No channels added yet.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            } else {
                subscribedChannels.forEach { channel ->
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(
                            Icons.Default.VideoLibrary,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp),
                            tint = MaterialTheme.colorScheme.primary
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            channel.channelName,
                            style = MaterialTheme.typography.bodySmall,
                            modifier = Modifier.weight(1f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis
                        )
                        IconButton(
                            onClick = { onRemoveChannel(channel) },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Default.Close, "Remove", Modifier.size(16.dp))
                        }
                    }
                }
            }
        }

        // ── Calendar & Reminders ───────────────────────────────
        SettingsSection(title = "Calendar & Reminders") {
            var showCalTimePicker by remember { mutableStateOf(false) }

            if (showCalTimePicker) {
                val timePickerState = rememberTimePickerState(
                    initialHour   = calendarWorkerHour,
                    initialMinute = calendarWorkerMinute,
                    is24Hour      = true
                )
                AlertDialog(
                    onDismissRequest = { showCalTimePicker = false },
                    title = { Text("Set notification time") },
                    text  = { TimePicker(state = timePickerState) },
                    confirmButton = {
                        TextButton(onClick = {
                            onCalendarTimeSelected(timePickerState.hour, timePickerState.minute)
                            showCalTimePicker = false
                        }) { Text("OK") }
                    },
                    dismissButton = {
                        TextButton(onClick = { showCalTimePicker = false }) { Text("Cancel") }
                    }
                )
            }

            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Daily Agenda Summary", style = MaterialTheme.typography.bodyMedium)
                    Text(
                        "Post today's calendar events as a notification",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                Switch(checked = calendarEnabled, onCheckedChange = onCalendarEnabledChange)
            }

            if (calendarEnabled) {
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        "Notify daily at %02d:%02d".format(calendarWorkerHour, calendarWorkerMinute),
                        modifier = Modifier.weight(1f),
                        style = MaterialTheme.typography.bodyMedium
                    )
                    OutlinedButton(
                        onClick = { showCalTimePicker = true },
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Text("Change", style = MaterialTheme.typography.labelMedium)
                    }
                }
            }
        }

        // ── Data ───────────────────────────────────────────────
        SettingsSection(title = "Data") {
            OutlinedButton(
                onClick = { showClearConfirm = true },
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                )
            ) {
                Icon(Icons.Default.Delete, null, Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("Clear All Data")
            }
            Spacer(Modifier.height(4.dp))
            Text(
                "Deletes all saved items and chat history from this device.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        // ── About ──────────────────────────────────────────────
        SettingsSection(title = "About") {
            Text("NEXUS", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            Text(
                "Version 0.1.0",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "Edge AI Personal Intelligence — fully on-device, privacy-first.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Spacer(Modifier.height(4.dp))
            Text(
                "No cloud. No telemetry. Your data stays on your device.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }

        Spacer(Modifier.height(32.dp))
    }
}

@Composable
private fun ModelPickerRow(
    label: String,
    subtitle: String,
    currentDisplay: String?,
    onPick: () -> Unit,
    onUnload: () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(
            Icons.Default.Memory,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(10.dp))
        Column(Modifier.weight(1f)) {
            Text(label, fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.bodyMedium)
            Text(
                subtitle,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                currentDisplay ?: "Not configured",
                style = MaterialTheme.typography.bodySmall,
                fontWeight = if (currentDisplay != null) FontWeight.Medium else FontWeight.Normal,
                color = if (currentDisplay != null)
                    MaterialTheme.colorScheme.primary
                else
                    MaterialTheme.colorScheme.error,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
    }
    Spacer(Modifier.height(6.dp))
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedButton(
            onClick = onPick,
            modifier = Modifier.weight(1f),
            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
        ) {
            Icon(Icons.Default.FileOpen, null, Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text(if (currentDisplay != null) "Change" else "Select")
        }
        if (currentDisplay != null) {
            OutlinedButton(
                onClick = onUnload,
                modifier = Modifier.weight(1f),
                colors = ButtonDefaults.outlinedButtonColors(
                    contentColor = MaterialTheme.colorScheme.error
                ),
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
            ) {
                Icon(Icons.Default.Close, null, Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text("Unload")
            }
        }
    }
}

@Composable
private fun SettingsSection(
    title: String,
    content: @Composable ColumnScope.() -> Unit
) {
    Column {
        Text(
            title,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary
        )
        Spacer(Modifier.height(8.dp))
        Card(modifier = Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), content = content)
        }
    }
}
