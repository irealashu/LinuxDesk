package com.example.linux.audio

import android.media.AudioAttributes
import android.media.AudioDeviceCallback
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioTrack
import android.os.Build
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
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
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.math.PI
import kotlin.math.sin

data class AudioBridgeState(
    val isRunning: Boolean = false,
    val port: Int = 4713,
    val sampleRate: Int = 44100,
    val activeStreams: Int = 0,
    val bytesStreamed: Long = 0L,
    val isMuted: Boolean = false,
    val statusText: String = "Stopped"
)

/**
 * Low-Latency Linux PulseAudio / Simple-TCP PCM Audio Sink Bridge.
 * Listens on 127.0.0.1:4713 (PulseAudio module-simple-protocol-tcp format: 44.1kHz Stereo 16-bit LE PCM)
 * and streams directly into Android's low-latency AudioTrack hardware pipeline (zero runtime permissions required).
 */
class PulseAudioBridge {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val _state = MutableStateFlow(AudioBridgeState())
    val state: StateFlow<AudioBridgeState> = _state.asStateFlow()

    @Volatile
    private var serverSocket: ServerSocket? = null

    private val activeClients = java.util.Collections.synchronizedSet(mutableSetOf<Socket>())
    private val bufferMultiplier = AtomicInteger(1)
    private val needsTrackRebuild = AtomicBoolean(false)
    private var attachedAudioManager: AudioManager? = null
    private var deviceCallback: AudioDeviceCallback? = null

    @Volatile
    private var preferredSampleRate: Int = 44100

    private var listenerJob: Job? = null

    private fun resolveNativeOutputSampleRate(audioManager: AudioManager, fallback: Int = 44100): Int {
        return runCatching {
            val raw = audioManager.getProperty(AudioManager.PROPERTY_OUTPUT_SAMPLE_RATE)?.toIntOrNull()
            if (raw != null && raw in 8000..192000) raw else fallback
        }.getOrDefault(fallback)
    }

    fun attachAudioManager(audioManager: AudioManager) {
        if (attachedAudioManager === audioManager) return
        detachAudioManager()
        attachedAudioManager = audioManager
        preferredSampleRate = resolveNativeOutputSampleRate(audioManager, 44100)
        val cb = object : AudioDeviceCallback() {
            override fun onAudioDevicesAdded(addedDevices: Array<out AudioDeviceInfo>?) {
                preferredSampleRate = resolveNativeOutputSampleRate(audioManager, preferredSampleRate)
                needsTrackRebuild.set(true)
            }

            override fun onAudioDevicesRemoved(removedDevices: Array<out AudioDeviceInfo>?) {
                preferredSampleRate = resolveNativeOutputSampleRate(audioManager, preferredSampleRate)
                needsTrackRebuild.set(true)
            }
        }
        deviceCallback = cb
        runCatching { audioManager.registerAudioDeviceCallback(cb, null) }
    }

    private fun detachAudioManager() {
        val am = attachedAudioManager
        val cb = deviceCallback
        if (am != null && cb != null) {
            runCatching { am.unregisterAudioDeviceCallback(cb) }
        }
        attachedAudioManager = null
        deviceCallback = null
    }

    fun start(port: Int = 4713, sampleRate: Int = 44100) {
        if (_state.value.isRunning && _state.value.port == port) return
        stop()

        listenerJob = scope.launch {
            try {
                val bindAddr = InetAddress.getByName("127.0.0.1")
                val srv = ServerSocket(port, 4, bindAddr).apply { reuseAddress = true }
                serverSocket = srv

                _state.update {
                    it.copy(
                        isRunning = true,
                        port = port,
                        sampleRate = sampleRate,
                        statusText = "Listening on 127.0.0.1:$port (PCM16)"
                    )
                }

                while (isActive && !srv.isClosed) {
                    val client = try {
                        srv.accept()
                    } catch (_: Exception) {
                        break
                    }
                    launch { handleAudioClient(client, sampleRate) }
                }
            } catch (e: Exception) {
                _state.update {
                    it.copy(
                        isRunning = false,
                        statusText = "Audio bridge error: ${e.message ?: "port $port busy"}"
                    )
                }
            } finally {
                closeServerQuietly()
            }
        }
    }

    fun stop() {
        listenerJob?.cancel()
        listenerJob = null
        closeServerQuietly()
        val clientsSnapshot = synchronized(activeClients) { activeClients.toList() }
        clientsSnapshot.forEach { sock -> runCatching { sock.close() } }
        activeClients.clear()
        _state.update {
            it.copy(
                isRunning = false,
                activeStreams = 0,
                statusText = "Stopped"
            )
        }
    }

    fun setMuted(muted: Boolean) {
        _state.update { it.copy(isMuted = muted) }
    }

