package com.example.ui.apps

import android.util.Base64
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Dns
import androidx.compose.material.icons.rounded.Http
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.ui.theme.MonoFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONObject
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URLDecoder
import java.net.URLEncoder
import java.security.MessageDigest
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID
import java.util.concurrent.TimeUnit

@Composable
fun NetworkToolsApp(
    onNotify: (String, String) -> Unit,
    modifier: Modifier = Modifier
) {
    var activeTab by remember { mutableIntStateOf(0) }
    val tabs = listOf(
        "HTTP Client" to Icons.Rounded.Http,
        "DNS & Ports" to Icons.Rounded.Dns,
        "Dev Tools" to Icons.Rounded.Code
    )

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .testTag("network_tools_app")
    ) {
        TabRow(selectedTabIndex = activeTab, containerColor = MaterialTheme.colorScheme.surface) {
            tabs.forEachIndexed { idx, (label, icon) ->
                Tab(
                    selected = activeTab == idx,
                    onClick = { activeTab = idx },
                    text = { Text(label, maxLines = 1, fontSize = 12.sp) },
                    icon = { Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp)) }
                )
            }
        }
        when (activeTab) {
            0 -> HttpClientTab(onNotify = onNotify, modifier = Modifier.weight(1f))
            1 -> DnsPortProbeTab(modifier = Modifier.weight(1f))
            else -> DevConvertersTab(onNotify = onNotify, modifier = Modifier.weight(1f))
        }
    }
}

@Composable
private fun HttpClientTab(onNotify: (String, String) -> Unit, modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    val clipboard = LocalClipboardManager.current
    val client = remember {
        OkHttpClient.Builder()
            .connectTimeout(10, TimeUnit.SECONDS)
            .readTimeout(15, TimeUnit.SECONDS)
            .build()
    }
    var method by remember { mutableStateOf("GET") }
    var urlText by remember { mutableStateOf("https://httpbin.org/get") }
    var bodyText by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var statusSummary by remember { mutableStateOf("Ready • Send an HTTP request") }
    var responseOutput by remember { mutableStateOf("") }
    val accent = MaterialTheme.colorScheme.primary

    fun sendRequest() {
        val target = urlText.trim()
        if (target.isEmpty() || loading) return
        loading = true
        statusSummary = "Requesting $method $target..."
        scope.launch {
            val started = System.currentTimeMillis()
            val (summary, body) = withContext(Dispatchers.IO) {
                runCatching {
                    val reqBuilder = Request.Builder().url(target)
                    if (method == "POST" || method == "PUT") {
                        reqBuilder.method(method, bodyText.toRequestBody("application/json; charset=utf-8".toMediaType()))
                    } else {
                        reqBuilder.method(method, null)
                    }
                    client.newCall(reqBuilder.build()).execute().use { resp ->
                        val elapsed = System.currentTimeMillis() - started
                        val raw = resp.body?.string().orEmpty().take(32_000)
                        val formatted = prettyJsonOrRaw(raw)
                        "HTTP ${resp.code} ${resp.message} • ${elapsed} ms • ${raw.length} chars" to formatted
                    }
                }.getOrElse { err ->
                    "Error (${System.currentTimeMillis() - started} ms)" to (err.message ?: "Request failed")
                }
            }
            statusSummary = summary
            responseOutput = body
            loading = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            listOf("GET", "POST", "PUT", "DELETE").forEach { m ->
                FilterChip(selected = method == m, onClick = { method = m }, label = { Text(m, fontSize = 11.sp) })
            }
        }
        OutlinedTextField(
            value = urlText,
            onValueChange = { urlText = it },
            label = { Text("Request URL") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("net_http_url_input")
        )
        if (method == "POST" || method == "PUT") {
            OutlinedTextField(
                value = bodyText,
                onValueChange = { bodyText = it },
                label = { Text("JSON Body") },
                minLines = 3,
                modifier = Modifier.fillMaxWidth()
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            Button(
                onClick = { sendRequest() },
                enabled = !loading,
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag("net_http_send_btn")
            ) {
                Icon(Icons.Rounded.Send, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text(if (loading) "Sending..." else "Send $method")
            }
            if (responseOutput.isNotEmpty()) {
                OutlinedButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(responseOutput))
                        onNotify("Copied", "HTTP response copied to clipboard")
                    },
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Copy", fontSize = 12.sp)
                }
            }
        }
        Text(statusSummary, fontFamily = MonoFontFamily, fontSize = 12.sp, color = accent, fontWeight = FontWeight.SemiBold)
        if (responseOutput.isNotEmpty()) {
            Text(
                text = responseOutput,
                fontFamily = MonoFontFamily,
                fontSize = 11.sp,
                color = MaterialTheme.colorScheme.onSurface,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                    .padding(12.dp)
            )
        }
    }
}

