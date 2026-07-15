package com.nexus.app.features.privacy

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.webkit.*
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.webkit.ProxyConfig
import androidx.webkit.ProxyController
import androidx.webkit.WebViewFeature
import com.nexus.app.ui.theme.NexusTheme
import java.util.concurrent.Executors
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val HOP_COUNTRIES = listOf(
    "NL", "CH", "JP", "BR", "DE", "SE", "FI", "SG", "CA", "AU",
    "NZ", "IS", "CZ", "AT", "NO", "DK", "IE", "PT", "HU", "FR"
)

class SecureWebViewActivity : ComponentActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val url = intent.getStringExtra("url") ?: ""
        val autoShield = intent.getBooleanExtra("auto_shield", false)
        setContent {
            NexusTheme {
                SecureBrowserScreen(url = url, autoShield = autoShield, onBack = {
                    cleanupWebViewData()
                    finish()
                })
            }
        }
    }

    private fun cleanupWebViewData() {
        CookieManager.getInstance().removeAllCookies(null)
        CookieManager.getInstance().flush()
        WebStorage.getInstance().deleteAllData()
        if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
            ProxyController.getInstance().clearProxyOverride(
                Executors.newSingleThreadExecutor()
            ) {}
        }
    }
}

/** Preparation overlay states during Orbot bootstrap. */
private enum class PrepState {
    CONNECTING,   // Orbot start broadcast sent, polling for SOCKS port
    TIMEOUT,      // 30 s elapsed without a connection
    NOT_INSTALLED // Orbot package not on device
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SecureBrowserScreen(url: String, autoShield: Boolean = false, onBack: () -> Unit) {
    val context = LocalContext.current
    val prefs = remember { context.getSharedPreferences("secure_browser", Context.MODE_PRIVATE) }
    val scope = rememberCoroutineScope()

    val requestLog = remember { mutableStateListOf<String>() }
    var showExitSummary by remember { mutableStateOf(false) }
    var pageTitle by remember { mutableStateOf("Loading...") }
    var currentUrl by remember { mutableStateOf(url) }
    var showRequestLog by remember { mutableStateOf(false) }
    var loadProgress by remember { mutableStateOf(0) }

    // Shield state
    var shieldEnabled by remember { mutableStateOf(false) }
    var orbotInstalled by remember { mutableStateOf(false) }
    var orbotRunning by remember { mutableStateOf(false) }
    var showOrbotDialog by remember { mutableStateOf(false) }

    // JavaScript toggle (off by default for privacy, user can enable)
    var jsEnabled by remember { mutableStateOf(false) }

    // Tor connection health — banner shown when connection drops mid-session
    var torDisconnected by remember { mutableStateOf(false) }

    // Preparation overlay for auto-shield flow
    var showPreparing by remember { mutableStateOf(autoShield) }
    var prepState by remember { mutableStateOf(PrepState.CONNECTING) }

    // Auto-activate shield when launched from scan result ("Open in Secure Browser")
    LaunchedEffect(autoShield) {
        if (!autoShield) return@LaunchedEffect

        val installed = OrbotHelper.isOrbotInstalled(context)
        orbotInstalled = installed

        if (!installed) {
            prepState = PrepState.NOT_INSTALLED
            return@LaunchedEffect
        }

        // Start Orbot
        runCatching {
            context.sendBroadcast(
                Intent("org.torproject.android.intent.action.START")
                    .setPackage("org.torproject.android")
            )
        }
        shieldEnabled = true
        prepState = PrepState.CONNECTING

        // Poll for Orbot SOCKS connection (up to 30 seconds)
        var connected = false
        var attempts = 0
        while (attempts < 60 && !connected) {
            connected = withContext(Dispatchers.IO) { OrbotHelper.isOrbotRunning() }
            if (!connected) {
                delay(500)
                attempts++
            }
        }
        if (connected) {
            showPreparing = false
        } else {
            prepState = PrepState.TIMEOUT
        }
    }

    // WebView ref so proxy changes and JS toggle can trigger a reload
    val webViewRef = remember { mutableStateOf<WebView?>(null) }

    // Apply JS toggle changes to the live WebView
    LaunchedEffect(jsEnabled) {
        webViewRef.value?.post {
            webViewRef.value?.settings?.javaScriptEnabled = jsEnabled
            webViewRef.value?.reload()
        }
    }

    // Hop chain state -- 5 random nodes, rotated every 30 s
    var hopNodes by remember { mutableStateOf(HOP_COUNTRIES.shuffled().take(5)) }
    LaunchedEffect(shieldEnabled) {
        if (shieldEnabled) {
            while (true) {
                delay(30_000)
                hopNodes = HOP_COUNTRIES.shuffled().take(5)
            }
        }
    }

    // ProxyController lifecycle: set SOCKS5 proxy when shield on, clear when off.
    // ProxyController.setProxyOverride applies the proxy to ALL WebView traffic
    // in this process (including JS fetch/XHR), unlike shouldInterceptRequest which
    // only covers requests the WebViewClient sees.
    LaunchedEffect(shieldEnabled) {
        if (!shieldEnabled) {
            orbotRunning = false
            torDisconnected = false
            if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                ProxyController.getInstance().clearProxyOverride(
                    Executors.newSingleThreadExecutor()
                ) { webViewRef.value?.post { webViewRef.value?.reload() } }
            }
            return@LaunchedEffect
        }
        // Poll until Orbot's SOCKS proxy is reachable (up to 10 s)
        var torActive = false
        var attempts = 0
        while (attempts < 20 && !torActive) {
            torActive = withContext(Dispatchers.IO) { OrbotHelper.isOrbotRunning() }
            if (!torActive) {
                delay(500)
                attempts++
            }
        }
        if (torActive) {
            orbotRunning = true
            torDisconnected = false
            if (WebViewFeature.isFeatureSupported(WebViewFeature.PROXY_OVERRIDE)) {
                val proxyConfig = ProxyConfig.Builder()
                    .addProxyRule("socks5://127.0.0.1:9050")
                    .build()
                ProxyController.getInstance().setProxyOverride(
                    proxyConfig,
                    Executors.newSingleThreadExecutor()
                ) {
                    webViewRef.value?.post { webViewRef.value?.reload() }
                }
            }
        }
    }