    /**
     * Plays a brief Ubuntu-inspired warm harmonic diagnostic chime through AudioTrack
     * to verify the Android low-latency audio sink pipeline.
     */
    fun playDiagnosticChime() {
        scope.launch {
            runCatching {
                val rate = 44100
                val durationSec = 0.28
                val numSamples = (rate * durationSec).toInt()
                val pcm = ShortArray(numSamples * 2)
                for (i in 0 until numSamples) {
                    val t = i.toDouble() / rate
                    val env = if (i < 600) i / 600.0 else (1.0 - (i.toDouble() / numSamples))
                    val s = (sin(2.0 * PI * 523.25 * t) * 0.5 + sin(2.0 * PI * 659.25 * t) * 0.35) * env
                    val sample = (s * Short.MAX_VALUE * 0.45).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt()).toShort()
                    pcm[i * 2] = sample
                    pcm[i * 2 + 1] = sample
                }
                val track = buildLowLatencyTrack(rate) ?: return@runCatching
                try {
                    track.play()
                    track.write(pcm, 0, pcm.size)
                    track.stop()
                } finally {
                    track.release()
                }
            }
        }
    }

    private fun handleAudioClient(client: Socket, sampleRate: Int) {
        activeClients.add(client)
        _state.update {
            it.copy(
                activeStreams = it.activeStreams + 1,
                statusText = "Streaming PCM (${it.activeStreams + 1} active)"
            )
        }

        var track = buildLowLatencyTrack(sampleRate, bufferMultiplier.get())
        var pendingBytes = 0L
        var lastStatsPushMs = System.currentTimeMillis()
        var lastUnderrunCheckMs = lastStatsPushMs
        var lastUnderrunCount = track?.underrunCount ?: 0
        try {
            client.tcpNoDelay = true
            track?.play()
            val input = client.getInputStream()
            // 4-byte frame alignment (16-bit LE stereo = 4 bytes/frame) to prevent L/R swap on partial reads
            val buffer = ByteArray(4096 + 4)
            var carry = 0
            while (scope.isActive && !client.isClosed) {
                val read = input.read(buffer, carry, 4096)
                if (read <= 0) break

                val now = System.currentTimeMillis()
                // Poll underrun count every 2s and auto-scale buffer (1x -> 2x -> 4x) on underruns
                if (now - lastUnderrunCheckMs >= 2_000L) {
                    lastUnderrunCheckMs = now
                    val curUnderruns = track?.underrunCount ?: 0
                    if (curUnderruns > lastUnderrunCount) {
                        lastUnderrunCount = curUnderruns
                        val curMult = bufferMultiplier.get()
                        val nextMult = when {
                            curMult < 2 -> 2
                            curMult < 4 -> 4
                            else -> 4
                        }
                        if (nextMult != curMult && bufferMultiplier.compareAndSet(curMult, nextMult)) {
                            needsTrackRebuild.set(true)
                        }
                    }
                }

                // Seamless AudioTrack rebuild across Bluetooth/wired route switch or buffer scaling
                if (needsTrackRebuild.compareAndSet(true, false)) {
                    runCatching { track?.stop() }
                    runCatching { track?.release() }
                    val rebuildRate = attachedAudioManager?.let {
                        resolveNativeOutputSampleRate(it, sampleRate)
                    } ?: sampleRate
                    track = buildLowLatencyTrack(rebuildRate, bufferMultiplier.get())
                    track?.play()
                    lastUnderrunCount = track?.underrunCount ?: 0
                }

                val total = carry + read
                val alignedLen = total - (total % 4)
                if (alignedLen > 0 && !_state.value.isMuted && track != null) {
                    val written = track.write(buffer, 0, alignedLen)
                    if (written < 0) break
                }
                carry = total - alignedLen
                if (carry > 0) {
                    System.arraycopy(buffer, alignedLen, buffer, 0, carry)
                }
                pendingBytes += read
                if (now - lastStatsPushMs >= 500L) {
                    val delta = pendingBytes
                    pendingBytes = 0L
                    lastStatsPushMs = now
                    _state.update { it.copy(bytesStreamed = it.bytesStreamed + delta) }
                }
            }
        } catch (_: Exception) {
            // Stream closed by Linux sender
        } finally {
            activeClients.remove(client)
            runCatching { track?.stop() }
            runCatching { track?.release() }
            runCatching { client.close() }
            val finalDelta = pendingBytes
            _state.update { state ->
                val remaining = (state.activeStreams - 1).coerceAtLeast(0)
                state.copy(
                    activeStreams = remaining,
                    bytesStreamed = state.bytesStreamed + finalDelta,
                    statusText = if (state.isRunning) {
                        if (remaining > 0) "Streaming PCM ($remaining active)"
                        else "Listening on 127.0.0.1:${state.port} (PCM16)"
                    } else "Stopped"
                )
            }
        }
    }

    private fun buildLowLatencyTrack(sampleRate: Int, bufferScale: Int = 1): AudioTrack? {
        val minBuf = AudioTrack.getMinBufferSize(
            sampleRate,
            AudioFormat.CHANNEL_OUT_STEREO,
            AudioFormat.ENCODING_PCM_16BIT
        ).coerceAtLeast(4096)
        val scaledBuf = (minBuf * bufferScale.coerceIn(1, 4)).coerceAtLeast(4096)

        return runCatching {
            val builder = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MUSIC)
                        .build()
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build()
                )
                .setBufferSizeInBytes(scaledBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)

            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                builder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
            }
            val track = builder.build()
            if (track.state != AudioTrack.STATE_INITIALIZED) {
                track.release()
                null
            } else {
                track
            }
        }.getOrNull()
    }

    private fun closeServerQuietly() {
        runCatching { serverSocket?.close() }
        serverSocket = null
    }

    fun release() {
        detachAudioManager()
        stop()
        scope.cancel()
    }
}
