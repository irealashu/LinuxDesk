package com.example.linux.display

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.view.KeyEvent
import android.view.SurfaceHolder
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.nio.charset.StandardCharsets
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import javax.crypto.Cipher
import javax.crypto.spec.SecretKeySpec

enum class DisplayConnectionState {
    DISCONNECTED,
    CONNECTING,
    CONNECTED,
    ERROR
}

data class DisplayClientState(
    val connectionState: DisplayConnectionState = DisplayConnectionState.DISCONNECTED,
    val host: String = "127.0.0.1",
    val port: Int = 5901,
    val desktopName: String = "LinuxDesk X11",
    val framebufferWidth: Int = 0,
    val framebufferHeight: Int = 0,
    val fps: Int = 0,
    val bytesReceived: Long = 0L,
    val lastClipboardFromServer: String? = null,
    val errorMessage: String? = null
)

/**
 * Hardware-accelerated RFB 3.8 (VNC / Xvnc / X11) Display Client.
 * - Supports Security Type 1 (None) and Type 2 (VNC DES Challenge-Response)
 * - Supports Raw (0), CopyRect (1), and DesktopSize (-223) framebuffer updates
 * - Renders directly onto an Android SurfaceView using hardware Canvas (lockHardwareCanvas)
 * - Forwards Pointer, Scroll, X11 KeySym, and bidirectional ClientCutText / ServerCutText clipboard events.
 */
