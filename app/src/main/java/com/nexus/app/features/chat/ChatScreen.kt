package com.nexus.app.features.chat

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.nexus.app.data.db.GlobalChatMessageEntity
import com.nexus.app.data.model.WatchlistMetadataPreview
import com.nexus.app.features.detail.FormattedText

@Composable
fun ChatScreen(
    isModelLoaded: Boolean,
    isModelLoading: Boolean,
    modelLoadingName: String?,
    messages: List<GlobalChatMessageEntity>,
    isSending: Boolean,
    initialUrl: String,
    streamingMessage: String,
    pendingWatchlistFromChat: WatchlistMetadataPreview?,
    isViewingOldSession: Boolean = false,
    onSendMessage: (String) -> Unit,
    onLoadModel: () -> Unit,
    onViewLibraryItem: (Long) -> Unit,
    onConfirmWatchlist: () -> Unit,
    onCancelWatchlist: () -> Unit,
    onReturnToCurrentSession: () -> Unit = {}
) {
    if (!isModelLoaded) {
        if (isModelLoading) {
            ModelLoadingPrompt(modelLoadingName)
        } else {
            ModelNotLoadedPrompt(onLoadModel)
        }
        return
    }

    var input by remember { mutableStateOf(initialUrl) }
    val listState = rememberLazyListState()

    LaunchedEffect(messages.size, streamingMessage.isNotEmpty(), pendingWatchlistFromChat != null) {
        val extra = (if (streamingMessage.isNotEmpty()) 1 else 0) +
                    (if (pendingWatchlistFromChat != null) 1 else 0)
        val target = messages.size + extra
        if (target > 0) listState.animateScrollToItem(target - 1)
    }

    Scaffold(
        bottomBar = {
            ChatInputBar(
                value = input,
                onValueChange = { input = it },
                enabled = !isSending,
                onSend = {
                    val msg = input.trim()
                    if (msg.isNotBlank()) {
                        onSendMessage(msg)
                        input = ""
                    }
                }
            )
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {
            if (isViewingOldSession) {
                Surface(
                    color = MaterialTheme.colorScheme.tertiaryContainer,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Viewing previous session",
                            Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onTertiaryContainer
                        )
                        TextButton(onClick = onReturnToCurrentSession) {
                            Text("Return to current chat")
                        }
                    }
                }
            }
            if (messages.isEmpty() && streamingMessage.isEmpty()) {
                ChatEmptyState()
            } else {
                LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                items(messages, key = { it.id }) { msg ->
                    ChatBubble(msg = msg, onViewItem = onViewLibraryItem)
                }
                if (streamingMessage.isNotEmpty()) {
                    item(key = "streaming") {
                        StreamingAssistantBubble(streamingMessage)
                    }
                }
                if (pendingWatchlistFromChat != null) {
                    item(key = "watchlist_preview") {
                        WatchlistPreviewCard(
                            preview = pendingWatchlistFromChat,
                            onConfirm = onConfirmWatchlist,
                            onCancel = onCancelWatchlist
                        )
                    }
                }
            }
        }
        }
    }
}

@Composable
private fun ModelNotLoadedPrompt(onLoadModel: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Nexus", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            "Edge AI Personal Intelligence",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(32.dp))
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(Modifier.padding(16.dp)) {
                Text("AI Model Required", style = MaterialTheme.typography.titleMedium)
                Spacer(Modifier.height(8.dp))
                Text("Load a .gguf model file to start chatting.", style = MaterialTheme.typography.bodySmall)
            }
        }
        Spacer(Modifier.height(24.dp))
        Button(onClick = onLoadModel, modifier = Modifier.fillMaxWidth()) {
            Text("Select .gguf Model File")
        }
    }
}

@Composable
private fun ModelLoadingPrompt(modelName: String?) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(32.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Text("Nexus", style = MaterialTheme.typography.headlineLarge)
        Spacer(Modifier.height(8.dp))
        Text(
            "Edge AI Personal Intelligence",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Spacer(Modifier.height(32.dp))
        CircularProgressIndicator()
        Spacer(Modifier.height(16.dp))
        Text(
            "Loading ${modelName ?: "model"}...",
            style = MaterialTheme.typography.bodyMedium
        )
        Text(
            "This takes 10–30 seconds on first boot.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun ChatEmptyState(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(
            "Just type naturally — NEXUS routes it for you.\nTry: \"whats the apple stock price\", \"review of Dune Part Two\",\na link to summarize, or \"remind me tomorrow at 5pm…\"",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(32.dp)
        )
    }
}

@Composable
private fun ChatBubble(
    msg: GlobalChatMessageEntity,
    onViewItem: (Long) -> Unit
) {
    when {
        msg.role == "user" -> UserBubble(msg.content)
        msg.role == "system" && msg.commandType == "warning" -> WarningCard(msg.content)
        msg.role == "assistant" && (msg.commandType == "/order" || msg.commandType == "SUMMARIZE_URL") ->
            OrderConfirmCard(msg, onViewItem)
        else -> AssistantBubble(msg.content)
    }
}

