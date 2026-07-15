package com.nexus.app.features.watchlist

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import coil.compose.AsyncImage
import com.nexus.app.R
import com.nexus.app.data.db.WatchlistItemEntity
import com.nexus.app.data.model.WatchlistMetadataPreview
import kotlinx.coroutines.launch

private val TABS = listOf(
    "Movies" to listOf("MOVIE"),
    "Shows" to listOf("SHOW"),
    "Anime" to listOf("ANIME"),
    "Manga" to listOf("MANGA"),
    "Manhwa" to listOf("MANHWA"),
    "Books" to listOf("BOOK"),
    "Games" to listOf("GAME"),
    "Docs" to listOf("DOCUMENTARY")
)

private val STATUS_ORDER = listOf("PLAN_TO", "IN_PROGRESS", "COMPLETED")
private val STATUS_LABELS = mapOf(
    "PLAN_TO" to "Plan to Watch/Read/Play",
    "IN_PROGRESS" to "In Progress",
    "COMPLETED" to "Completed"
)

@Composable
fun WatchlistScreen(
    items: List<WatchlistItemEntity>,
    isResolvingMetadata: Boolean,
    metadataError: String?,
    pendingMetadataPreview: WatchlistMetadataPreview?,
    onSearchMetadata: (String, String) -> Unit,
    onConfirmAdd: () -> Unit,
    onClearPending: () -> Unit,
    onClearError: () -> Unit,
    onUpdateStatus: (WatchlistItemEntity, String) -> Unit,
    onUpdateRating: (Long, Int) -> Unit,
    onUpdateNotes: (Long, String) -> Unit,
    onDelete: (WatchlistItemEntity) -> Unit
) {
    val pagerState = rememberPagerState(pageCount = { TABS.size })
    val scope = rememberCoroutineScope()
    var showAddDialog by remember { mutableStateOf(false) }
    var selectedItem by remember { mutableStateOf<WatchlistItemEntity?>(null) }

    Scaffold(
        floatingActionButton = {
            FloatingActionButton(onClick = { showAddDialog = true }) {
                Icon(Icons.Default.Add, contentDescription = "Add item")
            }
        }
    ) { padding ->
        Column(
            Modifier
                .padding(padding)
                .fillMaxSize()
        ) {
            ScrollableTabRow(selectedTabIndex = pagerState.currentPage) {
                TABS.forEachIndexed { index, (label, _) ->
                    Tab(
                        selected = pagerState.currentPage == index,
                        onClick = { scope.launch { pagerState.animateScrollToPage(index) } },
                        text = { Text(label, maxLines = 1) }
                    )
                }
            }
            HorizontalPager(state = pagerState, modifier = Modifier.fillMaxSize()) { page ->
                val mediaTypes = TABS[page].second
                val pageItems = items.filter { it.mediaType in mediaTypes }
                WatchlistPageContent(items = pageItems, onItemClick = { selectedItem = it })
            }
        }
    }

    if (showAddDialog) {
        AddItemDialog(
            isResolving = isResolvingMetadata,
            metadataError = metadataError,
            pendingPreview = pendingMetadataPreview,
            onSearch = onSearchMetadata,
            onConfirm = {
                onConfirmAdd()
                showAddDialog = false
            },
            onTryAgain = onClearPending,
            onDismiss = {
                onClearPending()
                onClearError()
                showAddDialog = false
            }
        )
    }

    selectedItem?.let { item ->
        WatchlistDetailSheet(
            item = item,
            onDismiss = { selectedItem = null },
            onUpdateStatus = { onUpdateStatus(item, it) },
            onUpdateRating = { onUpdateRating(item.id, it) },
            onUpdateNotes = { onUpdateNotes(item.id, it) },
            onDelete = {
                onDelete(item)
                selectedItem = null
            }
        )
    }
}

