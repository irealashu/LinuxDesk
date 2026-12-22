package com.example.ui.apps

import android.content.Context
import android.view.inputmethod.InputMethodManager
import androidx.compose.runtime.rememberUpdatedState
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentPaste
import androidx.compose.material.icons.rounded.DesktopWindows
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Keyboard
import androidx.compose.material.icons.rounded.LinkOff
import androidx.compose.material.icons.rounded.Mouse
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material.icons.rounded.TouchApp
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.example.linux.audio.AudioBridgeState
import com.example.linux.display.DisplayClientState
import com.example.linux.display.DisplayConnectionState
import com.example.linux.display.RfbDisplayClient
import com.example.linux.display.RfbKeySymMapper
import com.example.ui.theme.MonoFontFamily

private enum class X11InputMode(val label: String) {
    DIRECT_TOUCH("Touch"),
    TRACKPAD("Trackpad")
}

/**
 * Hardware-accelerated X11 / VNC (RFB 3.8) Display Client Surface:
 * - Zero-copy SurfaceView Canvas rendering (lockHardwareCanvas)
 * - Direct Touch & Virtual Trackpad Cursor modes
 * - Left/Middle/Right mouse buttons & X11 shortcut keys (Ctrl+C, Alt+F4, Super, Esc)
 * - Bidirectional Android <-> X11 Clipboard sync
 * - Live PulseAudio TCP PCM16 bridge controls.
 */