@Composable
private fun UserBubble(text: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
        Surface(
            shape = RoundedCornerShape(16.dp, 4.dp, 16.dp, 16.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
            modifier = Modifier.widthIn(max = 300.dp)
        ) {
            Text(text, modifier = Modifier.padding(12.dp), style = MaterialTheme.typography.bodyMedium)
        }
    }
}

@Composable
private fun AssistantBubble(text: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        Surface(
            shape = RoundedCornerShape(4.dp, 16.dp, 16.dp, 16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.widthIn(max = 320.dp)
        ) {
            FormattedText(text, Modifier.padding(12.dp))
        }
    }
}

@Composable
private fun StreamingAssistantBubble(text: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.Start) {
        Surface(
            shape = RoundedCornerShape(4.dp, 16.dp, 16.dp, 16.dp),
            color = MaterialTheme.colorScheme.surfaceVariant,
            modifier = Modifier.widthIn(max = 320.dp)
        ) {
            Row(
                Modifier.padding(12.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                FormattedText(
                    text.ifBlank { "..." },
                    Modifier.weight(1f)
                )
                Spacer(Modifier.width(6.dp))
                CircularProgressIndicator(
                    modifier = Modifier.size(12.dp),
                    strokeWidth = 1.5.dp
                )
            }
        }
    }
}

@Composable
private fun OrderConfirmCard(msg: GlobalChatMessageEntity, onViewItem: (Long) -> Unit) {
    var synopsisExpanded by remember { mutableStateOf(false) }

    Surface(
        shape = RoundedCornerShape(8.dp),
        color = MaterialTheme.colorScheme.surfaceVariant,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    msg.content,
                    Modifier.weight(1f),
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = FontWeight.Medium
                )
                if (msg.relatedContentSynopsis != null) {
                    TextButton(onClick = { synopsisExpanded = !synopsisExpanded }) {
                        Text(if (synopsisExpanded) "Hide" else "View Synopsis")
                    }
                }
                if (msg.relatedContentItemId != null) {
                    TextButton(onClick = { onViewItem(msg.relatedContentItemId) }) {
                        Text("View")
                    }
                }
            }
            AnimatedVisibility(visible = synopsisExpanded) {
                msg.relatedContentSynopsis?.let { synopsis ->
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = MaterialTheme.colorScheme.surface,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(top = 8.dp)
                    ) {
                        FormattedText(synopsis, Modifier.padding(10.dp))
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchlistPreviewCard(
    preview: WatchlistMetadataPreview,
    onConfirm: () -> Unit,
    onCancel: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                "Add to Watchlist?",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary
            )
            Spacer(Modifier.height(8.dp))
            Row(verticalAlignment = Alignment.Top) {
                if (preview.posterUrl != null) {
                    AsyncImage(
                        model = preview.posterUrl,
                        contentDescription = null,
                        modifier = Modifier.size(width = 56.dp, height = 80.dp),
                        contentScale = ContentScale.Crop
                    )
                    Spacer(Modifier.width(10.dp))
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        buildString {
                            append(preview.title)
                            if (!preview.year.isNullOrBlank()) append(" (${preview.year})")
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold
                    )
                    Text(
                        preview.mediaType,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    if (!preview.synopsis.isNullOrBlank()) {
                        Spacer(Modifier.height(4.dp))
                        Text(
                            preview.synopsis,
                            style = MaterialTheme.typography.bodySmall,
                            maxLines = 3,
                            overflow = TextOverflow.Ellipsis
                        )
                    }
                    if (preview.usedFallback) {
                        Text(
                            "⚠ Web search result — set an API key for richer data",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
                OutlinedButton(onClick = onCancel) {
                    Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Cancel")
                }
                Spacer(Modifier.width(8.dp))
                Button(onClick = onConfirm) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Add to Watchlist")
                }
            }
        }
    }
}

@Composable
private fun WarningCard(text: String) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer)
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text(text, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun ChatInputBar(
    value: String,
    onValueChange: (String) -> Unit,
    enabled: Boolean,
    onSend: () -> Unit
) {
    Surface(tonalElevation = 3.dp) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                modifier = Modifier.weight(1f),
                placeholder = {
                    Text(
                        "Ask anything — prices, reviews, links, reminders…",
                        style = MaterialTheme.typography.bodySmall
                    )
                },
                maxLines = 4,
                enabled = enabled
            )
            Spacer(Modifier.width(8.dp))
            IconButton(onClick = onSend, enabled = enabled && value.isNotBlank()) {
                Icon(Icons.Default.Send, contentDescription = "Send")
            }
        }
    }
}