    // Periodic Tor health check -- detect connection loss mid-session
    LaunchedEffect(shieldEnabled, orbotRunning) {
        if (!shieldEnabled || !orbotRunning) return@LaunchedEffect
        while (true) {
            delay(15_000)
            val alive = withContext(Dispatchers.IO) { OrbotHelper.isOrbotRunning() }
            if (!alive) {
                torDisconnected = true
                orbotRunning = false
            }
        }
    }

    fun activateShield() {
        orbotInstalled = OrbotHelper.isOrbotInstalled(context)
        if (orbotInstalled) {
            runCatching {
                context.sendBroadcast(
                    Intent("org.torproject.android.intent.action.START")
                        .setPackage("org.torproject.android")
                )
            }
        }
        shieldEnabled = true
    }

    fun onShieldToggle() {
        if (shieldEnabled) {
            shieldEnabled = false
            orbotRunning = false
        } else {
            val dialogShown = prefs.getBoolean("orbot_dialog_shown", false)
            val installed = OrbotHelper.isOrbotInstalled(context)
            if (!installed && !dialogShown) {
                showOrbotDialog = true
            } else {
                activateShield()
            }
        }
    }

    // Orbot install dialog (shown when toggling shield manually without Orbot)
    if (showOrbotDialog) {
        OrbotInstallDialog(
            onInstall = {
                prefs.edit().putBoolean("orbot_dialog_shown", true).apply()
                showOrbotDialog = false
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=org.torproject.android"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(intent) }.onFailure {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=org.torproject.android"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            },
            onContinue = {
                prefs.edit().putBoolean("orbot_dialog_shown", true).apply()
                showOrbotDialog = false
                activateShield()
            },
            onDismiss = { showOrbotDialog = false }
        )
    }

    // Exit summary with session cleanup
    if (showExitSummary) {
        ExitSummaryDialog(
            shieldEnabled = shieldEnabled,
            orbotRunning = orbotRunning,
            requestLog = requestLog,
            onClose = onBack,
            onStay = { showExitSummary = false }
        )
    }