class RfbDisplayClient(
    private val onServerClipboardText: (String) -> Unit = {}
) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(DisplayClientState())
    val state: StateFlow<DisplayClientState> = _state.asStateFlow()

    @Volatile
    private var socket: Socket? = null

    @Volatile
    private var output: DataOutputStream? = null

    @Volatile
    private var surfaceHolder: SurfaceHolder? = null

    @Volatile
    private var framebufferBitmap: Bitmap? = null

    private val bitmapLock = Any()
    private val surfaceLock = Any()
    private val writeLock = Any()
    private val sessionGeneration = AtomicLong(0L)
    private var sessionJob: Job? = null
    private val outboundQueue = kotlinx.coroutines.channels.Channel<() -> Unit>(kotlinx.coroutines.channels.Channel.UNLIMITED)

    init {
        scope.launch {
            for (action in outboundQueue) {
                runCatching { action() }
            }
        }
    }

    private var rawScratch = ByteArray(0)
    private var pixelScratch = IntArray(0)
    private val cachedDstRect = Rect()

    private val frameCounter = AtomicInteger(0)
    private val totalBytes = AtomicLong(0L)
    private var lastFpsWindowMs = 0L

    private val cursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.WHITE
        style = Paint.Style.FILL
    }
    private val cursorStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = Color.BLACK
        style = Paint.Style.STROKE
        strokeWidth = 2.5f
    }

    @Volatile
    private var virtualCursorX: Int = 0

    @Volatile
    private var virtualCursorY: Int = 0

    @Volatile
    private var showVirtualCursor: Boolean = false

    enum class ViewportMode { FIT, FILL, PIXEL_1_1 }

    @Volatile
    private var viewportMode: ViewportMode = ViewportMode.FIT

    fun setViewportMode(mode: ViewportMode) {
        viewportMode = mode
        renderToSurface()
    }

    fun getViewportMode(): ViewportMode = viewportMode

    fun attachSurface(holder: SurfaceHolder?) {
        surfaceHolder = holder
        if (holder != null) {
            renderToSurface()
        }
    }

    fun setVirtualCursorVisible(visible: Boolean) {
        showVirtualCursor = visible
        renderToSurface()
    }

    fun getVirtualCursorPosition(): Pair<Int, Int> = virtualCursorX to virtualCursorY

    fun connect(host: String, port: Int, password: String = "") {
        disconnect()
        val cleanHost = host.trim().ifBlank { "127.0.0.1" }
        val cleanPort = port.coerceIn(1, 65535)

        _state.update {
            it.copy(
                connectionState = DisplayConnectionState.CONNECTING,
                host = cleanHost,
                port = cleanPort,
                errorMessage = null,
                fps = 0
            )
        }

        val myGen = sessionGeneration.incrementAndGet()
        sessionJob = scope.launch {
            try {
                val sock = Socket()
                sock.tcpNoDelay = true
                sock.soTimeout = 15_000
                sock.connect(InetSocketAddress(cleanHost, cleanPort), 5_000)
                sock.soTimeout = 0 // blocking stream after connect
                socket = sock

                val input = DataInputStream(BufferedInputStream(sock.getInputStream(), 65536))
                val out = DataOutputStream(BufferedOutputStream(sock.getOutputStream(), 16384))
                output = out

                // 1. ProtocolVersion handshake (12 bytes: "RFB 003.008\n")
                val versionBuf = ByteArray(12)
                input.readFully(versionBuf)
                val serverVer = String(versionBuf, StandardCharsets.US_ASCII)
                if (!serverVer.startsWith("RFB ")) {
                    throw IllegalStateException("Not an RFB/VNC server (banner: ${serverVer.trim()})")
                }
                val minorVer = serverVer.substring(8, 11).toIntOrNull() ?: 8
                val clientBanner = if (minorVer >= 8) "RFB 003.008\n" else "RFB 003.003\n"
                synchronized(writeLock) {
                    out.write(clientBanner.toByteArray(StandardCharsets.US_ASCII))
                    out.flush()
                }

                // 2. Security handshake
                if (minorVer >= 7) {
                    val count = input.readUnsignedByte()
                    if (count == 0) {
                        val reasonLen = input.readInt().coerceIn(0, 4096)
                        val reasonBytes = ByteArray(reasonLen)
                        input.readFully(reasonBytes)
                        throw IllegalStateException(String(reasonBytes, StandardCharsets.UTF_8))
                    }
                    val types = ByteArray(count)
                    input.readFully(types)
                    val chosen = when {
                        types.contains(1.toByte()) -> 1
                        types.contains(2.toByte()) -> 2
                        else -> throw IllegalStateException("Unsupported VNC security types: ${types.joinToString()}")
                    }
                    synchronized(writeLock) {
                        out.writeByte(chosen)
                        out.flush()
                    }
                    if (chosen == 2) {
                        performVncDesAuth(input, out, password)
                    }
                    if (minorVer >= 8) {
                        val secResult = input.readInt()
                        if (secResult != 0) {
                            throw IllegalStateException("VNC authentication rejected (code $secResult)")
                        }
                    }
                } else {
                    val secType = input.readInt()
                    when (secType) {
                        0 -> {
                            val reasonLen = input.readInt().coerceIn(0, 4096)
                            val reasonBytes = ByteArray(reasonLen)
                            input.readFully(reasonBytes)
                            val reason = String(reasonBytes, StandardCharsets.UTF_8).ifBlank { "Connection rejected" }
                            throw IllegalStateException("VNC server error: $reason")
                        }
                        1 -> Unit
                        2 -> {
                            performVncDesAuth(input, out, password)
                            val res = input.readInt()
                            if (res != 0) throw IllegalStateException("VNC authentication failed")
                        }
                        else -> throw IllegalStateException("Unsupported RFB 3.3 security type: $secType")
                    }
                }

                // 3. ClientInit (shared desktop = 1)
                synchronized(writeLock) {
                    out.writeByte(1)
                    out.flush()
                }

                // 4. ServerInit
                val fbW = input.readUnsignedShort().coerceIn(64, 4096)
                val fbH = input.readUnsignedShort().coerceIn(64, 4096)
                val pixelFormatSkip = ByteArray(16)
                input.readFully(pixelFormatSkip)
                val nameLen = input.readInt().coerceIn(0, 1024)
                val nameBytes = ByteArray(nameLen)
                input.readFully(nameBytes)
                val desktopName = String(nameBytes, StandardCharsets.UTF_8).ifBlank { "Linux X11" }

                allocateFramebuffer(fbW, fbH)
                virtualCursorX = fbW / 2
                virtualCursorY = fbH / 2

                // 5. Request 32-bit true-color BGRA/ARGB pixel format (little endian)
                sendSetPixelFormat(out)
                // 6. Advertise Raw (0), CopyRect (1), DesktopSize (-223)
                sendSetEncodings(out)

                lastFpsWindowMs = System.currentTimeMillis()
                frameCounter.set(0)
                totalBytes.set(0L)

                _state.update {
                    it.copy(
                        connectionState = DisplayConnectionState.CONNECTED,
                        desktopName = desktopName,
                        framebufferWidth = fbW,
                        framebufferHeight = fbH,
                        errorMessage = null
                    )
                }

                // Initial full framebuffer request
                sendFramebufferUpdateRequest(out, incremental = false, x = 0, y = 0, w = fbW, h = fbH)

                // 7. Server-to-Client Message Loop
                while (isActive && !sock.isClosed) {
                    val msgType = input.readUnsignedByte()
                    when (msgType) {
                        0 -> { // FramebufferUpdate
                            input.readUnsignedByte() // padding
                            val numRects = input.readUnsignedShort()
                            var currentW = _state.value.framebufferWidth
                            var currentH = _state.value.framebufferHeight
                            var desktopResized = false

                            for (i in 0 until numRects) {
                                val rx = input.readUnsignedShort()
                                val ry = input.readUnsignedShort()
                                val rw = input.readUnsignedShort()
                                val rh = input.readUnsignedShort()
                                val encoding = input.readInt()

                                when (encoding) {
                                    0 -> { // Raw
                                        val byteCountLong = rw.toLong() * rh.toLong() * 4L
                                        if (byteCountLong < 0L || byteCountLong > 64L * 1024L * 1024L) {
                                            throw IllegalStateException("Invalid Raw rectangle size: ${rw}x${rh}")
                                        }
                                        val byteCount = byteCountLong.toInt()
                                        if (rawScratch.size < byteCount) {
                                            rawScratch = ByteArray(byteCount)
                                        }
                                        input.readFully(rawScratch, 0, byteCount)
                                        totalBytes.addAndGet(byteCountLong)
                                        blitRawRectangle(rx, ry, rw, rh, rawScratch, byteCount)
                                    }
                                    1 -> { // CopyRect
                                        val srcX = input.readUnsignedShort()
                                        val srcY = input.readUnsignedShort()
                                        copyRectangle(srcX, srcY, rx, ry, rw, rh)
                                    }
                                    -223 -> { // DesktopSize pseudo-encoding
                                        currentW = rw.coerceIn(64, 4096)
                                        currentH = rh.coerceIn(64, 4096)
                                        allocateFramebuffer(currentW, currentH)
                                        desktopResized = true
                                        _state.update {
                                            it.copy(framebufferWidth = currentW, framebufferHeight = currentH)
                                        }
                                    }
                                    else -> {
                                        throw IllegalStateException("Unsupported RFB encoding: $encoding")
                                    }
                                }
                            }

                            renderToSurface()
                            trackFps()
                            sendFramebufferUpdateRequest(out, incremental = !desktopResized, x = 0, y = 0, w = currentW, h = currentH)
                        }
                        1 -> { // SetColourMapEntries (skip)
                            input.readUnsignedByte()
                            input.readUnsignedShort()
                            val count = input.readUnsignedShort()
                            val skip = ByteArray(count * 6)
                            input.readFully(skip)
                        }
                        2 -> { // Bell
                            // Ignored silently
                        }
                        3 -> { // ServerCutText (Clipboard sync from Linux X11 -> Android)
                            input.readUnsignedByte()
                            input.readUnsignedShort()
                            val rawLen = input.readInt()
                            val safeTotal = if (rawLen < 0) 0L else rawLen.toLong()
                            val toRead = minOf(safeTotal, 65536L).toInt()
                            val textBytes = ByteArray(toRead)
                            if (toRead > 0) {
                                input.readFully(textBytes)
                            }
                            // Drain any remaining bytes beyond 64KB so the RFB stream stays synchronized
                            var remaining = safeTotal - toRead
                            val drainBuf = ByteArray(4096)
                            while (remaining > 0L) {
                                val step = minOf(remaining, drainBuf.size.toLong()).toInt()
                                input.readFully(drainBuf, 0, step)
                                remaining -= step
                            }
                            val clipText = String(textBytes, StandardCharsets.ISO_8859_1)
                            _state.update { it.copy(lastClipboardFromServer = clipText) }
                            onServerClipboardText(clipText)
                        }
                        else -> {
                            // Unknown message type — disconnect cleanly
                            break
                        }
                    }
                }
            } catch (e: Exception) {
                if (sessionGeneration.get() == myGen && isActive) {
                    _state.update {
                        it.copy(
                            connectionState = DisplayConnectionState.ERROR,
                            errorMessage = e.message ?: "Connection refused on $cleanHost:$cleanPort"
                        )
                    }
                }
            } finally {
                if (sessionGeneration.get() == myGen) {
                    closeSocketQuietly()
                }
            }
        }
    }

    fun disconnect() {
        sessionGeneration.incrementAndGet()
        sessionJob?.cancel()
        sessionJob = null
        closeSocketQuietly()
        _state.update {
            it.copy(
                connectionState = DisplayConnectionState.DISCONNECTED,
                fps = 0
            )
        }
    }

    fun sendPointerEvent(x: Int, y: Int, buttonMask: Int) {
        val fbW = _state.value.framebufferWidth
        val fbH = _state.value.framebufferHeight
        if (fbW <= 0 || fbH <= 0) return
        val clampedX = x.coerceIn(0, fbW - 1)
        val clampedY = y.coerceIn(0, fbH - 1)
        virtualCursorX = clampedX
        virtualCursorY = clampedY
        if (showVirtualCursor) renderToSurface()

        outboundQueue.trySend {
            synchronized(writeLock) {
                val out = output ?: return@synchronized
                out.writeByte(5) // PointerEvent
                out.writeByte(buttonMask and 0xFF)
                out.writeShort(clampedX)
                out.writeShort(clampedY)
                out.flush()
            }
        }
    }

    fun sendKeyEvent(keySym: Int, down: Boolean) {
        outboundQueue.trySend {
            synchronized(writeLock) {
                val out = output ?: return@synchronized
                out.writeByte(4) // KeyEvent
                out.writeByte(if (down) 1 else 0)
                out.writeShort(0) // padding
                out.writeInt(keySym)
                out.flush()
            }
        }
    }

    fun sendKeyPress(keySym: Int) {
        sendKeyEvent(keySym, true)
        sendKeyEvent(keySym, false)
    }

    fun sendKeyCombo(modifierKeySym: Int, keySym: Int) {
        outboundQueue.trySend {
            synchronized(writeLock) {
                val out = output ?: return@synchronized
                fun writeKey(sym: Int, pressed: Boolean) {
                    out.writeByte(4)
                    out.writeByte(if (pressed) 1 else 0)
                    out.writeShort(0)
                    out.writeInt(sym)
                }
                writeKey(modifierKeySym, true)
                writeKey(keySym, true)
                writeKey(keySym, false)
                writeKey(modifierKeySym, false)
                out.flush()
            }
        }
    }

    fun sendClientClipboardText(text: String) {
        val bytes = text.toByteArray(StandardCharsets.ISO_8859_1)
        outboundQueue.trySend {
            synchronized(writeLock) {
                val out = output ?: return@synchronized
                out.writeByte(6) // ClientCutText
                out.writeByte(0)
                out.writeShort(0)
                out.writeInt(bytes.size)
                out.write(bytes)
                out.flush()
            }
        }
    }

    fun requestFullRefresh() {
        val w = _state.value.framebufferWidth
        val h = _state.value.framebufferHeight
        if (w <= 0 || h <= 0) return
        outboundQueue.trySend {
            val out = output ?: return@trySend
            sendFramebufferUpdateRequest(out, incremental = false, x = 0, y = 0, w = w, h = h)
        }
    }

    fun release() {
        disconnect()
        synchronized(bitmapLock) {
            framebufferBitmap?.recycle()
            framebufferBitmap = null
        }
        scope.cancel()
    }

    private fun performVncDesAuth(input: DataInputStream, out: DataOutputStream, password: String) {
        val challenge = ByteArray(16)
        input.readFully(challenge)
        val encrypted = encryptVncChallenge(challenge, password)
        synchronized(writeLock) {
            out.write(encrypted)
            out.flush()
        }
    }

    private fun sendSetPixelFormat(out: DataOutputStream) {
        synchronized(writeLock) {
            out.writeByte(0) // SetPixelFormat
            out.writeByte(0); out.writeByte(0); out.writeByte(0) // padding
            out.writeByte(32) // bits-per-pixel
            out.writeByte(24) // depth
            out.writeByte(0)  // big-endian-flag = little endian
            out.writeByte(1)  // true-colour-flag
            out.writeShort(255) // red-max
            out.writeShort(255) // green-max
            out.writeShort(255) // blue-max
            out.writeByte(16) // red-shift
            out.writeByte(8)  // green-shift
            out.writeByte(0)  // blue-shift
            out.writeByte(0); out.writeByte(0); out.writeByte(0) // padding
            out.flush()
        }
    }

    private fun sendSetEncodings(out: DataOutputStream) {
        val encodings = intArrayOf(0, 1, -223) // Raw, CopyRect, DesktopSize
        synchronized(writeLock) {
            out.writeByte(2) // SetEncodings
            out.writeByte(0) // padding
            out.writeShort(encodings.size)
            encodings.forEach { out.writeInt(it) }
            out.flush()
        }
    }

    private fun sendFramebufferUpdateRequest(
        out: DataOutputStream,
        incremental: Boolean,
        x: Int,
        y: Int,
        w: Int,
        h: Int
    ) {
        synchronized(writeLock) {
            out.writeByte(3) // FramebufferUpdateRequest
            out.writeByte(if (incremental) 1 else 0)
            out.writeShort(x)
            out.writeShort(y)
            out.writeShort(w)
            out.writeShort(h)
            out.flush()
        }
    }

    private fun allocateFramebuffer(width: Int, height: Int) {
        synchronized(bitmapLock) {
            framebufferBitmap?.recycle()
            framebufferBitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).apply {
                eraseColor(Color.rgb(20, 18, 20))
            }
        }
    }

    private fun blitRawRectangle(x: Int, y: Int, w: Int, h: Int, rawBytes: ByteArray, byteCount: Int) {
        synchronized(bitmapLock) {
            val bmp = framebufferBitmap ?: return
            if (w <= 0 || h <= 0 || x + w > bmp.width || y + h > bmp.height) return
            val pixelCount = w * h
            if (pixelScratch.size < pixelCount) {
                pixelScratch = IntArray(pixelCount)
            }
            val pixels = pixelScratch
            var idx = 0
            var byteIdx = 0
            while (idx < pixelCount && byteIdx + 3 < byteCount) {
                val b = rawBytes[byteIdx].toInt() and 0xFF
                val g = rawBytes[byteIdx + 1].toInt() and 0xFF
                val r = rawBytes[byteIdx + 2].toInt() and 0xFF
                pixels[idx] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                idx++
                byteIdx += 4
            }
            bmp.setPixels(pixels, 0, w, x, y, w, h)
        }
    }

    private fun copyRectangle(srcX: Int, srcY: Int, dstX: Int, dstY: Int, w: Int, h: Int) {
        synchronized(bitmapLock) {
            val bmp = framebufferBitmap ?: return
            if (w <= 0 || h <= 0) return
            if (srcX + w > bmp.width || srcY + h > bmp.height) return
            if (dstX + w > bmp.width || dstY + h > bmp.height) return
            val pixelCount = w * h
            if (pixelScratch.size < pixelCount) {
                pixelScratch = IntArray(pixelCount)
            }
            bmp.getPixels(pixelScratch, 0, w, srcX, srcY, w, h)
            bmp.setPixels(pixelScratch, 0, w, dstX, dstY, w, h)
        }
    }

    private fun renderToSurface() {
        synchronized(surfaceLock) {
            val holder = surfaceHolder ?: return
            if (!holder.surface.isValid) return
            val canvas: Canvas = try {
                holder.lockHardwareCanvas()
            } catch (_: Throwable) {
                try {
                    holder.lockCanvas()
                } catch (_: Throwable) {
                    null
                }
            } ?: return

            try {
                canvas.drawColor(Color.rgb(18, 16, 18))
                synchronized(bitmapLock) {
                    val bmp = framebufferBitmap
                    if (bmp != null && !bmp.isRecycled) {
                        computeViewportRectInto(canvas.width, canvas.height, bmp.width, bmp.height, viewportMode, cachedDstRect)
                        canvas.drawBitmap(bmp, null, cachedDstRect, null)
                        if (showVirtualCursor) {
                            val scaleX = cachedDstRect.width().toFloat() / bmp.width.coerceAtLeast(1)
                            val scaleY = cachedDstRect.height().toFloat() / bmp.height.coerceAtLeast(1)
                            val cx = cachedDstRect.left + virtualCursorX * scaleX
                            val cy = cachedDstRect.top + virtualCursorY * scaleY
                            canvas.drawCircle(cx, cy, 8f, cursorPaint)
                            canvas.drawCircle(cx, cy, 8f, cursorStrokePaint)
                        }
                    }
                }
            } finally {
                runCatching { holder.unlockCanvasAndPost(canvas) }
            }
        }
    }

    private fun trackFps() {
        val count = frameCounter.incrementAndGet()
        val now = System.currentTimeMillis()
        val elapsed = now - lastFpsWindowMs
        if (elapsed >= 1000L) {
            val fps = ((count * 1000L) / elapsed).toInt().coerceAtMost(120)
            frameCounter.set(0)
            lastFpsWindowMs = now
            _state.update { it.copy(fps = fps, bytesReceived = totalBytes.get()) }
        }
    }

    private fun closeSocketQuietly() {
        runCatching { output?.close() }
        runCatching { socket?.close() }
        output = null
        socket = null
    }

    companion object {
        fun computeViewportRectInto(
            viewW: Int,
            viewH: Int,
            fbW: Int,
            fbH: Int,
            mode: ViewportMode,
            out: Rect
        ) {
            if (viewW <= 0 || viewH <= 0 || fbW <= 0 || fbH <= 0) {
                out.set(0, 0, viewW, viewH)
                return
            }
            when (mode) {
                ViewportMode.FIT -> computeAspectFitRectInto(viewW, viewH, fbW, fbH, out)
                ViewportMode.FILL -> {
                    val scale = maxOf(viewW.toFloat() / fbW.toFloat(), viewH.toFloat() / fbH.toFloat())
                    val drawW = (fbW * scale).toInt()
                    val drawH = (fbH * scale).toInt()
                    val left = (viewW - drawW) / 2
                    val top = (viewH - drawH) / 2
                    out.set(left, top, left + drawW, top + drawH)
                }
                ViewportMode.PIXEL_1_1 -> {
                    val left = (viewW - fbW) / 2
                    val top = (viewH - fbH) / 2
                    out.set(left, top, left + fbW, top + fbH)
                }
            }
        }

        fun computeAspectFitRectInto(viewW: Int, viewH: Int, fbW: Int, fbH: Int, out: Rect) {
            if (viewW <= 0 || viewH <= 0 || fbW <= 0 || fbH <= 0) {
                out.set(0, 0, viewW, viewH)
                return
            }
            val scale = minOf(viewW.toFloat() / fbW.toFloat(), viewH.toFloat() / fbH.toFloat())
            val drawW = (fbW * scale).toInt()
            val drawH = (fbH * scale).toInt()
            val left = (viewW - drawW) / 2
            val top = (viewH - drawH) / 2
            out.set(left, top, left + drawW, top + drawH)
        }

        fun computeAspectFitRect(viewW: Int, viewH: Int, fbW: Int, fbH: Int): Rect {
            val rect = Rect()
            computeAspectFitRectInto(viewW, viewH, fbW, fbH, rect)
            return rect
        }

        /**
         * Standard RFB 3.8 VNC Auth (RFC 6143 §7.2.2):
         * Key is 8 bytes padded with zeros, with each byte's bit order reversed before DES-ECB encryption.
         */
        fun encryptVncChallenge(challenge: ByteArray, password: String): ByteArray {
            val keyBytes = ByteArray(8)
            val pwBytes = password.toByteArray(StandardCharsets.ISO_8859_1)
            for (i in 0 until minOf(8, pwBytes.size)) {
                keyBytes[i] = reverseBits(pwBytes[i])
            }
            val cipher = Cipher.getInstance("DES/ECB/NoPadding")
            cipher.init(Cipher.ENCRYPT_MODE, SecretKeySpec(keyBytes, "DES"))
            return cipher.doFinal(challenge.copyOf(16))
        }

        fun reverseBits(b: Byte): Byte {
            var v = b.toInt() and 0xFF
            var out = 0
            for (i in 0 until 8) {
                out = (out shl 1) or (v and 1)
                v = v ushr 1
            }
            return out.toByte()
        }
    }
}