@Composable
fun X11DisplayApp(
    displayClient: RfbDisplayClient,
    displayState: DisplayClientState,
    audioState: AudioBridgeState,
    onConnect: (host: String, port: Int, password: String) -> Unit,
    onDisconnect: () -> Unit,
    onLaunchXvncInTerminal: () -> Unit,
    onToggleAudioBridge: () -> Unit,
    onTestAudioChime: () -> Unit,
    onSyncClipboardToX11: (String) -> Unit,
    modifier: Modifier = Modifier
) {
    val clipboard = LocalClipboardManager.current
    var hostInput by remember { mutableStateOf(displayState.host) }
    var portInput by remember { mutableStateOf(displayState.port.toString()) }
    var passwordInput by remember { mutableStateOf("") }
    var inputMode by remember { mutableStateOf(X11InputMode.DIRECT_TOUCH) }
    var viewportMode by remember { mutableStateOf(displayClient.getViewportMode()) }
    var showShortcutBar by remember { mutableStateOf(true) }

    DisposableEffect(displayClient) {
        onDispose {
            displayClient.attachSurface(null)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF141214))
            .testTag("x11_display_app")
    ) {
        // Top X11 / Audio Status & Control Bar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF1F1A1F))
                .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.weight(1f)) {
                val statusColor = when (displayState.connectionState) {
                    DisplayConnectionState.CONNECTED -> Color(0xFF4CAF50)
                    DisplayConnectionState.CONNECTING -> MaterialTheme.colorScheme.primary
                    DisplayConnectionState.ERROR -> Color(0xFFEF5350)
                    DisplayConnectionState.DISCONNECTED -> Color(0xFF9E9E9E)
                }
                Box(
                    modifier = Modifier
                        .size(8.dp)
                        .clip(CircleShape)
                        .background(statusColor)
                )
                Spacer(Modifier.width(7.dp))
                Column {
                    Text(
                        text = if (displayState.connectionState == DisplayConnectionState.CONNECTED) {
                            "${displayState.desktopName} • ${displayState.framebufferWidth}×${displayState.framebufferHeight}"
                        } else {
                            "X11 / VNC Surface (${displayState.host}:${displayState.port})"
                        },
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1
                    )
                    Text(
                        text = if (displayState.connectionState == DisplayConnectionState.CONNECTED) {
                            "${displayState.fps} FPS • Audio ${if (audioState.isRunning) ":${audioState.port}" else "Off"}"
                        } else {
                            audioState.statusText
                        },
                        fontFamily = MonoFontFamily,
                        fontSize = 10.sp,
                        color = Color.White.copy(alpha = 0.65f),
                        maxLines = 1
                    )
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(2.dp)) {
                // Viewport Mode Toggle (Fit / Fill / 1:1)
                TextButton(
                    onClick = {
                        val next = when (viewportMode) {
                            RfbDisplayClient.ViewportMode.FIT -> RfbDisplayClient.ViewportMode.FILL
                            RfbDisplayClient.ViewportMode.FILL -> RfbDisplayClient.ViewportMode.PIXEL_1_1
                            RfbDisplayClient.ViewportMode.PIXEL_1_1 -> RfbDisplayClient.ViewportMode.FIT
                        }
                        viewportMode = next
                        displayClient.setViewportMode(next)
                    },
                    contentPadding = PaddingValues(horizontal = 6.dp, vertical = 0.dp),
                    modifier = Modifier.testTag("x11_toggle_viewport_mode")
                ) {
                    Text(
                        text = when (viewportMode) {
                            RfbDisplayClient.ViewportMode.FIT -> "FIT"
                            RfbDisplayClient.ViewportMode.FILL -> "FILL"
                            RfbDisplayClient.ViewportMode.PIXEL_1_1 -> "1:1"
                        },
                        fontFamily = MonoFontFamily,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary
                    )
                }

                // Input Mode Toggle (Touch vs Trackpad)
                IconButton(
                    onClick = {
                        inputMode = if (inputMode == X11InputMode.DIRECT_TOUCH) X11InputMode.TRACKPAD else X11InputMode.DIRECT_TOUCH
                        displayClient.setVirtualCursorVisible(inputMode == X11InputMode.TRACKPAD)
                    },
                    modifier = Modifier.testTag("x11_toggle_input_mode")
                ) {
                    Icon(
                        imageVector = if (inputMode == X11InputMode.DIRECT_TOUCH) Icons.Rounded.TouchApp else Icons.Rounded.Mouse,
                        contentDescription = "Switch Touch/Trackpad Mode",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }

                // Audio Bridge Toggle
                IconButton(
                    onClick = onToggleAudioBridge,
                    modifier = Modifier.testTag("x11_toggle_audio")
                ) {
                    Icon(
                        imageVector = if (audioState.isRunning) Icons.Rounded.GraphicEq else Icons.Rounded.VolumeOff,
                        contentDescription = "Toggle PulseAudio PCM Bridge",
                        tint = if (audioState.isRunning) Color(0xFF4CAF50) else Color.White.copy(alpha = 0.6f),
                        modifier = Modifier.size(18.dp)
                    )
                }

                // Sync Android Clipboard -> X11 (skip sensitive clipboard entries on Android 13+)
                val clipContext = androidx.compose.ui.platform.LocalContext.current
                IconButton(
                    onClick = {
                        val cm = clipContext.getSystemService(Context.CLIPBOARD_SERVICE) as? android.content.ClipboardManager
                        val clip = cm?.primaryClip
                        val isSensitive = if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
                            clip?.description?.extras?.getBoolean(android.content.ClipDescription.EXTRA_IS_SENSITIVE, false) == true
                        } else false
                        if (!isSensitive) {
                            val text = clipboard.getText()?.text ?: ""
                            if (text.isNotEmpty()) onSyncClipboardToX11(text)
                        }
                    },
                    modifier = Modifier.testTag("x11_sync_clipboard")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.ContentPaste,
                        contentDescription = "Push Android Clipboard to X11",
                        tint = Color.White.copy(alpha = 0.85f),
                        modifier = Modifier.size(17.dp)
                    )
                }

                if (displayState.connectionState == DisplayConnectionState.CONNECTED) {
                    IconButton(
                        onClick = { showShortcutBar = !showShortcutBar }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Keyboard,
                            contentDescription = "Toggle X11 Shortcut Bar",
                            tint = if (showShortcutBar) MaterialTheme.colorScheme.primary else Color.White.copy(alpha = 0.7f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = { displayClient.requestFullRefresh() }
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Refresh,
                            contentDescription = "Force Framebuffer Refresh",
                            tint = Color.White.copy(alpha = 0.8f),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    IconButton(
                        onClick = onDisconnect,
                        modifier = Modifier.testTag("x11_disconnect_btn")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.LinkOff,
                            contentDescription = "Disconnect X11 Display",
                            tint = Color(0xFFEF5350),
                            modifier = Modifier.size(18.dp)
                        )
                    }
                }
            }
        }

        // Main Area: Live Hardware SurfaceView OR Connection Launcher Card
        if (displayState.connectionState == DisplayConnectionState.CONNECTED) {
            val latestInputMode by rememberUpdatedState(inputMode)
            val latestViewportMode by rememberUpdatedState(viewportMode)
            val latestDisplayState by rememberUpdatedState(displayState)
            var surfaceViewRef by remember { mutableStateOf<SurfaceView?>(null) }

            Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
                AndroidView(
                    factory = { ctx ->
                        val vpRect = android.graphics.Rect()
                        var lastTrackX = 0f
                        var lastTrackY = 0f
                        var downX = 0f
                        var downY = 0f
                        var downTimeMs = 0L
                        var maxPointerCount = 1
                        var movedInTrackpad = false
                        SurfaceView(ctx).apply {
                            isFocusable = true
                            isFocusableInTouchMode = true
                            surfaceViewRef = this
                            holder.addCallback(object : SurfaceHolder.Callback {
                                override fun surfaceCreated(holder: SurfaceHolder) {
                                    displayClient.attachSurface(holder)
                                }

                                override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {
                                    displayClient.attachSurface(holder)
                                }

                                override fun surfaceDestroyed(holder: SurfaceHolder) {
                                    displayClient.attachSurface(null)
                                }
                            })

                            setOnHoverListener { view, ev ->
                                if (ev.isFromSource(android.view.InputDevice.SOURCE_MOUSE)) {
                                    val fbW = latestDisplayState.framebufferWidth
                                    val fbH = latestDisplayState.framebufferHeight
                                    if (fbW > 0 && fbH > 0) {
                                        RfbDisplayClient.computeViewportRectInto(view.width, view.height, fbW, fbH, latestViewportMode, vpRect)
                                        val relX = ((ev.x - vpRect.left) / vpRect.width().coerceAtLeast(1) * fbW).toInt()
                                        val relY = ((ev.y - vpRect.top) / vpRect.height().coerceAtLeast(1) * fbH).toInt()
                                        displayClient.sendPointerEvent(relX, relY, 0)
                                        return@setOnHoverListener true
                                    }
                                }
                                false
                            }

                            setOnGenericMotionListener { view, ev ->
                                if (ev.action == MotionEvent.ACTION_SCROLL) {
                                    val vScroll = ev.getAxisValue(MotionEvent.AXIS_VSCROLL)
                                    val fbW = latestDisplayState.framebufferWidth
                                    val fbH = latestDisplayState.framebufferHeight
                                    if (fbW > 0 && fbH > 0 && vScroll != 0f) {
                                        RfbDisplayClient.computeViewportRectInto(view.width, view.height, fbW, fbH, latestViewportMode, vpRect)
                                        val relX = ((ev.x - vpRect.left) / vpRect.width().coerceAtLeast(1) * fbW).toInt()
                                        val relY = ((ev.y - vpRect.top) / vpRect.height().coerceAtLeast(1) * fbH).toInt()
                                        val btnMask = if (vScroll > 0f) 8 else 16 // RFB Button 4 (scroll up) / Button 5 (scroll down)
                                        displayClient.sendPointerEvent(relX, relY, btnMask)
                                        displayClient.sendPointerEvent(relX, relY, 0)
                                        return@setOnGenericMotionListener true
                                    }
                                }
                                false
                            }

                            setOnKeyListener { _, keyCode, event ->
                                val sym = RfbKeySymMapper.mapAndroidKeyCode(keyCode, event.unicodeChar)
                                if (sym != null) {
                                    when (event.action) {
                                        KeyEvent.ACTION_DOWN -> displayClient.sendKeyEvent(sym, true)
                                        KeyEvent.ACTION_UP -> displayClient.sendKeyEvent(sym, false)
                                    }
                                    true
                                } else {
                                    false
                                }
                            }

                            setOnTouchListener { view, ev ->
                                val fbW = latestDisplayState.framebufferWidth
                                val fbH = latestDisplayState.framebufferHeight
                                if (fbW <= 0 || fbH <= 0) return@setOnTouchListener false
                                RfbDisplayClient.computeViewportRectInto(view.width, view.height, fbW, fbH, latestViewportMode, vpRect)

                                if (latestInputMode == X11InputMode.DIRECT_TOUCH) {
                                    val relX = ((ev.x - vpRect.left) / vpRect.width().coerceAtLeast(1) * fbW).toInt()
                                    val relY = ((ev.y - vpRect.top) / vpRect.height().coerceAtLeast(1) * fbH).toInt()
                                    val isRightClick = ev.pointerCount >= 2
                                    when (ev.actionMasked) {
                                        MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                                            view.requestFocus()
                                            displayClient.sendPointerEvent(relX, relY, if (isRightClick) 4 else 1)
                                        }
                                        MotionEvent.ACTION_MOVE -> {
                                            displayClient.sendPointerEvent(relX, relY, if (isRightClick) 4 else 1)
                                        }
                                        MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                                            displayClient.sendPointerEvent(relX, relY, 0)
                                        }
                                    }
                                } else {
                                    // Relative Trackpad Mode with tap-to-click & two-finger right-click
                                    when (ev.actionMasked) {
                                        MotionEvent.ACTION_DOWN -> {
                                            view.requestFocus()
                                            lastTrackX = ev.x
                                            lastTrackY = ev.y
                                            downX = ev.x
                                            downY = ev.y
                                            downTimeMs = System.currentTimeMillis()
                                            maxPointerCount = 1
                                            movedInTrackpad = false
                                        }
                                        MotionEvent.ACTION_POINTER_DOWN -> {
                                            maxPointerCount = maxOf(maxPointerCount, ev.pointerCount)
                                        }
                                        MotionEvent.ACTION_MOVE -> {
                                            val dx = ((ev.x - lastTrackX) * 1.4f).toInt()
                                            val dy = ((ev.y - lastTrackY) * 1.4f).toInt()
                                            lastTrackX = ev.x
                                            lastTrackY = ev.y
                                            if (kotlin.math.abs(ev.x - downX) > 12f || kotlin.math.abs(ev.y - downY) > 12f) {
                                                movedInTrackpad = true
                                            }
                                            val (cx, cy) = displayClient.getVirtualCursorPosition()
                                            displayClient.sendPointerEvent(cx + dx, cy + dy, 0)
                                        }
                                        MotionEvent.ACTION_UP -> {
                                            val elapsed = System.currentTimeMillis() - downTimeMs
                                            if (!movedInTrackpad && elapsed < 300L) {
                                                val (cx, cy) = displayClient.getVirtualCursorPosition()
                                                val btn = if (maxPointerCount >= 2) 4 else 1
                                                displayClient.sendPointerEvent(cx, cy, btn)
                                                displayClient.sendPointerEvent(cx, cy, 0)
                                            }
                                        }
                                    }
                                }
                                true
                            }
                        }
                    },
                    modifier = Modifier
                        .fillMaxSize()
                        .testTag("x11_surface_view")
                )

                // Soft Keyboard floating trigger for touch-only typing into X11 apps
                IconButton(
                    onClick = {
                        surfaceViewRef?.let { sv ->
                            sv.requestFocus()
                            val imm = sv.context.getSystemService(Context.INPUT_METHOD_SERVICE) as? InputMethodManager
                            imm?.showSoftInput(sv, InputMethodManager.SHOW_FORCED)
                        }
                    },
                    modifier = Modifier
                        .align(Alignment.BottomEnd)
                        .padding(8.dp)
                        .clip(CircleShape)
                        .background(Color(0xAA1A161A))
                        .size(36.dp)
                        .testTag("x11_soft_keyboard_btn")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Keyboard,
                        contentDescription = "Show Soft Keyboard",
                        tint = Color.White.copy(alpha = 0.9f),
                        modifier = Modifier.size(18.dp)
                    )
                }
            }

            if (showShortcutBar) {
                X11ControlStrip(
                    displayClient = displayClient,
                    inputMode = inputMode
                )
            }
        } else {
            // Connection & Server Setup Dashboard
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
                    .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF211C21)),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Rounded.DesktopWindows, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(22.dp))
                            Spacer(Modifier.width(8.dp))
                            Column {
                                Text(
                                    text = "Hardware-Accelerated X11 / VNC Client",
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.Bold
                                )
                                Text(
                                    text = "RFB 3.8 SurfaceView renderer for XFCE, LXQt, GNOME & GUI Linux apps",
                                    color = Color.White.copy(alpha = 0.68f),
                                    style = MaterialTheme.typography.bodySmall
                                )
                            }
                        }

                        if (!displayState.errorMessage.isNullOrBlank()) {
                            Text(
                                text = "Connection status: ${displayState.errorMessage}",
                                fontFamily = MonoFontFamily,
                                fontSize = 11.sp,
                                color = Color(0xFFEF9A9A),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(Color(0x33EF5350))
                                    .padding(10.dp)
                            )
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = hostInput,
                                onValueChange = { hostInput = it },
                                label = { Text("Host") },
                                singleLine = true,
                                modifier = Modifier.weight(1.6f).testTag("x11_host_input")
                            )
                            OutlinedTextField(
                                value = portInput,
                                onValueChange = { portInput = it.filter { ch -> ch.isDigit() } },
                                label = { Text("Port") },
                                singleLine = true,
                                modifier = Modifier.weight(0.9f).testTag("x11_port_input")
                            )
                        }

                        OutlinedTextField(
                            value = passwordInput,
                            onValueChange = { passwordInput = it },
                            label = { Text("VNC Password (optional)") },
                            singleLine = true,
                            visualTransformation = PasswordVisualTransformation(),
                            modifier = Modifier.fillMaxWidth().testTag("x11_password_input")
                        )

                        // Quick Endpoint Presets
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            PresetChip("Xvnc :1 (5901)") { hostInput = "127.0.0.1"; portInput = "5901" }
                            PresetChip("X11 :0 (5900)") { hostInput = "127.0.0.1"; portInput = "5900" }
                            PresetChip("QEMU (5902)") { hostInput = "127.0.0.1"; portInput = "5902" }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = {
                                    val p = portInput.toIntOrNull() ?: 5901
                                    onConnect(hostInput, p, passwordInput)
                                },
                                enabled = displayState.connectionState != DisplayConnectionState.CONNECTING,
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.weight(1f).testTag("x11_connect_btn")
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text(
                                    if (displayState.connectionState == DisplayConnectionState.CONNECTING) "Connecting…" else "Connect Surface"
                                )
                            }

                            OutlinedButton(
                                onClick = onLaunchXvncInTerminal,
                                shape = RoundedCornerShape(10.dp),
                                modifier = Modifier.testTag("x11_launch_server_btn")
                            ) {
                                Icon(Icons.Rounded.Terminal, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(16.dp))
                                Spacer(Modifier.width(5.dp))
                                Text("Start Xvnc", color = Color.White, fontSize = 12.sp)
                            }
                        }
                    }
                }

                // PulseAudio Low-Latency PCM Bridge Card
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFF211C21)),
                    shape = RoundedCornerShape(14.dp)
                ) {
                    Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = Color(0xFF26A69A), modifier = Modifier.size(20.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(
                                    text = "PulseAudio TCP PCM Bridge",
                                    color = Color.White,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                            Text(
                                text = if (audioState.isRunning) "ACTIVE" else "OFF",
                                fontFamily = MonoFontFamily,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (audioState.isRunning) Color(0xFF4CAF50) else Color.White.copy(alpha = 0.5f)
                            )
                        }
                        Text(
                            text = "export PULSE_SERVER=tcp:127.0.0.1:${audioState.port}\nexport DISPLAY=:1",
                            fontFamily = MonoFontFamily,
                            fontSize = 11.sp,
                            color = Color(0xFFA5D6A7),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .background(Color(0xFF141114))
                                .padding(10.dp)
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedButton(
                                onClick = onToggleAudioBridge,
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("audio_bridge_toggle_btn")
                            ) {
                                Text(
                                    if (audioState.isRunning) "Stop Audio Sink" else "Start Audio Sink",
                                    color = Color.White,
                                    fontSize = 12.sp
                                )
                            }
                            OutlinedButton(
                                onClick = onTestAudioChime,
                                shape = RoundedCornerShape(8.dp),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                                modifier = Modifier.testTag("audio_bridge_test_btn")
                            ) {
                                Text("Test Chime", color = MaterialTheme.colorScheme.primary, fontSize = 12.sp)
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun X11ControlStrip(
    displayClient: RfbDisplayClient,
    inputMode: X11InputMode
) {
    var ctrlLatched by remember { mutableStateOf(false) }
    var altLatched by remember { mutableStateOf(false) }
    var shiftLatched by remember { mutableStateOf(false) }
    var superLatched by remember { mutableStateOf(false) }

    fun toggleMod(sym: Int, currentlyLatched: Boolean, setter: (Boolean) -> Unit) {
        val next = !currentlyLatched
        setter(next)
        displayClient.sendKeyEvent(sym, next)
    }

    HorizontalDivider(color = Color.White.copy(alpha = 0.1f))
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFF1D181D))
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 6.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        val clickAtCursor: (Int) -> Unit = { mask ->
            val (cx, cy) = displayClient.getVirtualCursorPosition()
            displayClient.sendPointerEvent(cx, cy, mask)
            displayClient.sendPointerEvent(cx, cy, 0)
        }
        X11KeyPill("L-Click") { clickAtCursor(1) }
        X11KeyPill("R-Click") { clickAtCursor(4) }
        X11KeyPill("Esc") { displayClient.sendKeyPress(RfbKeySymMapper.KEYSYM_ESCAPE) }
        X11KeyPill("Tab") { displayClient.sendKeyPress(RfbKeySymMapper.KEYSYM_TAB) }
        X11KeyPill(if (shiftLatched) "Shift*" else "Shift") { toggleMod(RfbKeySymMapper.KEYSYM_SHIFT_L, shiftLatched) { shiftLatched = it } }
        X11KeyPill(if (ctrlLatched) "Ctrl*" else "Ctrl") { toggleMod(RfbKeySymMapper.KEYSYM_CONTROL_L, ctrlLatched) { ctrlLatched = it } }
        X11KeyPill(if (altLatched) "Alt*" else "Alt") { toggleMod(RfbKeySymMapper.KEYSYM_ALT_L, altLatched) { altLatched = it } }
        X11KeyPill(if (superLatched) "Super*" else "Super") { toggleMod(RfbKeySymMapper.KEYSYM_SUPER_L, superLatched) { superLatched = it } }
        X11KeyPill("Ctrl+C") { displayClient.sendKeyCombo(RfbKeySymMapper.KEYSYM_CONTROL_L, 'c'.code) }
        X11KeyPill("Alt+F4") { displayClient.sendKeyCombo(RfbKeySymMapper.KEYSYM_ALT_L, RfbKeySymMapper.KEYSYM_F4) }
        X11KeyPill("←") { displayClient.sendKeyPress(RfbKeySymMapper.KEYSYM_LEFT) }
        X11KeyPill("↑") { displayClient.sendKeyPress(RfbKeySymMapper.KEYSYM_UP) }
        X11KeyPill("↓") { displayClient.sendKeyPress(RfbKeySymMapper.KEYSYM_DOWN) }
        X11KeyPill("→") { displayClient.sendKeyPress(RfbKeySymMapper.KEYSYM_RIGHT) }
        for (fn in 1..12) {
            val sym = RfbKeySymMapper.KEYSYM_F1 + (fn - 1)
            X11KeyPill("F$fn") { displayClient.sendKeyPress(sym) }
        }
        Text(
            text = inputMode.label,
            fontFamily = MonoFontFamily,
            fontSize = 10.sp,
            color = MaterialTheme.colorScheme.primary
        )
    }
}

@Composable
private fun X11KeyPill(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(6.dp))
            .background(Color.White.copy(alpha = 0.1f))
            .border(0.75.dp, Color.White.copy(alpha = 0.14f), RoundedCornerShape(6.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 8.dp, vertical = 5.dp)
    ) {
        Text(label, fontFamily = MonoFontFamily, fontSize = 11.sp, color = Color.White, fontWeight = FontWeight.Medium)
    }
}

@Composable
private fun PresetChip(label: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .clip(RoundedCornerShape(8.dp))
            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.15f))
            .border(0.75.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f), RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 9.dp, vertical = 5.dp)
    ) {
        Text(label, fontFamily = MonoFontFamily, fontSize = 10.sp, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
    }
}
