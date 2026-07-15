package com.nexus.app.features.privacy

import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nexus.app.NexusViewModel
import com.nexus.app.data.db.LinkScanEntity
import com.nexus.app.data.db.ContentItemEntity
import com.nexus.app.data.db.FocusSessionEntity
import com.nexus.app.data.db.FoodLogEntity
import com.nexus.app.data.db.WatchlistItemEntity
import com.nexus.app.data.model.LinkScanResult
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val ColorSafe       = Color(0xFF22C55E)
private val ColorSuspicious = Color(0xFFF59E0B)
private val ColorDangerous  = Color(0xFFEF4444)
private val ColorSafeBg     = Color(0xFF052E16)
private val ColorSuspBg     = Color(0xFF451A03)
private val ColorDangBg     = Color(0xFF450A0A)

@Composable
fun PrivacyScreen(
    scanResult: LinkScanResult?,
    isScanning: Boolean,
    scanError: String?,
    scanHistory: List<LinkScanEntity>,
    libraryItems: List<ContentItemEntity>,
    focusSessions: List<FocusSessionEntity>,
    foodLogCount: Int,
    watchlistItems: List<WatchlistItemEntity>,
    currentIp: String?,
    ipLoading: Boolean,
    orbotInstalled: Boolean,
    orbotRunning: Boolean,
    macStatus: NexusViewModel.MacStatus,
    onScanUrl: (String) -> Unit,
    onClearScan: () -> Unit,
    onClearError: () -> Unit,
    onFetchIp: () -> Unit,
    onCheckOrbot: () -> Unit,
    onHopIp: () -> Unit,
    onRefreshMac: () -> Unit,
) {
    val context = LocalContext.current
    var urlInput by remember { mutableStateOf("") }
    var showRedirectChain by remember(scanResult) { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }

    // Fetch IP and check Orbot on first composition
    LaunchedEffect(Unit) {
        onFetchIp()
        onCheckOrbot()
        onRefreshMac()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(top = 16.dp, bottom = 32.dp)
    ) {

        // ── Header ──────────────────────────────────────────────────
        item {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Icon(
                    Icons.Default.Security,
                    contentDescription = null,
                    modifier = Modifier.size(32.dp),
                    tint = MaterialTheme.colorScheme.primary
                )
                Spacer(Modifier.width(12.dp))
                Column {
                    Text("Privacy Shield", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    Text(
                        "All analysis runs on your device. Nothing leaves your phone.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }

        // ── Link Scanner ─────────────────────────────────────────────
        item {
            SectionCard(title = "Link Scanner", icon = Icons.Default.Link) {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text(
                        "Paste any link to analyze it for phishing, typosquatting, SSL issues, redirect hijacking, and domain spoofing — before you open it.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedTextField(
                        value = urlInput,
                        onValueChange = { urlInput = it },
                        modifier = Modifier.fillMaxWidth(),
                        placeholder = { Text("https://example.com or paste link here") },
                        singleLine = true,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = {
                            if (urlInput.isNotBlank()) onScanUrl(urlInput)
                        }),
                        trailingIcon = {
                            if (urlInput.isNotBlank()) {
                                IconButton(onClick = { urlInput = ""; onClearScan() }) {
                                    Icon(Icons.Default.Clear, contentDescription = "Clear")
                                }
                            }
                        }
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = {
                                val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                                val clip = clipboard.primaryClip?.getItemAt(0)?.coerceToText(context)?.toString()
                                if (!clip.isNullOrBlank()) urlInput = clip
                            },
                            modifier = Modifier.weight(1f)
                        ) {
                            Icon(Icons.Default.ContentPaste, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Paste")
                        }
                        Button(
                            onClick = { onScanUrl(urlInput) },
                            enabled = urlInput.isNotBlank() && !isScanning,
                            modifier = Modifier.weight(1f)
                        ) {
                            if (isScanning) {
                                CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp, color = Color.White)
                                Spacer(Modifier.width(8.dp))
                                Text("Scanning…")
                            } else {
                                Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Scan")
                            }
                        }
                    }
                }
            }
        }

        // ── Error ────────────────────────────────────────────────────
        if (scanError != null) {
            item {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF450A0A)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        Modifier.padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Icon(Icons.Default.ErrorOutline, contentDescription = null, tint = ColorDangerous)
                        Spacer(Modifier.width(8.dp))
                        Text(scanError, color = ColorDangerous, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        IconButton(onClick = onClearError) {
                            Icon(Icons.Default.Close, contentDescription = null, tint = ColorDangerous)
                        }
                    }
                }
            }
        }

        // ── Scan Result ───────────────────────────────────────────────
        if (scanResult != null) {
            item {
                ScanResultCard(
                    result = scanResult,
                    showRedirectChain = showRedirectChain,
                    onToggleChain = { showRedirectChain = !showRedirectChain },
                    onOpenSecureBrowser = {
                        val intent = Intent(context, SecureWebViewActivity::class.java)
                            .putExtra("url", scanResult.finalUrl.ifBlank { scanResult.originalUrl })
                            .putExtra("auto_shield", true)
                        context.startActivity(intent)
                    }
                )
            }
        }

        // ── IP Address Hopper ─────────────────────────────────────────
        item {
            IpAddressHopperCard(
                currentIp = currentIp,
                ipLoading = ipLoading,
                orbotInstalled = orbotInstalled,
                orbotRunning = orbotRunning,
                onFetchIp = onFetchIp,
                onHopIp = onHopIp,
                onCheckOrbot = onCheckOrbot,
                context = context,
            )
        }

        // ── MAC Address Status ───────────────────────────────────────
        item {
            MacAddressCard(
                macStatus = macStatus,
                onRefresh = onRefreshMac,
            )
        }

        // ── Privacy Dashboard ─────────────────────────────────────────
        item {
            PrivacyDashboard(
                libraryItems = libraryItems,
                focusSessions = focusSessions,
                foodLogCount = foodLogCount,
                watchlistItems = watchlistItems,
            )
        }

        // ── Scan History ──────────────────────────────────────────────
        if (scanHistory.isNotEmpty()) {
            item {
                SectionCard(
                    title = "Recent Scans (${scanHistory.size})",
                    icon = Icons.Default.History,
                    trailing = {
                        TextButton(onClick = { showHistory = !showHistory }) {
                            Text(if (showHistory) "Hide" else "Show")
                        }
                    }
                ) {
                    AnimatedVisibility(visible = showHistory, enter = expandVertically(), exit = shrinkVertically()) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            scanHistory.take(20).forEach { scan ->
                                ScanHistoryRow(scan)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun IpAddressHopperCard(
    currentIp: String?,
    ipLoading: Boolean,
    orbotInstalled: Boolean,
    orbotRunning: Boolean,
    onFetchIp: () -> Unit,
    onHopIp: () -> Unit,
    onCheckOrbot: () -> Unit,
    context: Context,
) {
    SectionCard(title = "IP Address Hopper", icon = Icons.Default.PublicOff) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {

            // Current IP display
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (orbotRunning) ColorSafeBg else MaterialTheme.colorScheme.surfaceVariant,
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            if (orbotRunning) Icons.Default.Shield else Icons.Default.Public,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = if (orbotRunning) ColorSafe else MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (ipLoading) "Fetching…" else currentIp ?: "Tap to check",
                                style = MaterialTheme.typography.bodyMedium,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = if (orbotRunning) ColorSafe else MaterialTheme.colorScheme.onSurface
                            )
                            Text(
                                if (orbotRunning) "Tor exit node" else "Your visible IP",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (orbotRunning) ColorSafe.copy(alpha = 0.7f) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }

                IconButton(onClick = onFetchIp, enabled = !ipLoading) {
                    if (ipLoading) {
                        CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Default.Refresh, contentDescription = "Refresh IP")
                    }
                }
            }

            // Orbot status
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    Modifier.padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Box(
                        Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    orbotRunning -> ColorSafe
                                    orbotInstalled -> ColorSuspicious
                                    else -> ColorDangerous
                                }
                            )
                    )
                    Text(
                        when {
                            orbotRunning -> "Orbot connected — traffic routed via Tor"
                            orbotInstalled -> "Orbot installed but not running"
                            else -> "Orbot not installed — IP is not masked"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.weight(1f)
                    )
                    TextButton(onClick = onCheckOrbot, contentPadding = PaddingValues(horizontal = 8.dp)) {
                        Text("Check", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }

            // Action buttons
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (!orbotInstalled) {
                    OutlinedButton(
                        onClick = {
                            val intent = Intent(Intent.ACTION_VIEW, android.net.Uri.parse("market://details?id=org.torproject.android"))
                                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                            runCatching { context.startActivity(intent) }.onFailure {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, android.net.Uri.parse("https://play.google.com/store/apps/details?id=org.torproject.android"))
                                        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                                )
                            }
                        },
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.GetApp, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Install Orbot")
                    }
                } else {
                    Button(
                        onClick = onHopIp,
                        enabled = orbotRunning && !ipLoading,
                        modifier = Modifier.weight(1f)
                    ) {
                        Icon(Icons.Default.Shuffle, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("New Circuit")
                    }
                }
                OutlinedButton(
                    onClick = {
                        val intent = Intent(context, SecureWebViewActivity::class.java)
                            .putExtra("url", "https://check.torproject.org")
                        context.startActivity(intent)
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Default.OpenInBrowser, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("Tor Check")
                }
            }
        }
    }
}