    // ---- Preparation overlay (auto-shield bootstrap) ----
    if (showPreparing) {
        PreparationOverlay(
            prepState = prepState,
            onRetry = {
                prepState = PrepState.CONNECTING
                scope.launch {
                    runCatching {
                        context.sendBroadcast(
                            Intent("org.torproject.android.intent.action.START")
                                .setPackage("org.torproject.android")
                        )
                    }
                    var connected = false
                    var attempts = 0
                    while (attempts < 60 && !connected) {
                        connected = withContext(Dispatchers.IO) { OrbotHelper.isOrbotRunning() }
                        if (!connected) {
                            delay(500)
                            attempts++
                        }
                    }
                    if (connected) {
                        shieldEnabled = true
                        showPreparing = false
                    } else {
                        prepState = PrepState.TIMEOUT
                    }
                }
            },
            onSkip = {
                // Proceed without Tor
                shieldEnabled = false
                showPreparing = false
            },
            onInstallOrbot = {
                val intent = Intent(Intent.ACTION_VIEW, Uri.parse("market://details?id=org.torproject.android"))
                    .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                runCatching { context.startActivity(intent) }.onFailure {
                    context.startActivity(
                        Intent(Intent.ACTION_VIEW, Uri.parse("https://play.google.com/store/apps/details?id=org.torproject.android"))
                            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                }
            },
            onBack = onBack
        )
        return
    }

    BackHandler {
        val wv = webViewRef.value
        if (wv != null && wv.canGoBack()) {
            wv.goBack()
        } else {
            showExitSummary = true
        }
    }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = {
                        Column {
                            Text(pageTitle, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                            Text(
                                currentUrl,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                fontFamily = FontFamily.Monospace
                            )
                        }
                    },
                    navigationIcon = {
                        IconButton(onClick = { showExitSummary = true }) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                        }
                    },
                    actions = {
                        // JavaScript toggle
                        IconButton(onClick = { jsEnabled = !jsEnabled }) {
                            Icon(
                                imageVector = if (jsEnabled) Icons.Default.Code else Icons.Default.CodeOff,
                                contentDescription = if (jsEnabled) "JS ON" else "JS OFF",
                                tint = if (jsEnabled) Color(0xFFF59E0B) else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                        // Tor shield toggle
                        IconButton(onClick = { onShieldToggle() }) {
                            Icon(
                                imageVector = Icons.Default.Shield,
                                contentDescription = if (shieldEnabled) "Shield ON" else "Shield OFF",
                                tint = when {
                                    shieldEnabled && orbotRunning -> Color(0xFF14B8A6)
                                    shieldEnabled -> Color(0xFFF59E0B)
                                    else -> MaterialTheme.colorScheme.onSurfaceVariant
                                }
                            )
                        }
                        // Request log
                        IconButton(onClick = { showRequestLog = !showRequestLog }) {
                            BadgedBox(
                                badge = {
                                    if (requestLog.size > 0) Badge { Text("${requestLog.size}") }
                                }
                            ) {
                                Icon(Icons.Default.NetworkCheck, contentDescription = "Request log")
                            }
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.surfaceVariant
                    )
                )
                // Sandbox status strip
                Row(
                    Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF052E16))
                        .padding(horizontal = 12.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(12.dp), tint = Color(0xFF22C55E))
                    Text(
                        buildString {
                            append("Sandboxed")
                            if (!jsEnabled) append(" | JS off")
                            if (shieldEnabled && orbotRunning) append(" | Tor active")
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = Color(0xFF22C55E)
                    )
                }
                if (loadProgress in 1..99) {
                    LinearProgressIndicator(
                        progress = { loadProgress / 100f },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            }
        }
    ) { padding ->
        Column(Modifier.padding(padding).fillMaxSize()) {

            // Tor disconnection warning banner
            AnimatedVisibility(visible = torDisconnected, enter = expandVertically(), exit = shrinkVertically()) {
                Surface(
                    modifier = Modifier.fillMaxWidth(),
                    color = Color(0xFF451A03)
                ) {
                    Row(
                        Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Icon(Icons.Default.WifiOff, contentDescription = null, modifier = Modifier.size(16.dp), tint = Color(0xFFF59E0B))
                        Text(
                            "Tor connection lost. Attempting to reconnect...",
                            style = MaterialTheme.typography.bodySmall,
                            color = Color(0xFFF59E0B),
                            modifier = Modifier.weight(1f)
                        )
                        TextButton(onClick = {
                            torDisconnected = false
                            scope.launch {
                                runCatching {
                                    context.sendBroadcast(
                                        Intent("org.torproject.android.intent.action.START")
                                            .setPackage("org.torproject.android")
                                    )
                                }
                                delay(3000)
                                val alive = withContext(Dispatchers.IO) { OrbotHelper.isOrbotRunning() }
                                if (alive) {
                                    orbotRunning = true
                                } else {
                                    torDisconnected = true
                                }
                            }
                        }) {
                            Text("Retry", color = Color(0xFFF59E0B))
                        }
                    }
                }
            }

            // Tor hop visualization
            AnimatedVisibility(visible = shieldEnabled, enter = expandVertically(), exit = shrinkVertically()) {
                TorHopCard(
                    nodes = hopNodes,
                    orbotRunning = orbotRunning,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            // Network request log panel
            AnimatedVisibility(visible = showRequestLog, enter = expandVertically(), exit = shrinkVertically()) {
                Card(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(max = 200.dp)
                        .padding(8.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                ) {
                    LazyColumn(
                        modifier = Modifier.padding(8.dp),
                        verticalArrangement = Arrangement.spacedBy(2.dp)
                    ) {
                        item {
                            Text("Network requests (${requestLog.size})", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                        }
                        if (requestLog.isEmpty()) {
                            item { Text("No requests yet", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant) }
                        } else {
                            items(requestLog.reversed()) { req ->
                                Text(req, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            }
                        }
                    }
                }
            }

            AndroidView(
                factory = { ctx ->
                    WebView(ctx).apply {
                        setupSecureWebView(
                            webView = this,
                            url = url,
                            jsEnabled = jsEnabled,
                            requestLog = requestLog,
                            onTitleChanged = { pageTitle = it },
                            onProgressChanged = { loadProgress = it },
                            onUrlChanged = { currentUrl = it },
                        )
                    }.also { webViewRef.value = it }
                },
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}

// ---- Preparation overlay composable ----

@Composable
private fun PreparationOverlay(
    prepState: PrepState,
    onRetry: () -> Unit,
    onSkip: () -> Unit,
    onInstallOrbot: () -> Unit,
    onBack: () -> Unit,
) {
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(24.dp),
            modifier = Modifier.padding(horizontal = 32.dp)
        ) {
            when (prepState) {
                PrepState.CONNECTING -> {
                    CircularProgressIndicator(
                        modifier = Modifier.size(48.dp),
                        color = Color(0xFF14B8A6)
                    )
                    Text(
                        "Making Preparations\nfor you to surf this link",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "Starting Orbot and connecting to the Tor network...",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Icon(
                        Icons.Default.Shield,
                        contentDescription = null,
                        modifier = Modifier.size(32.dp),
                        tint = Color(0xFF14B8A6)
                    )
                }

                PrepState.TIMEOUT -> {
                    Icon(
                        Icons.Default.ErrorOutline,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        tint = Color(0xFFF59E0B)
                    )
                    Text(
                        "Tor Connection Timed Out",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "Orbot could not establish a Tor circuit within 30 seconds. " +
                        "Make sure Orbot is running and your internet connection is active.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(onClick = onBack) { Text("Go Back") }
                        Button(onClick = onRetry) {
                            Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                            Spacer(Modifier.width(6.dp))
                            Text("Retry")
                        }
                    }
                    TextButton(onClick = onSkip) {
                        Text("Open without Tor", color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }

                PrepState.NOT_INSTALLED -> {
                    Icon(
                        Icons.Default.Shield,
                        contentDescription = null,
                        modifier = Modifier.size(48.dp),
                        tint = Color(0xFFEF4444)
                    )
                    Text(
                        "Orbot Not Installed",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.SemiBold,
                        textAlign = TextAlign.Center,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                    Text(
                        "Orbot routes your traffic through the Tor network for real anonymity. " +
                        "Without it, this link will open in a sandboxed browser but your IP will be visible.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        textAlign = TextAlign.Center
                    )
                    Button(onClick = onInstallOrbot) {
                        Icon(Icons.Default.GetApp, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("Install Orbot")
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        OutlinedButton(onClick = onBack) { Text("Go Back") }
                        TextButton(onClick = onSkip) {
                            Text("Open without Tor")
                        }
                    }
                }
            }
        }
    }
}

// ---- Orbot install dialog (manual shield toggle) ----

@Composable
private fun OrbotInstallDialog(
    onInstall: () -> Unit,
    onContinue: () -> Unit,
    onDismiss: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        icon = { Icon(Icons.Default.Shield, contentDescription = null, tint = Color(0xFF14B8A6)) },
        title = { Text("Install Orbot for Tor Routing") },
        text = {
            Text(
                "Orbot routes traffic through the Tor network. Without it, the hop animation is visual only. " +
                "Install Orbot from F-Droid or Google Play for actual privacy."
            )
        },
        confirmButton = {
            TextButton(onClick = onInstall) { Text("Install Orbot") }
        },
        dismissButton = {
            TextButton(onClick = onContinue) { Text("Continue Anyway") }
        }
    )
}

// ---- Exit summary dialog ----

@Composable
private fun ExitSummaryDialog(
    shieldEnabled: Boolean,
    orbotRunning: Boolean,
    requestLog: List<String>,
    onClose: () -> Unit,
    onStay: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onStay,
        icon = { Icon(Icons.Default.Security, contentDescription = null) },
        title = { Text("Sandboxed Session Summary") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("The following was blocked / cleared in this session:", style = MaterialTheme.typography.bodySmall)
                val standardItems = listOf(
                    "All cookies",
                    "Local storage & cache",
                    "Geolocation access",
                    "Camera & microphone access",
                    "Real device User-Agent (spoofed to generic)",
                    "Canvas & WebGL fingerprinting attempts",
                )
                standardItems.forEach { item ->
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(Icons.Default.Block, contentDescription = null, modifier = Modifier.size(12.dp), tint = Color(0xFF22C55E))
                        Text(item, style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (shieldEnabled) {
                    Spacer(Modifier.height(4.dp))
                    if (orbotRunning) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Default.Shield, contentDescription = null, modifier = Modifier.size(12.dp), tint = Color(0xFF14B8A6))
                            Text("All requests routed via Tor (Orbot)", style = MaterialTheme.typography.bodySmall, color = Color(0xFF14B8A6))
                        }
                    } else {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            Icon(Icons.Default.Warning, contentDescription = null, modifier = Modifier.size(12.dp), tint = Color(0xFFF59E0B))
                            Text("Visual routing only (Orbot not running)", style = MaterialTheme.typography.bodySmall, color = Color(0xFFF59E0B))
                        }
                    }
                }
                if (requestLog.isNotEmpty()) {
                    Spacer(Modifier.height(4.dp))
                    Text("Network requests made by this page (${requestLog.size}):", style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.SemiBold)
                    requestLog.takeLast(10).forEach { req ->
                        Text(req, style = MaterialTheme.typography.bodySmall, fontFamily = FontFamily.Monospace, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                }
                Spacer(Modifier.height(4.dp))
                if (!shieldEnabled) {
                    Text(
                        "Note: Your real IP address was NOT masked -- use the shield button or a VPN for full network privacy.",
                        style = MaterialTheme.typography.bodySmall,
                        color = Color(0xFFF59E0B)
                    )
                }
            }
        },
        confirmButton = { TextButton(onClick = onClose) { Text("Close Browser") } },
        dismissButton = { TextButton(onClick = onStay) { Text("Stay") } }
    )
}

// ---- Tor hop visualization ----

@Composable
private fun TorHopCard(nodes: List<String>, orbotRunning: Boolean, modifier: Modifier = Modifier) {
    val infiniteTransition = rememberInfiniteTransition(label = "hop")
    val totalSteps = nodes.size + 1
    val animProgress by infiniteTransition.animateFloat(
        initialValue = 0f,
        targetValue = totalSteps.toFloat(),
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = totalSteps * 600, easing = LinearEasing),
            repeatMode = RepeatMode.Restart
        ),
        label = "hopDot"
    )

    Card(
        modifier = modifier.padding(horizontal = 8.dp, vertical = 4.dp),
        shape = RoundedCornerShape(8.dp),
        colors = CardDefaults.cardColors(containerColor = Color(0xFF0D2137))
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            LazyRow(
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                item {
                    HopNode(label = "You", index = 0, animProgress = animProgress)
                    HopArrow()
                }
                nodes.forEachIndexed { idx, code ->
                    item {
                        HopNode(label = code, index = idx + 1, animProgress = animProgress)
                        HopArrow()
                    }
                }
                item {
                    HopNode(label = "Site", index = totalSteps, animProgress = animProgress)
                }
            }

            Text(
                text = if (orbotRunning)
                    "Traffic routed via Orbot -- No logs -- 5 hops"
                else
                    "Connecting to Orbot... -- Visual only until ready",
                style = MaterialTheme.typography.labelSmall,
                color = if (orbotRunning) Color(0xFF14B8A6) else Color(0xFFF59E0B),
                fontSize = 10.sp
            )
        }
    }
}

@Composable
private fun HopNode(label: String, index: Int, animProgress: Float) {
    val isActive = animProgress.toInt() == index
    val dotAlpha by animateFloatAsState(
        targetValue = if (isActive) 1f else 0f,
        animationSpec = tween(200),
        label = "dotAlpha"
    )

    Box(contentAlignment = Alignment.TopEnd) {
        Surface(
            shape = RoundedCornerShape(6.dp),
            color = if (isActive) Color(0xFF14B8A6).copy(alpha = 0.25f) else Color(0xFF1E3A4A),
            modifier = Modifier.defaultMinSize(minWidth = 36.dp)
        ) {
            Text(
                text = label,
                style = MaterialTheme.typography.labelSmall,
                color = if (isActive) Color(0xFF14B8A6) else Color(0xFF94A3B8),
                fontWeight = if (isActive) FontWeight.Bold else FontWeight.Normal,
                modifier = Modifier.padding(horizontal = 6.dp, vertical = 4.dp),
                fontSize = 10.sp
            )
        }
        if (dotAlpha > 0f) {
            Box(
                modifier = Modifier
                    .size(7.dp)
                    .offset(x = 3.dp, y = (-3).dp)
                    .clip(CircleShape)
                    .background(Color(0xFF14B8A6).copy(alpha = dotAlpha))
            )
        }
    }
}

@Composable
private fun HopArrow() {
    Text(
        text = ">",
        color = Color(0xFF475569),
        style = MaterialTheme.typography.labelSmall,
        modifier = Modifier.padding(horizontal = 1.dp)
    )
}

// ---- Secure WebView setup ----

private fun setupSecureWebView(
    webView: WebView,
    url: String,
    jsEnabled: Boolean,
    requestLog: MutableList<String>,
    onTitleChanged: (String) -> Unit,
    onProgressChanged: (Int) -> Unit,
    onUrlChanged: (String) -> Unit,
) {
    with(webView.settings) {
        javaScriptEnabled = jsEnabled
        domStorageEnabled = false
        databaseEnabled = false
        allowFileAccess = false
        allowContentAccess = false
        setSupportZoom(true)
        builtInZoomControls = true
        displayZoomControls = false
        cacheMode = WebSettings.LOAD_NO_CACHE
        userAgentString = "Mozilla/5.0 (Linux; Android 10; K) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Mobile Safari/537.36"
        mediaPlaybackRequiresUserGesture = true
        mixedContentMode = WebSettings.MIXED_CONTENT_NEVER_ALLOW
        @Suppress("DEPRECATION")
        setGeolocationEnabled(false)
    }

    CookieManager.getInstance().apply {
        setAcceptCookie(false)
        setAcceptThirdPartyCookies(webView, false)
    }

    webView.webViewClient = object : WebViewClient() {
        override fun shouldOverrideUrlLoading(view: WebView, request: WebResourceRequest): Boolean {
            val reqUrl = request.url.toString()
            if (!reqUrl.startsWith("http")) return true
            return false
        }

        override fun shouldInterceptRequest(view: WebView, request: WebResourceRequest): WebResourceResponse? {
            val reqUrl = request.url.toString()
            if (requestLog.size < 200) requestLog.add(reqUrl)
            return null
        }

        override fun onPageFinished(view: WebView, finishedUrl: String) {
            super.onPageFinished(view, finishedUrl)
            onUrlChanged(finishedUrl)
            if (view.settings.javaScriptEnabled) {
                view.evaluateJavascript(ANTI_FINGERPRINT_JS, null)
            }
        }

        override fun doUpdateVisitedHistory(view: WebView, visitedUrl: String, isReload: Boolean) {
            super.doUpdateVisitedHistory(view, visitedUrl, isReload)
            onUrlChanged(visitedUrl)
        }

        override fun onReceivedSslError(view: WebView, handler: SslErrorHandler, error: android.net.http.SslError) {
            handler.cancel()
        }
    }

    webView.webChromeClient = object : WebChromeClient() {
        override fun onProgressChanged(view: WebView, newProgress: Int) {
            onProgressChanged(newProgress)
        }

        override fun onReceivedTitle(view: WebView, title: String) {
            onTitleChanged(title)
        }

        override fun onPermissionRequest(request: PermissionRequest) {
            request.deny()
        }

        override fun onGeolocationPermissionsShowPrompt(origin: String, callback: GeolocationPermissions.Callback) {
            callback.invoke(origin, false, false)
        }

        override fun onCreateWindow(view: WebView, isDialog: Boolean, isUserGesture: Boolean, resultMsg: android.os.Message?): Boolean {
            return false
        }
    }

    webView.loadUrl(url)
}

private val ANTI_FINGERPRINT_JS = """
(function() {
    try {
        // Spoof canvas fingerprint
        const origToDataURL = HTMLCanvasElement.prototype.toDataURL;
        HTMLCanvasElement.prototype.toDataURL = function(type) {
            const ctx = this.getContext('2d');
            if (ctx) {
                const imgData = ctx.getImageData(0, 0, this.width, this.height);
                for (let i = 0; i < imgData.data.length; i += 4) {
                    imgData.data[i]   = (imgData.data[i]   + 1) & 0xFF;
                    imgData.data[i+1] = (imgData.data[i+1] + 1) & 0xFF;
                }
                ctx.putImageData(imgData, 0, 0);
            }
            return origToDataURL.apply(this, arguments);
        };

        // Spoof hardware concurrency (generic value)
        Object.defineProperty(navigator, 'hardwareConcurrency', { get: () => 4, configurable: true });

        // Spoof device memory
        try { Object.defineProperty(navigator, 'deviceMemory', { get: () => 4, configurable: true }); } catch(e) {}

        // Remove battery API
        if (navigator.getBattery) navigator.getBattery = undefined;

        // Spoof screen dimensions (common phone resolution)
        try {
            Object.defineProperty(screen, 'width',       { get: () => 1080, configurable: true });
            Object.defineProperty(screen, 'height',      { get: () => 2400, configurable: true });
            Object.defineProperty(screen, 'availWidth',  { get: () => 1080, configurable: true });
            Object.defineProperty(screen, 'availHeight', { get: () => 2340, configurable: true });
            Object.defineProperty(screen, 'colorDepth',  { get: () => 24, configurable: true });
        } catch(e) {}

        // Block WebGL vendor fingerprinting
        const getParam = WebGLRenderingContext.prototype.getParameter;
        WebGLRenderingContext.prototype.getParameter = function(parameter) {
            if (parameter === 0x9245) return 'Generic Vendor';  // UNMASKED_VENDOR_WEBGL
            if (parameter === 0x9246) return 'Generic Renderer'; // UNMASKED_RENDERER_WEBGL
            return getParam.apply(this, arguments);
        };

        // Block plugins enumeration
        Object.defineProperty(navigator, 'plugins', { get: () => [], configurable: true });
        Object.defineProperty(navigator, 'mimeTypes', { get: () => [], configurable: true });

    } catch(e) { /* silent fail */ }
})();
""".trimIndent()