@Composable
private fun WatchlistPageContent(
    items: List<WatchlistItemEntity>,
    onItemClick: (WatchlistItemEntity) -> Unit
) {
    if (items.isEmpty()) {
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
            Text(
                "Nothing here yet. Tap + to add.",
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        return
    }
    LazyColumn(
        Modifier.fillMaxSize(),
        contentPadding = PaddingValues(12.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        STATUS_ORDER.forEach { status ->
            val group = items.filter { it.status == status }
            if (group.isNotEmpty()) {
                item {
                    Text(
                        STATUS_LABELS[status] ?: status,
                        style = MaterialTheme.typography.titleSmall,
                        modifier = Modifier.padding(vertical = 4.dp)
                    )
                }
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(group, key = { it.id }) { watchlistItem ->
                            WatchlistCard(item = watchlistItem, onClick = { onItemClick(watchlistItem) })
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun WatchlistCard(item: WatchlistItemEntity, onClick: () -> Unit) {
    Card(
        modifier = Modifier
            .width(110.dp)
            .clickable(onClick = onClick),
        shape = RoundedCornerShape(8.dp)
    ) {
        Column {
            AsyncImage(
                model = item.posterUrl,
                contentDescription = item.title,
                placeholder = painterResource(R.drawable.placeholder_poster),
                error = painterResource(R.drawable.placeholder_poster),
                contentScale = ContentScale.Crop,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(2f / 3f)
            )
            Column(Modifier.padding(6.dp)) {
                Text(
                    item.title,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    style = MaterialTheme.typography.bodySmall,
                    fontWeight = FontWeight.Medium
                )
                if (!item.year.isNullOrBlank()) {
                    Text(
                        item.year,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun AddItemDialog(
    isResolving: Boolean,
    metadataError: String?,
    pendingPreview: WatchlistMetadataPreview?,
    onSearch: (String, String) -> Unit,
    onConfirm: () -> Unit,
    onTryAgain: () -> Unit,
    onDismiss: () -> Unit
) {
    var title by remember { mutableStateOf("") }
    var mediaType by remember { mutableStateOf("MOVIE") }
    val types = listOf("MOVIE", "SHOW", "DOCUMENTARY", "ANIME", "MANGA", "BOOK", "GAME")
    var expanded by remember { mutableStateOf(false) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add to Watchlist") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                when {
                    isResolving -> {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(Modifier.size(24.dp))
                            Spacer(Modifier.width(12.dp))
                            Text("Looking up metadata…")
                        }
                    }
                    pendingPreview != null -> {
                        if (pendingPreview.usedFallback && pendingPreview.fallbackReason != null) {
                            Text(
                                "⚠ ${pendingPreview.fallbackReason}. Results may be limited.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        pendingPreview.posterUrl?.let { url ->
                            AsyncImage(
                                model = url,
                                contentDescription = null,
                                placeholder = painterResource(R.drawable.placeholder_poster),
                                modifier = Modifier
                                    .height(160.dp)
                                    .fillMaxWidth(),
                                contentScale = ContentScale.Fit
                            )
                        }
                        Text(pendingPreview.title, style = MaterialTheme.typography.titleMedium)
                        if (!pendingPreview.year.isNullOrBlank()) {
                            Text(pendingPreview.year, style = MaterialTheme.typography.bodySmall)
                        }
                        if (!pendingPreview.synopsis.isNullOrBlank()) {
                            val synopsis = pendingPreview.synopsis
                            Text(
                                if (synopsis.length > 200) synopsis.take(200) + "…" else synopsis,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    else -> {
                        OutlinedTextField(
                            value = title,
                            onValueChange = { title = it },
                            label = { Text("Title") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (metadataError != null) {
                            Text(
                                metadataError,
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        ExposedDropdownMenuBox(expanded = expanded, onExpandedChange = { expanded = it }) {
                            OutlinedTextField(
                                value = mediaType,
                                onValueChange = {},
                                readOnly = true,
                                label = { Text("Type") },
                                trailingIcon = { ExposedDropdownMenuDefaults.TrailingIcon(expanded) },
                                modifier = Modifier
                                    .menuAnchor()
                                    .fillMaxWidth()
                            )
                            ExposedDropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                                types.forEach { type ->
                                    DropdownMenuItem(
                                        text = { Text(type) },
                                        onClick = { mediaType = type; expanded = false }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        },
        confirmButton = {
            when {
                isResolving -> {}
                pendingPreview != null -> {
                    Button(onClick = onConfirm) { Text("Add to Watchlist") }
                }
                else -> {
                    Button(
                        onClick = { onSearch(title.trim(), mediaType) },
                        enabled = title.isNotBlank()
                    ) { Text("Search") }
                }
            }
        },
        dismissButton = {
            when {
                pendingPreview != null -> TextButton(onClick = onTryAgain) { Text("Try Again") }
                !isResolving -> TextButton(onClick = onDismiss) { Text("Cancel") }
                else -> {}
            }
        }
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun WatchlistDetailSheet(
    item: WatchlistItemEntity,
    onDismiss: () -> Unit,
    onUpdateStatus: (String) -> Unit,
    onUpdateRating: (Int) -> Unit,
    onUpdateNotes: (String) -> Unit,
    onDelete: () -> Unit
) {
    var notes by remember(item.id) { mutableStateOf(item.userNotes) }
    var showDeleteConfirm by remember { mutableStateOf(false) }

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(horizontal = 16.dp)
                .padding(bottom = 32.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item.posterUrl?.let { url ->
                AsyncImage(
                    model = url,
                    contentDescription = null,
                    placeholder = painterResource(R.drawable.placeholder_poster),
                    modifier = Modifier
                        .height(200.dp)
                        .fillMaxWidth(),
                    contentScale = ContentScale.Fit
                )
            }
            Text(item.title, style = MaterialTheme.typography.titleLarge)
            if (!item.year.isNullOrBlank()) {
                Text(
                    item.year,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (!item.synopsis.isNullOrBlank()) {
                Text(item.synopsis, style = MaterialTheme.typography.bodyMedium)
            }

            Text("Status", style = MaterialTheme.typography.labelMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("PLAN_TO" to "Plan to", "IN_PROGRESS" to "In Progress", "COMPLETED" to "Done")
                    .forEach { (value, label) ->
                        FilterChip(
                            selected = item.status == value,
                            onClick = { onUpdateStatus(value) },
                            label = { Text(label) }
                        )
                    }
            }

            Text("Rating", style = MaterialTheme.typography.labelMedium)
            Row {
                (1..5).forEach { star ->
                    TextButton(onClick = { onUpdateRating(star) }) {
                        Text(
                            if (star <= item.userRating) "★" else "☆",
                            style = MaterialTheme.typography.titleLarge
                        )
                    }
                }
            }

            OutlinedTextField(
                value = notes,
                onValueChange = { notes = it },
                label = { Text("Notes") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 2
            )
            TextButton(onClick = { onUpdateNotes(notes) }) { Text("Save Notes") }

            TextButton(
                onClick = { showDeleteConfirm = true },
                colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error)
            ) { Text("Delete") }
        }
    }

    if (showDeleteConfirm) {
        AlertDialog(
            onDismissRequest = { showDeleteConfirm = false },
            title = { Text("Delete \"${item.title}\"?") },
            text = { Text("This cannot be undone.") },
            confirmButton = {
                Button(
                    onClick = onDelete,
                    colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.error)
                ) { Text("Delete") }
            },
            dismissButton = {
                TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") }
            }
        )
    }
}