@Composable
private fun DnsPortProbeTab(modifier: Modifier = Modifier) {
    val scope = rememberCoroutineScope()
    var hostInput by remember { mutableStateOf("google.com") }
    var portInput by remember { mutableStateOf("443") }
    var running by remember { mutableStateOf(false) }
    var report by remember { mutableStateOf("Enter a hostname/IP and TCP port to run DNS resolution + socket latency test.") }
    val accent = MaterialTheme.colorScheme.primary

    fun runProbe(host: String, port: Int) {
        if (running) return
        running = true
        report = "Probing $host:$port..."
        scope.launch {
            report = withContext(Dispatchers.IO) {
                buildString {
                    val dnsStart = System.currentTimeMillis()
                    val addrs = runCatching { InetAddress.getAllByName(host).toList() }.getOrElse {
                        appendLine("DNS Lookup Failed: ${it.message}")
                        return@buildString
                    }
                    val dnsMs = System.currentTimeMillis() - dnsStart
                    appendLine("DNS Resolved (${dnsMs} ms):")
                    addrs.forEach { appendLine("  • ${it.hostAddress} (${it.canonicalHostName})") }
                    appendLine()
                    val tcpStart = System.currentTimeMillis()
                    val tcpResult = runCatching {
                        Socket().use { sock ->
                            sock.connect(InetSocketAddress(addrs.first(), port), 4000)
                        }
                        "OPEN (${System.currentTimeMillis() - tcpStart} ms TCP connect)"
                    }.getOrElse { err ->
                        "CLOSED / UNREACHABLE (${err.message})"
                    }
                    appendLine("TCP Port $port: $tcpResult")
                }
            }
            running = false
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = hostInput,
                onValueChange = { hostInput = it },
                label = { Text("Host / IP") },
                singleLine = true,
                modifier = Modifier.weight(2f)
            )
            OutlinedTextField(
                value = portInput,
                onValueChange = { portInput = it.filter(Char::isDigit).take(5) },
                label = { Text("Port") },
                singleLine = true,
                modifier = Modifier.weight(1f)
            )
        }
        Row(horizontalArrangement = Arrangement.spacedBy(6.dp), modifier = Modifier.horizontalScroll(rememberScrollState())) {
            listOf(
                "google.com:443" to ("google.com" to 443),
                "SSH :8022" to ("127.0.0.1" to 8022),
                "VNC :5901" to ("127.0.0.1" to 5901),
                "Dev :8080" to ("127.0.0.1" to 8080)
            ).forEach { (label, target) ->
                FilterChip(
                    selected = hostInput == target.first && portInput == target.second.toString(),
                    onClick = {
                        hostInput = target.first
                        portInput = target.second.toString()
                        runProbe(target.first, target.second)
                    },
                    label = { Text(label, fontSize = 11.sp) }
                )
            }
        }
        Button(
            onClick = { runProbe(hostInput.trim().ifBlank { "127.0.0.1" }, portInput.toIntOrNull() ?: 443) },
            enabled = !running,
            shape = RoundedCornerShape(10.dp)
        ) {
            Text(if (running) "Probing..." else "Run DNS & TCP Probe")
        }
        Text(
            text = report,
            fontFamily = MonoFontFamily,
            fontSize = 12.sp,
            color = accent,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(10.dp))
                .background(MaterialTheme.colorScheme.surface)
                .border(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                .padding(12.dp)
        )
    }
}

@Composable
private fun DevConvertersTab(onNotify: (String, String) -> Unit, modifier: Modifier = Modifier) {
    val clipboard = LocalClipboardManager.current
    var input by remember { mutableStateOf("{\"app\":\"LinuxDesk\",\"status\":\"ready\"}") }
    var output by remember { mutableStateOf("") }

    fun digestHex(algo: String, text: String): String =
        MessageDigest.getInstance(algo).digest(text.toByteArray()).joinToString("") { "%02x".format(it) }

    Column(
        modifier = modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        OutlinedTextField(
            value = input,
            onValueChange = { input = it },
            label = { Text("Input Text / JSON / Epoch") },
            minLines = 3,
            modifier = Modifier.fillMaxWidth().testTag("dev_tools_input")
        )
        val actions = listOf(
            "Base64 Enc" to { Base64.encodeToString(input.toByteArray(), Base64.NO_WRAP) },
            "Base64 Dec" to { runCatching { String(Base64.decode(input.trim(), Base64.DEFAULT)) }.getOrElse { "Invalid Base64" } },
            "URL Enc" to { URLEncoder.encode(input, "UTF-8") },
            "URL Dec" to { runCatching { URLDecoder.decode(input, "UTF-8") }.getOrElse { "Invalid URL encoding" } },
            "SHA-256" to { digestHex("SHA-256", input) },
            "MD5" to { digestHex("MD5", input) },
            "JSON Pretty" to { prettyJsonOrRaw(input) },
            "UUID v4" to { UUID.randomUUID().toString() },
            "Unix Now" to {
                val sec = System.currentTimeMillis() / 1000L
                val iso = SimpleDateFormat("yyyy-MM-dd'T'HH:mm:ssZ", Locale.US).format(Date(sec * 1000L))
                "$sec  ($iso)"
            }
        )
        actions.chunked(3).forEach { row ->
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                row.forEach { (label, fn) ->
                    OutlinedButton(
                        onClick = { output = fn() },
                        shape = RoundedCornerShape(8.dp),
                        contentPadding = PaddingValues(horizontal = 6.dp, vertical = 6.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text(label, fontSize = 11.sp, maxLines = 1)
                    }
                }
            }
        }
        if (output.isNotEmpty()) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text("Output", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.SemiBold)
                OutlinedButton(
                    onClick = {
                        clipboard.setText(AnnotatedString(output))
                        onNotify("Copied", "Output copied to clipboard")
                    },
                    shape = RoundedCornerShape(8.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                ) {
                    Text("Copy", fontSize = 11.sp)
                }
            }
            Text(
                text = output,
                fontFamily = MonoFontFamily,
                fontSize = 12.sp,
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .border(0.75.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f), RoundedCornerShape(10.dp))
                    .padding(12.dp)
            )
        }
    }
}

private fun prettyJsonOrRaw(raw: String): String {
    val trimmed = raw.trim()
    return runCatching {
        when {
            trimmed.startsWith("{") -> JSONObject(trimmed).toString(2)
            trimmed.startsWith("[") -> JSONArray(trimmed).toString(2)
            else -> raw
        }
    }.getOrDefault(raw)
}
