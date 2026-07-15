package com.nexus.app.features.deepwork

import android.Manifest
import android.app.Activity
import android.app.NotificationManager
import android.app.TimePickerDialog
import android.app.role.RoleManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaPlayer
import android.provider.ContactsContract
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Stop

import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.nexus.app.NexusViewModel
import com.nexus.app.data.db.FocusCallLogEntity
import com.nexus.app.data.db.FocusSessionEntity
import com.nexus.app.data.model.VoicemailInfo
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

@Composable
fun DeepWorkScreen(
    timerState: NexusViewModel.TimerState,
    totalSeconds: Int,
    remainingSeconds: Int,
    debriefMessage: String?,
    isGeneratingDebrief: Boolean,
    sessions: List<FocusSessionEntity>,
    focusModeType: String,
    focusPriorityContacts: Set<String>,
    isOnBreak: Boolean,
    focusEndTime: String,
    onSetFocusDuration: (Long) -> Unit,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onReset: () -> Unit,
    voicemails: List<VoicemailInfo>,
    onSetFocusModeType: (String) -> Unit,
    onAddPriorityContact: (String) -> Unit,
    onRemovePriorityContact: (String) -> Unit,
    onStartBreak: () -> Unit,
    onEndBreak: () -> Unit,
    onDeleteVoicemail: (VoicemailInfo) -> Unit,
    onRefreshVoicemails: () -> Unit,
    focusCallLog: List<FocusCallLogEntity> = emptyList()
) {
    val context = LocalContext.current

    val notifPermLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { /* grant/deny — timer works regardless */ }

    val callScreeningRoleLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { /* user granted or denied the call screening role */ }

    // All runtime permissions the FlowState call companion needs. Requested as
    // ONE RequestMultiplePermissions flow — launching several single-permission
    // dialogs back-to-back makes Android cancel all but the last one.
    val callCompanionPerms = remember {
        listOf(
            Manifest.permission.READ_PHONE_STATE,   // receive PHONE_STATE so the receiver fires
            Manifest.permission.READ_CONTACTS,      // known vs unknown caller routing
            Manifest.permission.SEND_SMS,           // text the caller the focus auto-reply
            Manifest.permission.RECEIVE_SMS         // capture the caller's reply
        )
    }
    var callPermsRefresh by remember { mutableStateOf(0) }
    val missingCallPerms = remember(callPermsRefresh) {
        callCompanionPerms.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
    }
    val callPermsLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) { callPermsRefresh++ }

    LaunchedEffect(Unit) {
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS)
            != PackageManager.PERMISSION_GRANTED
        ) {
            notifPermLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        onRefreshVoicemails()
    }

    val nm = remember { context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager }
    val hasDndAccess by remember { derivedStateOf { nm.isNotificationPolicyAccessGranted } }

    val roleManager = remember { context.getSystemService(Context.ROLE_SERVICE) as RoleManager }
    val hasCallScreeningRole by remember {
        derivedStateOf { roleManager.isRoleHeld(RoleManager.ROLE_CALL_SCREENING) }
    }
    val hasNotificationAccess by remember {
        derivedStateOf {
            NotificationManagerCompat.getEnabledListenerPackages(context).contains(context.packageName)
        }
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        contentPadding = PaddingValues(vertical = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item {
            Text("Deep Work", style = MaterialTheme.typography.headlineSmall)
        }

        // ── Permission banners (only show when idle) ────────────
        if (timerState == NexusViewModel.TimerState.IDLE) {
            if (!hasDndAccess) {
                item {
                    PermissionBanner(
                        text = "Grant DND access so NEXUS can silence notifications during FlowState",
                        actionLabel = "Grant"
                    ) {
                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_POLICY_ACCESS_SETTINGS))
                    }
                }
            }
            if (!hasCallScreeningRole) {
                item {
                    PermissionBanner(
                        text = "Set NEXUS as call screener so it can silence non-priority callers and auto-text them during FlowState",
                        actionLabel = "Enable"
                    ) {
                        val intent = roleManager.createRequestRoleIntent(RoleManager.ROLE_CALL_SCREENING)
                        callScreeningRoleLauncher.launch(intent)
                    }
                }
            }
            if (missingCallPerms.isNotEmpty()) {
                item {
                    PermissionBanner(
                        text = "Grant phone, contacts and SMS permissions so NEXUS can auto-reply to non-priority callers during FlowState",
                        actionLabel = "Grant"
                    ) {
                        callPermsLauncher.launch(missingCallPerms.toTypedArray())
                    }
                }
            }
            if (!hasNotificationAccess) {
                item {
                    PermissionBanner(
                        text = "Grant notification access so NEXUS can read a caller's chat/SMS reply during FlowState",
                        actionLabel = "Grant"
                    ) {
                        context.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS))
                    }
                }
            }
        }

        // ── Timer display ───────────────────────────────────────
        item {
            TimerDisplay(
                remainingSeconds = remainingSeconds,
                totalSeconds = totalSeconds,
                timerState = timerState,
                isOnBreak = isOnBreak
            )
        }

        // ── IDLE: duration picker + mode + contacts ─────────────
        if (timerState == NexusViewModel.TimerState.IDLE) {
            item {
                EndTimePicker(
                    focusEndTime = focusEndTime,
                    onSetFocusDuration = onSetFocusDuration
                )
            }
            item {
                WorkModeToggle(
                    currentMode = focusModeType,
                    onModeSelected = onSetFocusModeType
                )
            }
            item {
                PriorityContactsSection(
                    contacts = focusPriorityContacts,
                    onAdd = onAddPriorityContact,
                    onRemove = onRemovePriorityContact
                )
            }
        }

        // ── Controls ────────────────────────────────────────────
        item {
            Controls(
                timerState = timerState,
                isOnBreak = isOnBreak,
                onStart = onStart,
                onPause = onPause,
                onResume = onResume,
                onStop = onStop,
                onReset = onReset,
                onStartBreak = onStartBreak,
                onEndBreak = onEndBreak
            )
        }

        // ── Debrief (FINISHED only) ─────────────────────────────
        if (timerState == NexusViewModel.TimerState.FINISHED) {
            item {
                DebriefCard(
                    message = debriefMessage,
                    isLoading = isGeneratingDebrief
                )
            }
        }

        // ── Session history ─────────────────────────────────────
        if (sessions.isNotEmpty()) {
            item {
                HorizontalDivider()
                Spacer(Modifier.height(4.dp))
                Text(
                    "Recent Sessions",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            items(sessions.take(10), key = { "session_${it.id}" }) { session ->
                SessionRow(session)
            }
        }

        // ── Focus Call Log ──────────────────────────────────────
        if (focusCallLog.isNotEmpty()) {
            item {
                HorizontalDivider()
                Spacer(Modifier.height(4.dp))
                Text(
                    "FlowState Call Log",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            items(focusCallLog, key = { "call_${it.id}" }) { entry ->
                FocusCallLogRow(entry)
            }
        }

        // ── Voicemails ──────────────────────────────────────────
        if (voicemails.isNotEmpty()) {
            item {
                HorizontalDivider()
                Spacer(Modifier.height(4.dp))
                Text(
                    "FlowState Voicemails",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.fillMaxWidth()
                )
            }
            items(voicemails, key = { it.filePath }) { vm ->
                VoicemailRow(
                    info = vm,
                    onDelete = { onDeleteVoicemail(vm) }
                )
            }
        }

        item { Spacer(Modifier.height(16.dp)) }
    }
}

@Composable
private fun VoicemailRow(info: VoicemailInfo, onDelete: () -> Unit) {
    val dateStr = remember(info.timestamp) {
        SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(info.timestamp))
    }
    var isPlaying by remember { mutableStateOf(false) }
    var player by remember { mutableStateOf<MediaPlayer?>(null) }

    DisposableEffect(info.filePath) {
        onDispose { player?.release(); player = null }
    }

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(info.callerLabel, style = MaterialTheme.typography.bodyMedium)
            Text(dateStr, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        IconButton(onClick = {
            if (isPlaying) {
                player?.stop()
                player?.release()
                player = null
                isPlaying = false
            } else {
                runCatching {
                    player = MediaPlayer().apply {
                        setDataSource(info.filePath)
                        prepare()
                        setOnCompletionListener { isPlaying = false }
                        start()
                    }
                    isPlaying = true
                }
            }
        }) {
            Icon(
                if (isPlaying) Icons.Default.Pause else Icons.Default.PlayArrow,
                if (isPlaying) "Stop" else "Play"
            )
        }
        IconButton(onClick = onDelete) {
            Icon(Icons.Default.Delete, "Delete", modifier = Modifier.size(18.dp),
                tint = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun FocusCallLogRow(entry: FocusCallLogEntity) {
    val dateStr = remember(entry.callTimestamp) {
        SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(entry.callTimestamp))
    }
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text(
                        entry.callerDisplay,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        dateStr,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (entry.callCount > 1) {
                    SuggestionChip(
                        onClick = {},
                        label = { Text("${entry.callCount} calls") }
                    )
                }
            }
            if (entry.processed && entry.transcription != null) {
                Spacer(Modifier.height(8.dp))
                Text(
                    "Transcription:",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    entry.transcription,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 4
                )
            } else if (!entry.processed && entry.voicemailPath != null) {
                Spacer(Modifier.height(4.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    CircularProgressIndicator(
                        Modifier.size(12.dp),
                        strokeWidth = 1.5.dp
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        "Processing...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@Composable
private fun PermissionBanner(text: String, actionLabel: String, onAction: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        )
    ) {
        Row(
            Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text,
                style = MaterialTheme.typography.bodySmall,
                modifier = Modifier.weight(1f),
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Spacer(Modifier.width(8.dp))
            TextButton(onClick = onAction) { Text(actionLabel) }
        }
    }
}

@Composable
private fun WorkModeToggle(currentMode: String, onModeSelected: (String) -> Unit) {
    Column(Modifier.fillMaxWidth()) {
        Text(
            "Work Mode",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(6.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf("computer" to "💻 Computer", "non_computer" to "📋 Non-Computer").forEach { (value, label) ->
                FilterChip(
                    selected = currentMode == value,
                    onClick = { onModeSelected(value) },
                    label = { Text(label) }
                )
            }
        }
        if (currentMode == "computer") {
            Text(
                "Posture + eye check every 15 min · Body break every 45 min",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        } else {
            Text(
                "Body break every 45 min (no eye/posture reminders)",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun PriorityContactsSection(
    contacts: Set<String>,
    onAdd: (String) -> Unit,
    onRemove: (String) -> Unit
) {
    val context = LocalContext.current
    var showManualInput by remember { mutableStateOf(false) }
    var manualInput by remember { mutableStateOf("") }

    val contactPickerLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val uri = result.data?.data ?: return@rememberLauncherForActivityResult
            context.contentResolver.query(
                uri,
                arrayOf(
                    ContactsContract.CommonDataKinds.Phone.DISPLAY_NAME,
                    ContactsContract.CommonDataKinds.Phone.NUMBER
                ),
                null, null, null
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val name = cursor.getString(0) ?: ""
                    val number = cursor.getString(1) ?: ""
                    if (number.isNotBlank()) {
                        val entry = if (name.isNotBlank()) "$name\t$number" else number
                        onAdd(entry)
                    }
                }
            }
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Priority Contacts",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                "These numbers ring through during FlowState session. Unknown callers also ring through. All others get auto-answered with a voicemail greeting.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Button(
                onClick = {
                    contactPickerLauncher.launch(
                        Intent(Intent.ACTION_PICK, ContactsContract.CommonDataKinds.Phone.CONTENT_URI)
                    )
                },
                modifier = Modifier.fillMaxWidth()
            ) {
                Icon(Icons.Default.Add, null, Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("Pick from Contacts")
            }
            TextButton(onClick = { showManualInput = !showManualInput }) {
                Text(if (showManualInput) "Hide manual entry" else "Or enter number manually")
            }
            if (showManualInput) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    OutlinedTextField(
                        value = manualInput,
                        onValueChange = { manualInput = it },
                        placeholder = { Text("Phone number") },
                        modifier = Modifier.weight(1f),
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Phone,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(onDone = {
                            if (manualInput.isNotBlank()) { onAdd(manualInput.trim()); manualInput = "" }
                        })
                    )
                    Spacer(Modifier.width(8.dp))
                    IconButton(
                        onClick = { if (manualInput.isNotBlank()) { onAdd(manualInput.trim()); manualInput = "" } }
                    ) {
                        Icon(Icons.Default.Add, "Add contact")
                    }
                }
            }
            contacts.forEach { entry ->
                val parts = entry.split("\t", limit = 2)
                val displayName = parts[0]
                val displayNumber = if (parts.size == 2) parts[1] else null
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(displayName, style = MaterialTheme.typography.bodyMedium)
                        if (displayNumber != null) {
                            Text(
                                displayNumber,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                    IconButton(onClick = { onRemove(entry) }) {
                        Icon(Icons.Default.Close, "Remove", modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun TimerDisplay(
    remainingSeconds: Int,
    totalSeconds: Int,
    timerState: NexusViewModel.TimerState,
    isOnBreak: Boolean
) {
    val progress = if (totalSeconds > 0) remainingSeconds.toFloat() / totalSeconds.toFloat() else 1f
    val mins = remainingSeconds / 60
    val secs = remainingSeconds % 60

    val trackColor = MaterialTheme.colorScheme.surfaceVariant
    val progressColor = when {
        isOnBreak                                    -> MaterialTheme.colorScheme.secondary
        timerState == NexusViewModel.TimerState.FINISHED -> MaterialTheme.colorScheme.tertiary
        timerState == NexusViewModel.TimerState.PAUSED   -> MaterialTheme.colorScheme.secondary
        else                                             -> MaterialTheme.colorScheme.primary
    }

    Box(contentAlignment = Alignment.Center, modifier = Modifier.size(200.dp)) {
        CircularProgressIndicator(
            progress = { 1f },
            modifier = Modifier.fillMaxSize(),
            color = trackColor,
            strokeWidth = 8.dp
        )
        CircularProgressIndicator(
            progress = { progress },
            modifier = Modifier.fillMaxSize(),
            color = progressColor,
            strokeWidth = 8.dp
        )
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                text = "%02d:%02d".format(mins, secs),
                fontSize = 48.sp,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center
            )
            Text(
                text = when {
                    isOnBreak                                    -> "On Break"
                    timerState == NexusViewModel.TimerState.IDLE     -> "Ready"
                    timerState == NexusViewModel.TimerState.RUNNING  -> "FlowState"
                    timerState == NexusViewModel.TimerState.PAUSED   -> "Paused"
                    timerState == NexusViewModel.TimerState.FINISHED -> "Done!"
                    else                                             -> ""
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun EndTimePicker(
    focusEndTime: String,
    onSetFocusDuration: (Long) -> Unit
) {
    val context = LocalContext.current
    var showTimePicker by remember { mutableStateOf(false) }

    if (showTimePicker) {
        val now = Calendar.getInstance()
        LaunchedEffect(Unit) {
            TimePickerDialog(
                context,
                { _, hour, minute ->
                    val endCal = Calendar.getInstance().apply {
                        set(Calendar.HOUR_OF_DAY, hour)
                        set(Calendar.MINUTE, minute)
                        set(Calendar.SECOND, 0)
                        set(Calendar.MILLISECOND, 0)
                        if (timeInMillis <= System.currentTimeMillis()) add(Calendar.DAY_OF_YEAR, 1)
                    }
                    val durationMs = endCal.timeInMillis - System.currentTimeMillis()
                    onSetFocusDuration(durationMs)
                    showTimePicker = false
                },
                now.get(Calendar.HOUR_OF_DAY),
                now.get(Calendar.MINUTE),
                true
            ).show()
        }
    }

    OutlinedButton(
        onClick = { showTimePicker = true },
        modifier = Modifier.fillMaxWidth()
    ) {
        Icon(Icons.Default.Schedule, contentDescription = null, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(8.dp))
        Text(
            text = if (focusEndTime == "Not set") "Set FlowState end time" else focusEndTime,
            style = MaterialTheme.typography.titleMedium
        )
    }
}

@Composable
private fun Controls(
    timerState: NexusViewModel.TimerState,
    isOnBreak: Boolean,
    onStart: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onStop: () -> Unit,
    onReset: () -> Unit,
    onStartBreak: () -> Unit,
    onEndBreak: () -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        when (timerState) {
            NexusViewModel.TimerState.IDLE -> {
                Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) {
                    Icon(Icons.Default.PlayArrow, null)
                    Spacer(Modifier.width(8.dp))
                    Text("Start Session")
                }
            }
            NexusViewModel.TimerState.RUNNING -> {
                if (isOnBreak) {
                    Button(
                        onClick = onEndBreak,
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.secondary
                        )
                    ) {
                        Text("End Break — Resume FlowState")
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(onClick = onPause, modifier = Modifier.weight(1f)) {
                            Icon(Icons.Default.Pause, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Pause")
                        }
                        OutlinedButton(
                            onClick = onStop,
                            modifier = Modifier.weight(1f),
                            colors = ButtonDefaults.outlinedButtonColors(
                                contentColor = MaterialTheme.colorScheme.error
                            )
                        ) {
                            Icon(Icons.Default.Stop, null, Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Stop")
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OutlinedButton(
                            onClick = onStartBreak,
                            modifier = Modifier.weight(1f)
                        ) { Text("🍽 Food Break") }
                        OutlinedButton(
                            onClick = onStartBreak,
                            modifier = Modifier.weight(1f)
                        ) { Text("🚻 Restroom") }
                    }
                }
            }
            NexusViewModel.TimerState.PAUSED -> {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(onClick = onResume, modifier = Modifier.weight(1f)) {
                        Icon(Icons.Default.PlayArrow, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Resume")
                    }
                    OutlinedButton(
                        onClick = onStop,
                        modifier = Modifier.weight(1f),
                        colors = ButtonDefaults.outlinedButtonColors(
                            contentColor = MaterialTheme.colorScheme.error
                        )
                    ) {
                        Icon(Icons.Default.Stop, null, Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Stop")
                    }
                }
            }
            NexusViewModel.TimerState.FINISHED -> {
                Button(onClick = onReset, modifier = Modifier.fillMaxWidth()) {
                    Text("New Session")
                }
            }
        }
    }
}

@Composable
private fun DebriefCard(message: String?, isLoading: Boolean) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.tertiaryContainer
        )
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(
                "Reflection",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onTertiaryContainer
            )
            Spacer(Modifier.height(8.dp))
            when {
                isLoading -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Generating reflection...",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                    }
                }
                message != null -> {
                    Text(
                        message,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
                else -> {
                    Text(
                        "Session complete — great work!",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onTertiaryContainer
                    )
                }
            }
        }
    }
}

@Composable
private fun SessionRow(session: FocusSessionEntity) {
    val dateStr = remember(session.createdAt) {
        SimpleDateFormat("MMM d, HH:mm", Locale.getDefault()).format(Date(session.createdAt))
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            if (session.completed) "✓" else "◗",
            style = MaterialTheme.typography.bodyMedium,
            color = if (session.completed)
                MaterialTheme.colorScheme.tertiary
            else
                MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.width(24.dp)
        )
        Column(Modifier.weight(1f)) {
            Text(
                "${session.actualMinutes} / ${session.durationMinutes} min",
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                dateStr,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Text(
            if (session.completed) "Complete" else "Stopped",
            style = MaterialTheme.typography.labelSmall,
            color = if (session.completed)
                MaterialTheme.colorScheme.tertiary
            else
                MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}