/**
 * Translates Android hardware/software KeyEvents to standard X11 KeySyms for RFB KeyEvent injection.
 */
object RfbKeySymMapper {
    const val KEYSYM_BACKSPACE = 0xFF08
    const val KEYSYM_TAB = 0xFF09
    const val KEYSYM_RETURN = 0xFF0D
    const val KEYSYM_ESCAPE = 0xFF1B
    const val KEYSYM_DELETE = 0xFFFF
    const val KEYSYM_HOME = 0xFF50
    const val KEYSYM_LEFT = 0xFF51
    const val KEYSYM_UP = 0xFF52
    const val KEYSYM_RIGHT = 0xFF53
    const val KEYSYM_DOWN = 0xFF54
    const val KEYSYM_PAGE_UP = 0xFF55
    const val KEYSYM_PAGE_DOWN = 0xFF56
    const val KEYSYM_END = 0xFF57
    const val KEYSYM_SHIFT_L = 0xFFE1
    const val KEYSYM_SHIFT_R = 0xFFE2
    const val KEYSYM_CONTROL_L = 0xFFE3
    const val KEYSYM_CAPS_LOCK = 0xFFE5
    const val KEYSYM_ALT_L = 0xFFE9
    const val KEYSYM_SUPER_L = 0xFFEB
    const val KEYSYM_F1 = 0xFFBE
    const val KEYSYM_F4 = 0xFFC1

