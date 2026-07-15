package com.nexus.app.features.library

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.DataObject
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.nexus.app.BuildConfig
import com.nexus.app.data.db.ContentItemEntity
import com.nexus.app.data.model.StudyPlan
import kotlinx.serialization.json.Json
import java.text.SimpleDateFormat
import java.util.Locale

private val json = Json { ignoreUnknownKeys = true }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    items: List<ContentItemEntity>,
    onItemClick: (ContentItemEntity) -> Unit,
    onDeleteItem: (ContentItemEntity) -> Unit,
    recallPipelineStatus: String = ""
) {
    var contextItem by remember { mutableStateOf<ContentItemEntity?>(null) }

    if (contextItem != null) {
        ContextBottomSheet(
            item = contextItem!!,
            onDismiss = { contextItem = null }
        )
    }

    if (items.isEmpty() && recallPipelineStatus.isBlank()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                "No items yet.\nShare a YouTube link or paste a URL to get started.",
                style = MaterialTheme.typography.bodyLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }

    LazyColumn(
        Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Text("Your Library", style = MaterialTheme.typography.headlineSmall)
            Spacer(Modifier.height(8.dp))
        }

        // Dev-only pipeline banner — only visible in debug builds while processing
        if (BuildConfig.DEBUG && recallPipelineStatus.isNotEmpty() && recallPipelineStatus != "DONE") {
            item {
                PipelineStatusBanner(status = recallPipelineStatus)
                Spacer(Modifier.height(8.dp))
            }
        }

        if (items.isEmpty()) return@LazyColumn

        items(items, key = { it.id }) { item ->
            ContentCard(
                item = item,
                onClick = { onItemClick(item) },
                onDelete = { onDeleteItem(item) },
                onShowContext = { contextItem = item }
            )
        }
    }
}

@Composable
private fun PipelineStatusBanner(status: String) {
    val label = when (status) {
        "STEP_HEARING"           -> "Listening — recording voice note..."
        "STEP_WHISPER_DONE"      -> "Whisper done — transcription complete"
        "STEP_VISION_LOADING"    -> "Loading vision model (LFM2.5)..."
        "STEP_VISION_PROCESSING" -> "Analyzing screenshot..."
        "STEP_VISION_DONE"       -> "Vision analysis complete"
        "STEP_STORING"           -> "Saving to database..."
        else                     -> status
    }
    Card(
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.secondaryContainer
        ),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.padding(12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
            Text(
                "[DEV] Recall pipeline: $label",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
        }
    }
}

@Composable
private fun ContentCard(
    item: ContentItemEntity,
    onClick: () -> Unit,
    onDelete: () -> Unit,
    onShowContext: () -> Unit
) {
    Card(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.Top) {
            Column(Modifier.weight(1f)) {
                Text(
                    item.title.ifBlank { item.sourceUrl.take(60) },
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(4.dp))

                val badge = when {
                    item.sourceType == "chat_session" -> "💬 Chat"
                    item.studyPlanJson != null -> "📚 Study Plan"
                    item.summaryJson != null -> "📝 Summary"
                    else -> "📄 Content"
                }
                Text(
                    "$badge · ${item.sourceType}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                if (item.commandType != null) {
                    Spacer(Modifier.height(4.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        SuggestionChip(
                            onClick = onClick,
                            label = {
                                Text(
                                    "From Chat · ${item.commandType}",
                                    style = MaterialTheme.typography.labelSmall
                                )
                            }
                        )
                    }
                }
                if (item.sessionId != null) {
                    val dateStr = remember(item.sessionId) {
                        SimpleDateFormat("MMM d, yyyy", Locale.getDefault())
                            .format(java.util.Date(item.sessionId))
                    }
                    Text(
                        dateStr,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            IconButton(onClick = onShowContext) {
                Icon(Icons.Default.DataObject, "Context", tint = MaterialTheme.colorScheme.primary)
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, "Delete", tint = MaterialTheme.colorScheme.error)
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ContextBottomSheet(
    item: ContentItemEntity,
    onDismiss: () -> Unit
) {
    val ctx = LocalContext.current
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    val contextText = remember(item) { buildContextText(item) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp)
                .padding(bottom = 32.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("Context Data", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text(
                        item.title.ifBlank { item.sourceType }.take(60),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                IconButton(onClick = {
                    val clip = ClipData.newPlainText("NEXUS Context", contextText)
                    (ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(clip)
                }) {
                    Icon(Icons.Default.ContentCopy, "Copy All", tint = MaterialTheme.colorScheme.primary)
                }
            }

            Spacer(Modifier.height(12.dp))
            HorizontalDivider()
            Spacer(Modifier.height(12.dp))

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    contextText,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurface
                )
            }
        }
    }
}

private fun buildContextText(item: ContentItemEntity): String = buildString {
    appendLine("=== ITEM CONTEXT ===")
    appendLine("ID:          ${item.id}")
    appendLine("Source Type: ${item.sourceType}")
    appendLine("Source URL:  ${item.sourceUrl}")
    appendLine("Title:       ${item.title}")
    appendLine("Command:     ${item.commandType ?: "none"}")
    appendLine("Session ID:  ${item.sessionId ?: "none"}")
    appendLine("Created At:  ${SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.getDefault()).format(java.util.Date(item.createdAt))}")

    appendLine()

    if (item.sourceType == "chat_session") {
        appendLine("=== CONVERSATION HISTORY ===")
        val lines = item.extractedText.lines()
        for (line in lines) {
            val formatted = when {
                line.startsWith("User") || line.startsWith("user") -> "[User]: ${line.substringAfter(':').trim()}"
                line.startsWith("Assistant") || line.startsWith("assistant") -> "[NEXUS]: ${line.substringAfter(':').trim()}"
                line.startsWith("System") || line.startsWith("system") -> "[System]: ${line.substringAfter(':').trim()}"
                else -> line
            }
            appendLine(formatted)
        }
    } else {
        appendLine("=== EXTRACTED TEXT (preview) ===")
        appendLine(item.extractedText.take(2000))
        if (item.extractedText.length > 2000) appendLine("... [truncated — ${item.extractedText.length} chars total]")
    }

    item.summaryJson?.let {
        appendLine()
        appendLine("=== SUMMARY JSON ===")
        appendLine(it)
    }

    item.studyPlanJson?.let {
        appendLine()
        appendLine("=== STUDY PLAN JSON ===")
        appendLine(it)
    }
}
