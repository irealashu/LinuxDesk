package com.example.ui.apps

import android.annotation.SuppressLint
import android.graphics.Bitmap
import android.net.Uri
import android.webkit.ConsoleMessage
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Send
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.PhoneAndroid
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.ui.theme.MonoFontFamily

private data class DevConsoleEntry(
    val id: Long,
    val level: String,
    val message: String
)

private const val DESKTOP_LINUX_UA =
    "Mozilla/5.0 (X11; Linux aarch64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/128.0.0.0 Safari/537.36"

private fun normalizeBookmarkUrl(url: String): String =
    url.trim().trimEnd('/').lowercase()

private fun extractHost(url: String?): String =
    runCatching { Uri.parse(url.orEmpty()).host.orEmpty().lowercase() }.getOrDefault("")

/**
 * Hardware-accelerated Linux Dev & Web Browser:
 * - Localhost dev quick chips (:3000, :8080, :8888) + trailing-slash-safe bookmarks
 * - Desktop Linux vs Mobile User-Agent switcher + accurate Back/Forward & Stop/Reload controls
 * - Clean JS DevTools Console drawer that clears stale cross-origin logs on navigation,
 *   filters noisy WebView Permissions-Policy warnings, supports auto-scroll & close button.
 */
@SuppressLint("SetJavaScriptEnabled")
@Composable
fun WebBrowserApp(
    initialUrl: String,
    modifier: Modifier = Modifier
) {
    val focusManager = LocalFocusManager.current
    var addressText by remember { mutableStateOf(initialUrl) }
    var currentHost by remember { mutableStateOf(extractHost(initialUrl)) }
    var loadProgress by remember { mutableIntStateOf(0) }
    var canGoBack by remember { mutableStateOf(false) }
    var canGoForward by remember { mutableStateOf(false) }
    var webViewRef by remember { mutableStateOf<WebView?>(null) }
    var desktopMode by remember { mutableStateOf(false) }
    var devToolsOpen by remember { mutableStateOf(false) }
    var jsCommand by remember { mutableStateOf("") }
    var consoleSeq by remember { mutableIntStateOf(1) }

    val consoleListState = rememberLazyListState()
    val consoleLogs = remember { mutableStateListOf<DevConsoleEntry>() }
    val bookmarks = remember {
        mutableStateListOf(
            "Google" to "https://www.google.com",
            ":3000" to "http://127.0.0.1:3000",
            ":8080" to "http://127.0.0.1:8080",
            ":8888" to "http://127.0.0.1:8888",
            "GitHub" to "https://github.com",
            "Kernel.org" to "https://kernel.org"
        )
    }

    val normalizedAddress = normalizeBookmarkUrl(addressText)
    val isBookmarked = bookmarks.any { normalizeBookmarkUrl(it.second) == normalizedAddress }

    fun navigateTo(raw: String) {
        val trimmed = raw.trim()
        if (trimmed.isEmpty()) return
        val url = when {
            trimmed.startsWith("http://") || trimmed.startsWith("https://") -> trimmed
            trimmed.startsWith("localhost") || trimmed.startsWith("127.0.0.1") -> "http://$trimmed"
            trimmed.contains(".") && !trimmed.contains(" ") -> "https://$trimmed"
            else -> "https://www.google.com/search?q=${Uri.encode(trimmed)}"
        }
        addressText = url
        focusManager.clearFocus()
        webViewRef?.loadUrl(url)
    }

    fun evaluateJs() {
        val expr = jsCommand.trim()
        if (expr.isEmpty()) return
        jsCommand = ""
        consoleLogs.add(DevConsoleEntry((consoleSeq++).toLong(), "IN", "> $expr"))
        webViewRef?.evaluateJavascript(expr) { result ->
            consoleLogs.add(DevConsoleEntry((consoleSeq++).toLong(), "OUT", result ?: "undefined"))
        }
    }

    LaunchedEffect(initialUrl) {
        if (normalizeBookmarkUrl(initialUrl) != normalizedAddress && initialUrl.isNotBlank()) {
            navigateTo(initialUrl)
        }
    }

    LaunchedEffect(consoleLogs.size, devToolsOpen) {
        if (devToolsOpen && consoleLogs.isNotEmpty()) {
            consoleListState.scrollToItem(consoleLogs.lastIndex)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("web_browser_app")
    ) {
        // Browser Navigation Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(horizontal = 4.dp, vertical = 5.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = { if (webViewRef?.canGoBack() == true) webViewRef?.goBack() },
                enabled = canGoBack,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowBack,
                    contentDescription = "Back",
                    tint = if (canGoBack) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(
                onClick = { if (webViewRef?.canGoForward() == true) webViewRef?.goForward() },
                enabled = canGoForward,
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    Icons.AutoMirrored.Rounded.ArrowForward,
                    contentDescription = "Forward",
                    tint = if (canGoForward) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.35f),
                    modifier = Modifier.size(18.dp)
                )
            }
            IconButton(
                onClick = {
                    if (loadProgress in 1..99) webViewRef?.stopLoading()
                    else webViewRef?.reload()
                },
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = if (loadProgress in 1..99) Icons.Rounded.Close else Icons.Rounded.Refresh,
                    contentDescription = if (loadProgress in 1..99) "Stop Loading" else "Reload",
                    modifier = Modifier.size(18.dp)
                )
            }

            Spacer(Modifier.width(4.dp))

            Row(
                modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .padding(horizontal = 9.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                val isHttps = addressText.startsWith("https://", ignoreCase = true)
                Icon(
                    imageVector = if (isHttps) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                    contentDescription = if (isHttps) "HTTPS Secure" else "HTTP Connection",
                    tint = if (isHttps) Color(0xFF4CAF50) else MaterialTheme.colorScheme.primary,
                    modifier = Modifier.size(14.dp)
                )
                Spacer(Modifier.width(6.dp))
                BasicTextField(
                    value = addressText,
                    onValueChange = { addressText = it },
                    singleLine = true,
                    textStyle = TextStyle(
                        color = MaterialTheme.colorScheme.onSurface,
                        fontSize = 13.sp
                    ),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Go),
                    keyboardActions = KeyboardActions(onGo = { navigateTo(addressText) }),
                    modifier = Modifier
                        .weight(1f)
                        .testTag("browser_url_input")
                )
            }

            IconButton(
                onClick = {
                    val trimmed = addressText.trim().trimEnd('/')
                    if (isBookmarked) {
                        bookmarks.removeAll { normalizeBookmarkUrl(it.second) == normalizedAddress }
                    } else if (trimmed.isNotEmpty()) {
                        val host = trimmed.removePrefix("https://").removePrefix("http://").substringBefore("/")
                        bookmarks.add(host.take(16) to trimmed)
                    }
                },
                modifier = Modifier.size(32.dp)
            ) {
                Icon(
                    imageVector = if (isBookmarked) Icons.Rounded.Star else Icons.Rounded.StarBorder,
                    contentDescription = "Toggle Bookmark",
                    tint = if (isBookmarked) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }

            IconButton(
                onClick = {
                    desktopMode = !desktopMode
                    webViewRef?.let { wv ->
                        wv.settings.userAgentString = if (desktopMode) DESKTOP_LINUX_UA else null
                        wv.settings.useWideViewPort = desktopMode
                        wv.settings.loadWithOverviewMode = desktopMode
                        wv.reload()
                    }
                },
                modifier = Modifier.size(32.dp).testTag("browser_desktop_ua_btn")
            ) {
                Icon(
                    imageVector = if (desktopMode) Icons.Rounded.DesktopWindows else Icons.Rounded.PhoneAndroid,
                    contentDescription = if (desktopMode) "Desktop Linux UA Active" else "Mobile UA Active",
                    tint = if (desktopMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }

            IconButton(
                onClick = { devToolsOpen = !devToolsOpen },
                modifier = Modifier.size(32.dp).testTag("browser_devtools_btn")
            ) {
                Icon(
                    imageVector = Icons.Rounded.Code,
                    contentDescription = "Toggle JS DevTools Console",
                    tint = if (devToolsOpen) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp)
                )
            }
        }

        // Quick Localhost & Bookmarks Strip
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f))
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 8.dp, vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            bookmarks.forEach { (label, url) ->
                val isLocal = label.startsWith(":")
                val isCurrent = normalizeBookmarkUrl(url) == normalizedAddress
                Text(
                    text = label,
                    fontFamily = if (isLocal) MonoFontFamily else null,
                    fontSize = 11.sp,
                    fontWeight = if (isLocal || isCurrent) FontWeight.SemiBold else FontWeight.Normal,
                    color = when {
                        isCurrent -> MaterialTheme.colorScheme.onPrimary
                        isLocal -> MaterialTheme.colorScheme.primary
                        else -> MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    modifier = Modifier
                        .clip(RoundedCornerShape(6.dp))
                        .background(
                            when {
                                isCurrent -> MaterialTheme.colorScheme.primary
                                isLocal -> MaterialTheme.colorScheme.primary.copy(alpha = 0.14f)
                                else -> MaterialTheme.colorScheme.surface
                            }
                        )
                        .clickable { navigateTo(url) }
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                )
            }
        }

        if (loadProgress in 1..99) {
            LinearProgressIndicator(
                progress = { loadProgress / 100f },
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.fillMaxWidth().height(2.dp)
            )
        }

        // Real Hardware-Accelerated WebView
        AndroidView(
            factory = { ctx ->
                WebView(ctx).apply {
                    settings.javaScriptEnabled = true
                    settings.domStorageEnabled = true
                    settings.builtInZoomControls = true
                    settings.displayZoomControls = false
                    webViewClient = object : WebViewClient() {
                        override fun onPageStarted(view: WebView?, url: String?, favicon: Bitmap?) {
                            if (!url.isNullOrBlank()) {
                                addressText = url
                                val newHost = extractHost(url)
                                if (newHost.isNotEmpty() && newHost != currentHost) {
                                    // Clear stale console output from previous website
                                    consoleLogs.clear()
                                    currentHost = newHost
                                }
                            }
                            canGoBack = view?.canGoBack() == true
                            canGoForward = view?.canGoForward() == true
                        }

                        override fun onPageFinished(view: WebView?, url: String?) {
                            if (!url.isNullOrBlank()) {
                                addressText = url
                                currentHost = extractHost(url)
                            }
                            canGoBack = view?.canGoBack() == true
                            canGoForward = view?.canGoForward() == true
                        }
                    }
                    webChromeClient = object : WebChromeClient() {
                        override fun onProgressChanged(view: WebView?, newProgress: Int) {
                            loadProgress = newProgress
                        }

                        override fun onConsoleMessage(msg: ConsoleMessage?): Boolean {
                            if (msg != null) {
                                val text = msg.message().orEmpty()
                                // Suppress noisy Chromium header deprecation warnings that clutter DevTools
                                if (text.contains("Unrecognized feature: 'interest-cohort'", ignoreCase = true) ||
                                    text.contains("Error with Permissions-Policy header", ignoreCase = true)
                                ) {
                                    return true
                                }
                                consoleLogs.add(
                                    DevConsoleEntry(
                                        id = (consoleSeq++).toLong(),
                                        level = msg.messageLevel().name,
                                        message = text
                                    )
                                )
                                if (consoleLogs.size > 120) consoleLogs.removeAt(0)
                            }
                            return super.onConsoleMessage(msg)
                        }
                    }
                    loadUrl(initialUrl)
                    webViewRef = this
                }
            },
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        )

        // Collapsible JS DevTools Console Drawer
        if (devToolsOpen) {
            HorizontalDivider(color = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f))
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(176.dp)
                    .background(Color(0xFF141214))
                    .testTag("browser_devtools_drawer")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF221F22))
                        .padding(horizontal = 10.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        text = "DevTools Console (${consoleLogs.size})",
                        fontFamily = MonoFontFamily,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.primary
                    )
                    Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text(
                            text = "Clear",
                            fontSize = 11.sp,
                            color = Color.White.copy(alpha = 0.78f),
                            modifier = Modifier.clickable { consoleLogs.clear() }
                        )
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close DevTools",
                            tint = Color.White.copy(alpha = 0.78f),
                            modifier = Modifier
                                .size(16.dp)
                                .clickable { devToolsOpen = false }
                        )
                    }
                }

                LazyColumn(
                    state = consoleListState,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth()
                        .padding(horizontal = 8.dp, vertical = 4.dp),
                    verticalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    if (consoleLogs.isEmpty()) {
                        item(key = "empty_console") {
                            Text(
                                text = "Console ready for ${currentHost.ifBlank { "current page" }}. Run JS below.",
                                fontFamily = MonoFontFamily,
                                fontSize = 11.sp,
                                color = Color.White.copy(alpha = 0.45f)
                            )
                        }
                    }
                    items(consoleLogs, key = { it.id }) { entry ->
                        val color = when (entry.level) {
                            "ERROR" -> Color(0xFFEF5350)
                            "WARNING" -> Color(0xFFFFB74D)
                            "IN" -> Color(0xFF8BE9FD)
                            "OUT" -> Color(0xFF8AE234)
                            else -> Color(0xFFE0E0E0)
                        }
                        Text(
                            text = "[${entry.level}] ${entry.message}",
                            fontFamily = MonoFontFamily,
                            fontSize = 11.sp,
                            color = color
                        )
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(Color(0xFF1D1A1D))
                        .padding(horizontal = 8.dp, vertical = 5.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text("> ", fontFamily = MonoFontFamily, color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
                    Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.CenterStart) {
                        if (jsCommand.isEmpty()) {
                            Text(
                                text = "Run JavaScript (e.g. document.title)",
                                fontFamily = MonoFontFamily,
                                fontSize = 12.sp,
                                color = Color.White.copy(alpha = 0.35f)
                            )
                        }
                        BasicTextField(
                            value = jsCommand,
                            onValueChange = { jsCommand = it },
                            singleLine = true,
                            textStyle = TextStyle(color = Color.White, fontFamily = MonoFontFamily, fontSize = 12.sp),
                            cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                            keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                            keyboardActions = KeyboardActions(onSend = { evaluateJs() }),
                            modifier = Modifier.fillMaxWidth().testTag("browser_js_eval_input")
                        )
                    }
                    IconButton(onClick = { evaluateJs() }, modifier = Modifier.size(28.dp)) {
                        Icon(
                            Icons.AutoMirrored.Rounded.Send,
                            contentDescription = "Evaluate JS",
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                }
            }
        }
    }
}