    fun mapAndroidKeyCode(keyCode: Int, unicodeChar: Int = 0): Int? {
        return when (keyCode) {
            KeyEvent.KEYCODE_DEL -> KEYSYM_BACKSPACE
            KeyEvent.KEYCODE_FORWARD_DEL -> KEYSYM_DELETE
            KeyEvent.KEYCODE_TAB -> KEYSYM_TAB
            KeyEvent.KEYCODE_ENTER, KeyEvent.KEYCODE_NUMPAD_ENTER -> KEYSYM_RETURN
            KeyEvent.KEYCODE_ESCAPE -> KEYSYM_ESCAPE
            KeyEvent.KEYCODE_DPAD_LEFT -> KEYSYM_LEFT
            KeyEvent.KEYCODE_DPAD_UP -> KEYSYM_UP
            KeyEvent.KEYCODE_DPAD_RIGHT -> KEYSYM_RIGHT
            KeyEvent.KEYCODE_DPAD_DOWN -> KEYSYM_DOWN
            KeyEvent.KEYCODE_MOVE_HOME -> KEYSYM_HOME
            KeyEvent.KEYCODE_MOVE_END -> KEYSYM_END
            KeyEvent.KEYCODE_PAGE_UP -> KEYSYM_PAGE_UP
            KeyEvent.KEYCODE_PAGE_DOWN -> KEYSYM_PAGE_DOWN
            KeyEvent.KEYCODE_SHIFT_LEFT -> KEYSYM_SHIFT_L
            KeyEvent.KEYCODE_SHIFT_RIGHT -> KEYSYM_SHIFT_R
            KeyEvent.KEYCODE_CAPS_LOCK -> KEYSYM_CAPS_LOCK
            KeyEvent.KEYCODE_CTRL_LEFT, KeyEvent.KEYCODE_CTRL_RIGHT -> KEYSYM_CONTROL_L
            KeyEvent.KEYCODE_ALT_LEFT, KeyEvent.KEYCODE_ALT_RIGHT -> KEYSYM_ALT_L
            KeyEvent.KEYCODE_META_LEFT, KeyEvent.KEYCODE_META_RIGHT -> KEYSYM_SUPER_L
            in KeyEvent.KEYCODE_F1..KeyEvent.KEYCODE_F12 -> KEYSYM_F1 + (keyCode - KeyEvent.KEYCODE_F1)
            else -> {
                when {
                    unicodeChar in 0x20..0x7E -> unicodeChar
                    unicodeChar > 0x7E -> 0x01000000 or unicodeChar
                    // Ctrl+<letter> produces control char 1..26 or keyCode KEYCODE_A..KEYCODE_Z
                    keyCode in KeyEvent.KEYCODE_A..KeyEvent.KEYCODE_Z -> 'a'.code + (keyCode - KeyEvent.KEYCODE_A)
                    keyCode in KeyEvent.KEYCODE_0..KeyEvent.KEYCODE_9 -> '0'.code + (keyCode - KeyEvent.KEYCODE_0)
                    else -> null
                }
            }
        }
    }
}
