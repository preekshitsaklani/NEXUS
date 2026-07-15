package com.nexus.app.features.detail

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import com.nexus.app.data.db.ChatMessageEntity
import com.nexus.app.data.db.ContentItemEntity
import com.nexus.app.data.model.ContentSummary
import com.nexus.app.data.model.StudyPlan
import kotlinx.serialization.json.Json

private val json = Json { ignoreUnknownKeys = true }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DetailScreen(
    item: ContentItemEntity,
    chatMessages: List<ChatMessageEntity>,
    isChatting: Boolean,
    onBack: () -> Unit,
    onSendMessage: (String) -> Unit,
    onViewInChat: (() -> Unit)? = null
) {
    BackHandler(onBack = onBack)

    var question by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    LaunchedEffect(chatMessages.size, isChatting) {
        val total = listState.layoutInfo.totalItemsCount
        if (total > 0) listState.animateScrollToItem(total - 1)
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text(item.title, maxLines = 1, overflow = TextOverflow.Ellipsis)
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, "Back")
                    }
                }
            )
        },
        bottomBar = {
            ChatInput(
                value = question,
                onValueChange = { question = it },
                onSend = {
                    if (question.isNotBlank() && !isChatting) {
                        onSendMessage(question.trim())
                        question = ""
                    }
                },
                isChatting = isChatting
            )
        }
    ) { padding ->
        LazyColumn(
            state = listState,
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .padding(horizontal = 16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(vertical = 12.dp)
        ) {
            item { SourceHeader(item) }

            if (item.commandType != null) {
                item { FromChatSection(item = item, onViewInChat = onViewInChat) }
            }

            when {
                item.sourceType == "chat_session" -> item { ChatSessionSection(item.extractedText) }
                item.studyPlanJson != null -> item { StudyPlanSection(item.studyPlanJson) }
                item.summaryJson != null   -> item { SummarySection(item.summaryJson) }
            }

            item {
                Spacer(Modifier.height(8.dp))
                HorizontalDivider()
                Spacer(Modifier.height(4.dp))
                Text(
                    "Ask Questions",
                    style = MaterialTheme.typography.titleSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                Spacer(Modifier.height(4.dp))
            }

            if (chatMessages.isEmpty()) {
                item {
                    Text(
                        "Ask anything about this content.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            items(chatMessages, key = { it.id }) { msg ->
                MessageBubble(msg)
            }

            if (isChatting) {
                item {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp)
                        Spacer(Modifier.width(8.dp))
                        Text("Thinking...", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun SourceHeader(item: ContentItemEntity) {
    val badge = when {
        item.sourceType == "chat_session" -> "💬 Chat"
        item.studyPlanJson != null -> "📚 Study Plan"
        item.summaryJson != null   -> "📝 Summary"
        else                       -> "📄 Content"
    }
    Text(
        "$badge · ${item.sourceType}",
        style = MaterialTheme.typography.labelMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant
    )
    if (item.sourceUrl.isNotBlank()) {
        Text(
            item.sourceUrl.take(72),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.primary
        )
    }
    Spacer(Modifier.height(8.dp))
}

@Composable
private fun StudyPlanSection(studyPlanJson: String) {
    val plan = remember(studyPlanJson) {
        runCatching { json.decodeFromString<StudyPlan>(studyPlanJson) }.getOrNull()
    }

    if (plan == null) {
        Card(Modifier.fillMaxWidth()) {
            Text(studyPlanJson, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
        }
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(plan.title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Text(
            "${plan.total_days}-day ${plan.difficulty} plan",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        plan.tasks.forEach { task ->
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(Modifier.padding(12.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            "Day ${task.day}",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.primary
                        )
                        Text(
                            "${task.duration_minutes} min",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(task.topic, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    task.learning_objectives.forEach { obj ->
                        Text("• $obj", style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

@Composable
private fun SummarySection(summaryJson: String) {
    val summary = remember(summaryJson) {
        runCatching { json.decodeFromString<ContentSummary>(summaryJson) }.getOrNull()
    }

    if (summary == null) {
        Card(Modifier.fillMaxWidth()) {
            Text(summaryJson, Modifier.padding(12.dp), style = MaterialTheme.typography.bodySmall)
        }
        return
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(summary.headline, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
        ) {
            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Key Points", style = MaterialTheme.typography.labelLarge)
                summary.key_points.forEach { point ->
                    Text("• $point", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

private fun buildSynopsis(item: ContentItemEntity): String {
    if (item.sourceType == "chat_session") {
        val blocks = item.extractedText.split("\n\n")
        val userMsgs = blocks.filter { it.trim().startsWith("User") }
        val topics = userMsgs.take(3).map { it.substringAfter(": ").take(50) }
        val count = blocks.count { it.trim().startsWith("User") || it.trim().startsWith("Assistant") }
        return buildString {
            append("$count messages")
            if (topics.isNotEmpty()) append(". Topics: ${topics.joinToString("; ")}")
        }
    }
    if (item.commandType == "/order-ask") {
        val parts = item.title.split(" — ", limit = 2)
        val title = parts.getOrElse(0) { item.title }
        val question = parts.getOrElse(1) { "General inquiry" }
        return "Asked about \"$title\": $question"
    }
    if (item.commandType == "/order") {
        return "Processed content: ${item.title.take(100)}"
    }
    return item.extractedText.lines().take(2).joinToString(" ").take(200)
}

@Composable
private fun ChatSessionSection(convText: String) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            "Conversation",
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        convText.split("\n\n").forEach { block ->
            val trimmed = block.trim()
            when {
                // /order-ask user prompt — show as highlighted compact card
                trimmed.startsWith("User [/order-ask]: ") || trimmed.startsWith("User [/order]: ") -> {
                    val cmdTag = if ("/order-ask" in trimmed) "/order-ask" else "/order"
                    val text = trimmed.substringAfter("]: ")
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.secondaryContainer
                        )
                    ) {
                        Column(Modifier.padding(10.dp)) {
                            Text(
                                cmdTag,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.primary,
                                fontWeight = FontWeight.Bold
                            )
                            Text(text, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                // /order-ask or /order assistant response — show collapsed
                trimmed.startsWith("Assistant [/order-ask]: ") || trimmed.startsWith("Assistant [/order]: ") -> {
                    val text = trimmed.substringAfter("]: ")
                    var expanded by remember { mutableStateOf(false) }
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Column(Modifier.padding(10.dp)) {
                            if (expanded) {
                                FormattedText(text)
                            } else {
                                Text(
                                    text.take(120) + if (text.length > 120) "..." else "",
                                    style = MaterialTheme.typography.bodySmall,
                                    maxLines = 2
                                )
                            }
                            TextButton(onClick = { expanded = !expanded }) {
                                Text(if (expanded) "Collapse" else "Show full response")
                            }
                        }
                    }
                }
                // Regular user message (plain or legacy format)
                trimmed.startsWith("User: ") || trimmed.startsWith("User [plain]: ") -> {
                    val text = trimmed.substringAfter(": ")
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                        Card(
                            modifier = Modifier.widthIn(max = 280.dp),
                            colors = CardDefaults.cardColors(
                                containerColor = MaterialTheme.colorScheme.primaryContainer
                            )
                        ) {
                            Text(text, Modifier.padding(10.dp), style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                }
                trimmed.startsWith("Assistant: ") || trimmed.startsWith("Assistant [plain]: ") -> {
                    val text = trimmed.substringAfter(": ")
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        FormattedText(text, Modifier.padding(10.dp))
                    }
                }
                trimmed.startsWith("System") -> {
                    // System/warning messages
                    val text = trimmed.substringAfter(": ")
                    Card(
                        modifier = Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(
                            containerColor = MaterialTheme.colorScheme.tertiaryContainer
                        )
                    ) {
                        Text(text, Modifier.padding(10.dp), style = MaterialTheme.typography.bodySmall)
                    }
                }
                trimmed.isNotBlank() -> {
                    Text(trimmed, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }
        }
    }
}

@Composable
private fun MessageBubble(msg: ChatMessageEntity) {
    val isUser = msg.role == "user"
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = if (isUser) Arrangement.End else Arrangement.Start
    ) {
        Card(
            modifier = if (isUser) Modifier.widthIn(max = 280.dp) else Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(
                containerColor = if (isUser)
                    MaterialTheme.colorScheme.primaryContainer
                else
                    MaterialTheme.colorScheme.surfaceVariant
            )
        ) {
            if (isUser) {
                Text(msg.message, Modifier.padding(10.dp), style = MaterialTheme.typography.bodyMedium)
            } else {
                FormattedText(msg.message, Modifier.padding(10.dp))
            }
        }
    }
}

@Composable
private fun FromChatSection(item: ContentItemEntity, onViewInChat: (() -> Unit)?) {
    var synopsisExpanded by remember { mutableStateOf(false) }
    val synopsis = remember(item) {
        buildSynopsis(item)
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
    ) {
        Column(Modifier.padding(12.dp)) {
            Text(
                "From Chat · ${item.commandType}",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSecondaryContainer
            )
            Spacer(Modifier.height(6.dp))
            Text(
                item.title,
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold
            )
            Spacer(Modifier.height(8.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (onViewInChat != null) {
                    OutlinedButton(onClick = onViewInChat) {
                        Text("View in Chat")
                    }
                }
                TextButton(onClick = { synopsisExpanded = !synopsisExpanded }) {
                    Text(if (synopsisExpanded) "Hide Synopsis" else "View Synopsis")
                }
            }
            AnimatedVisibility(visible = synopsisExpanded) {
                Surface(
                    shape = MaterialTheme.shapes.small,
                    color = MaterialTheme.colorScheme.surface,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 8.dp)
                ) {
                    Text(
                        synopsis,
                        modifier = Modifier.padding(10.dp),
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

@Composable
internal fun FormattedText(text: String, modifier: Modifier = Modifier) {
    Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(2.dp)) {
        text.lines().forEach { rawLine ->
            val line = rawLine.trimEnd()
            when {
                line.startsWith("### ") -> Text(
                    inlineMarkdown(line.drop(4)),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                line.startsWith("## ") -> Text(
                    inlineMarkdown(line.drop(3)),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold
                )
                line.startsWith("# ") -> Text(
                    inlineMarkdown(line.drop(2)),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold
                )
                line.startsWith("- ") || line.startsWith("* ") || line.startsWith("• ") -> {
                    Row(Modifier.fillMaxWidth()) {
                        Text(
                            "•",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.width(20.dp)
                        )
                        Text(
                            inlineMarkdown(line.drop(2)),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                line.matches(Regex("^\\d+\\.\\s+.*")) -> {
                    val num = line.substringBefore('.')
                    val content = line.substringAfter(". ").trimStart()
                    Row(Modifier.fillMaxWidth()) {
                        Text(
                            "$num.",
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.width(28.dp)
                        )
                        Text(
                            inlineMarkdown(content),
                            style = MaterialTheme.typography.bodyMedium,
                            modifier = Modifier.weight(1f)
                        )
                    }
                }
                line.isBlank() -> Spacer(Modifier.height(4.dp))
                else -> Text(inlineMarkdown(line), style = MaterialTheme.typography.bodyMedium)
            }
        }
    }
}

internal fun inlineMarkdown(text: String) = buildAnnotatedString {
    // Split on ** for bold, then handle *italic* within plain segments
    val boldParts = text.split("**")
    boldParts.forEachIndexed { bi, part ->
        if (bi % 2 == 1) {
            withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append(part) }
        } else {
            val italicParts = part.split(Regex("(?<![*])[*](?![*])"))
            italicParts.forEachIndexed { ii, chunk ->
                if (ii % 2 == 1) withStyle(SpanStyle(fontStyle = FontStyle.Italic)) { append(chunk) }
                else append(chunk)
            }
        }
    }
}

@Composable
private fun ChatInput(
    value: String,
    onValueChange: (String) -> Unit,
    onSend: () -> Unit,
    isChatting: Boolean
) {
    Surface(shadowElevation = 4.dp, tonalElevation = 2.dp) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 12.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = value,
                onValueChange = onValueChange,
                placeholder = { Text("Ask about this content...") },
                modifier = Modifier.weight(1f),
                enabled = !isChatting,
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { onSend() })
            )
            Spacer(Modifier.width(8.dp))
            IconButton(onClick = onSend, enabled = !isChatting && value.isNotBlank()) {
                if (isChatting) {
                    CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                } else {
                    Icon(Icons.AutoMirrored.Filled.Send, "Send")
                }
            }
        }
    }
}