@Composable
private fun MacAddressCard(
    macStatus: NexusViewModel.MacStatus,
    onRefresh: () -> Unit,
) {
    SectionCard(title = "MAC Address", icon = Icons.Default.Wifi) {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {

            Row(
                verticalAlignment = Alignment.CenterVertically,
                modifier = Modifier.fillMaxWidth()
            ) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = if (macStatus.wifiMacRandomized) ColorSafeBg else ColorDangBg,
                    modifier = Modifier.weight(1f)
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(
                            if (macStatus.wifiMacRandomized) Icons.Default.ShuffleOn else Icons.Default.Warning,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                            tint = if (macStatus.wifiMacRandomized) ColorSafe else ColorDangerous
                        )
                        Column {
                            Text(
                                macStatus.macAddress,
                                style = MaterialTheme.typography.bodyMedium,
                                fontFamily = FontFamily.Monospace,
                                fontWeight = FontWeight.Bold,
                                color = if (macStatus.wifiMacRandomized) ColorSafe else ColorDangerous
                            )
                            Text(
                                if (macStatus.wifiMacRandomized) "Per-network randomization active" else "Not randomized",
                                style = MaterialTheme.typography.labelSmall,
                                color = if (macStatus.wifiMacRandomized) ColorSafe.copy(alpha = 0.7f) else ColorDangerous.copy(alpha = 0.7f)
                            )
                        }
                    }
                }
                IconButton(onClick = onRefresh) {
                    Icon(Icons.Default.Refresh, contentDescription = "Refresh")
                }
            }

            Text(
                macStatus.explanation,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
private fun ScanResultCard(
    result: LinkScanResult,
    showRedirectChain: Boolean,
    onToggleChain: () -> Unit,
    onOpenSecureBrowser: () -> Unit,
) {
    val (riskColor, riskBg, riskLabel) = when (result.riskLevel) {
        "dangerous"  -> Triple(ColorDangerous, ColorDangBg, "DANGEROUS")
        "suspicious" -> Triple(ColorSuspicious, ColorSuspBg, "SUSPICIOUS")
        else         -> Triple(ColorSafe, ColorSafeBg, "SAFE")
    }

    Card(
        modifier = Modifier
            .fillMaxWidth()
            .border(1.5.dp, riskColor, RoundedCornerShape(12.dp)),
        colors = CardDefaults.cardColors(containerColor = riskBg),
        shape = RoundedCornerShape(12.dp)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {

            // Risk header
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(riskColor)
                )
                Spacer(Modifier.width(8.dp))
                Text(riskLabel, color = riskColor, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Spacer(Modifier.weight(1f))
                Text("${result.riskScore}/100", color = riskColor, fontWeight = FontWeight.Bold, fontSize = 18.sp)
            }

            // URL summary
            Text(
                result.originalUrl,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis
            )
            if (result.domainChanged) {
                Text(
                    "Final: ${result.finalUrl}",
                    style = MaterialTheme.typography.bodySmall,
                    fontFamily = FontFamily.Monospace,
                    color = ColorDangerous,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
            }

            HorizontalDivider(color = riskColor.copy(alpha = 0.3f))

            // Quick facts row
            Row(horizontalArrangement = Arrangement.spacedBy(16.dp)) {
                QuickFact(
                    icon = if (result.sslValid) Icons.Default.Lock else Icons.Default.LockOpen,
                    label = if (result.sslValid) "SSL OK" else "No SSL",
                    color = if (result.sslValid) ColorSafe else ColorDangerous
                )
                QuickFact(
                    icon = Icons.Default.Repeat,
                    label = "${result.redirectCount} redirect${if (result.redirectCount != 1) "s" else ""}",
                    color = if (result.redirectCount > 3) ColorDangerous else MaterialTheme.colorScheme.onSurface
                )
                if (result.isUrlShortener) {
                    QuickFact(
                        icon = Icons.Default.LinkOff,
                        label = "Shortener",
                        color = ColorSuspicious
                    )
                }
            }

            // Flags
            if (result.flags.isNotEmpty()) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Findings", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    result.flags.forEach { flag ->
                        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(14.dp).padding(top = 2.dp), tint = riskColor)
                            Text(flag, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurface)
                        }
                    }
                }
            } else {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(Icons.Default.CheckCircle, contentDescription = null, modifier = Modifier.size(16.dp), tint = ColorSafe)
                    Text("No suspicious patterns detected", style = MaterialTheme.typography.bodySmall, color = ColorSafe)
                }
            }

            // Redirect chain toggle
            if (result.redirectChain.size > 1) {
                TextButton(
                    onClick = onToggleChain,
                    contentPadding = PaddingValues(0.dp),
                ) {
                    Icon(
                        if (showRedirectChain) Icons.Default.ExpandLess else Icons.Default.ExpandMore,
                        contentDescription = null, modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("Redirect chain (${result.redirectChain.size} hops)", style = MaterialTheme.typography.labelMedium)
                }
                AnimatedVisibility(visible = showRedirectChain, enter = expandVertically(), exit = shrinkVertically()) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(MaterialTheme.colorScheme.surface.copy(alpha = 0.4f))
                            .padding(10.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp)
                    ) {
                        result.redirectChain.forEachIndexed { idx, hop ->
                            Row(verticalAlignment = Alignment.Top) {
                                Text("${idx + 1}.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.width(20.dp))
                                Text(hop, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            // Secure browser button
            Button(
                onClick = onOpenSecureBrowser,
                modifier = Modifier.fillMaxWidth(),
                colors = ButtonDefaults.buttonColors(
                    containerColor = if (result.riskLevel == "dangerous") Color(0xFF7F1D1D) else MaterialTheme.colorScheme.primary
                )
            ) {
                Icon(Icons.Default.ShieldMoon, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text(
                    if (result.riskLevel == "dangerous")
                        "Open in Secure Browser (High Risk!)"
                    else
                        "Open in Secure Browser"
                )
            }
        }
    }
}

@Composable
private fun PrivacyDashboard(
    libraryItems: List<ContentItemEntity>,
    focusSessions: List<FocusSessionEntity>,
    foodLogCount: Int,
    watchlistItems: List<WatchlistItemEntity>,
) {
    SectionCard(title = "Your Data, Your Device", icon = Icons.Default.AdminPanelSettings) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {

            Text(
                "Every piece of data NEXUS handles lives solely on your phone. Here's what you've kept out of the cloud:",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )

            // Stats grid
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                PrivacyStat("Library", "${libraryItems.size}", "items", Modifier.weight(1f))
                PrivacyStat("Focus", "${focusSessions.size}", "sessions", Modifier.weight(1f))
                PrivacyStat("Meals", "$foodLogCount", "logged", Modifier.weight(1f))
                PrivacyStat("Watchlist", "${watchlistItems.size}", "items", Modifier.weight(1f))
            }

            HorizontalDivider()

            Text("What data companies & hackers want — stored only here:", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium)

            val protectedDataPoints = listOf(
                Triple(Icons.Default.Chat,          "AI Conversations",          "Your questions, interests, and thought patterns"),
                Triple(Icons.Default.FitnessCenter,  "Health & Fitness",          "Weight, diet, exercise habits"),
                Triple(Icons.Default.Timer,          "Productivity Patterns",     "When you work, how long, your focus sessions"),
                Triple(Icons.Default.Bookmarks,      "Media Preferences",         "Movies, shows, games you like"),
                Triple(Icons.Default.Email,          "Email Content",             "Subjects, senders, reading habits (if Gmail enabled)"),
                Triple(Icons.Default.CameraAlt,      "Screenshots & Content",     "Text from images you've indexed"),
                Triple(Icons.Default.CalendarMonth,  "Schedule & Calendar",       "Your appointments and commitments"),
                Triple(Icons.Default.LocalHospital,  "Nutrition & Body Data",     "Calorie intake, macros, physical measurements"),
            )

            protectedDataPoints.forEach { (icon, title, desc) ->
                Row(
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                        modifier = Modifier.size(32.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                        }
                    }
                    Column(Modifier.weight(1f)) {
                        Text(title, fontWeight = FontWeight.Medium, style = MaterialTheme.typography.bodySmall)
                        Text(desc, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = ColorSafeBg
                    ) {
                        Text(
                            "Device Only",
                            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = ColorSafe
                        )
                    }
                }
            }

            // What cloud AIs would have leaked
            HorizontalDivider()
            Surface(
                shape = RoundedCornerShape(8.dp),
                color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Icon(Icons.Default.CloudOff, contentDescription = null, modifier = Modifier.size(16.dp), tint = ColorSafe)
                        Text("If you had used a cloud AI instead:", fontWeight = FontWeight.SemiBold, style = MaterialTheme.typography.labelMedium)
                    }
                    val leakedItems = buildList {
                        if (libraryItems.isNotEmpty()) add("${libraryItems.size} library items (URLs, transcripts, summaries) sent to servers")
                        if (focusSessions.isNotEmpty()) add("${focusSessions.size} focus session records — your work schedule exposed")
                        if (foodLogCount > 0) add("$foodLogCount food log entries — your diet and health habits sold to advertisers")
                        if (watchlistItems.isNotEmpty()) add("${watchlistItems.size} watchlist entries — your entertainment profile monetized")
                        add("Every chat message stored on remote servers, mined for training data")
                        add("Your device model, OS version, and usage patterns collected")
                    }
                    leakedItems.forEach { item ->
                        Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Icon(Icons.Default.Block, contentDescription = null, modifier = Modifier.size(12.dp).padding(top = 2.dp), tint = ColorDangerous)
                            Text(item, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(
                        "NEXUS sends none of this. Zero.",
                        fontWeight = FontWeight.Bold,
                        color = ColorSafe,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            }
        }
    }
}

@Composable
private fun ScanHistoryRow(scan: LinkScanEntity) {
    val color = when (scan.riskLevel) {
        "dangerous"  -> ColorDangerous
        "suspicious" -> ColorSuspicious
        else         -> ColorSafe
    }
    val df = SimpleDateFormat("MMM d, h:mm a", Locale.getDefault())

    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.4f))
            .padding(horizontal = 10.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Box(Modifier.size(8.dp).clip(CircleShape).background(color))
        Column(Modifier.weight(1f)) {
            Text(
                scan.url,
                style = MaterialTheme.typography.bodySmall,
                fontFamily = FontFamily.Monospace,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(df.format(Date(scan.scannedAt)), style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Text("${scan.riskScore}", color = color, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun QuickFact(icon: ImageVector, label: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        Icon(icon, contentDescription = null, modifier = Modifier.size(14.dp), tint = color)
        Text(label, style = MaterialTheme.typography.labelSmall, color = color)
    }
}

@Composable
private fun PrivacyStat(label: String, value: String, unit: String, modifier: Modifier = Modifier) {
    Surface(shape = RoundedCornerShape(8.dp), color = MaterialTheme.colorScheme.surfaceVariant, modifier = modifier) {
        Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
            Text(value, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary)
            Text(unit, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(label, style = MaterialTheme.typography.labelSmall)
        }
    }
}

@Composable
private fun SectionCard(
    title: String,
    icon: ImageVector,
    trailing: @Composable (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp), tint = MaterialTheme.colorScheme.primary)
                Spacer(Modifier.width(8.dp))
                Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                trailing?.invoke()
            }
            content()
        }
    }
}
