package com.example.ui.apps

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.media.MediaPlayer
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.MusicNote
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Repeat
import androidx.compose.material.icons.rounded.SkipNext
import androidx.compose.material.icons.rounded.SkipPrevious
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.linux.LinuxFilesystem
import com.example.ui.theme.MonoFontFamily
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale
import kotlin.math.PI
import kotlin.math.sin
import kotlin.random.Random

private val AUDIO_EXTS = setOf("mp3", "wav", "ogg", "m4a", "flac", "aac")

private enum class AmbientPreset(val title: String, val subtitle: String) {
    WARM_LOFI("Warm Lo-Fi Pad", "C Maj7 ambient focus chord"),
    SOFT_RAIN("Soft Rain Noise", "Filtered pink-noise ambience"),
    REF_440("440 Hz Reference Tone", "Pure sine audio test")
}

private fun scanLocalAudioFiles(filesystem: LinuxFilesystem): List<File> {
    val dirs = listOf(filesystem.musicDir, filesystem.downloadsDir, filesystem.desktopDir)
    return dirs.flatMap { dir ->
        dir.listFiles { f -> f.isFile && f.extension.lowercase(Locale.US) in AUDIO_EXTS }?.toList().orEmpty()
    }.distinctBy { it.absolutePath }.sortedBy { it.name.lowercase(Locale.US) }
}

private fun formatDurationMs(ms: Int): String {
    val totalSec = (ms / 1000).coerceAtLeast(0)
    return String.format(Locale.US, "%d:%02d", totalSec / 60, totalSec % 60)
}

@Composable
fun MediaPlayerApp(
    filesystem: LinuxFilesystem,
    initialFilePath: String?,
    onImportAudioUri: (Uri) -> Unit,
    fsRevision: Int = 0,
    modifier: Modifier = Modifier
) {
    var tracks by remember { mutableStateOf<List<File>>(emptyList()) }
    LaunchedEffect(fsRevision) {
        tracks = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) {
            scanLocalAudioFiles(filesystem)
        }
    }
    var currentIndex by remember { mutableIntStateOf(-1) }
    var isPlaying by remember { mutableStateOf(false) }
    var positionMs by remember { mutableIntStateOf(0) }
    var durationMs by remember { mutableIntStateOf(0) }
    var repeatOne by remember { mutableStateOf(false) }
    var activeAmbient by remember { mutableStateOf<AmbientPreset?>(null) }

    val mediaPlayerHolder = remember { mutableStateOf<MediaPlayer?>(null) }

    val audioPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            onImportAudioUri(uri)
        }
    }

    fun stopFilePlayback() {
        mediaPlayerHolder.value?.runCatching {
            if (isPlaying) stop()
            release()
        }
        mediaPlayerHolder.value = null
        isPlaying = false
        positionMs = 0
        durationMs = 0
    }

    fun playTrackAt(index: Int) {
        if (index !in tracks.indices) return
        activeAmbient = null
        stopFilePlayback()
        val file = tracks[index]
        val mp = MediaPlayer()
        runCatching {
            mp.setDataSource(file.absolutePath)
            mp.setOnPreparedListener { player ->
                durationMs = player.duration.coerceAtLeast(0)
                player.isLooping = repeatOne
                player.start()
                isPlaying = true
            }
            mp.setOnCompletionListener {
                if (!repeatOne && tracks.isNotEmpty()) {
                    val next = (index + 1) % tracks.size
                    if (next != index) playTrackAt(next) else isPlaying = false
                }
            }
            mp.prepareAsync()
            mediaPlayerHolder.value = mp
            currentIndex = index
        }.onFailure {
            mp.release()
            isPlaying = false
        }
    }

    LaunchedEffect(initialFilePath) {
        tracks = scanLocalAudioFiles(filesystem)
        if (!initialFilePath.isNullOrBlank()) {
            val target = filesystem.resolveToRealFile(initialFilePath)
            val idx = tracks.indexOfFirst { it.absolutePath == target.absolutePath }
            if (idx >= 0) playTrackAt(idx)
        }
    }

    // Poll MediaPlayer playback position
    LaunchedEffect(isPlaying, mediaPlayerHolder.value) {
        while (isPlaying && mediaPlayerHolder.value != null) {
            mediaPlayerHolder.value?.runCatching {
                positionMs = currentPosition.coerceAtLeast(0)
                durationMs = duration.coerceAtLeast(1)
            }
            delay(350L)
        }
    }

    // Real-time procedural AudioTrack ambient focus generator
    LaunchedEffect(activeAmbient) {
        val preset = activeAmbient ?: return@LaunchedEffect
        stopFilePlayback()
        withContext(Dispatchers.IO) {
            val sampleRate = 22050
            val minBuf = AudioTrack.getMinBufferSize(
                sampleRate,
                AudioFormat.CHANNEL_OUT_MONO,
                AudioFormat.ENCODING_PCM_16BIT
            ).coerceAtLeast(4096)
            val track = AudioTrack.Builder()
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
                        .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                        .build()
                )
                .setBufferSizeInBytes(minBuf)
                .setTransferMode(AudioTrack.MODE_STREAM)
                .build()
            val buf = ShortArray(1024)
            var phase = 0L
            var b0 = 0.0; var b1 = 0.0; var b2 = 0.0
            try {
                track.play()
                while (isActive) {
                    for (i in buf.indices) {
                        val t = (phase + i).toDouble() / sampleRate
                        val sample = when (preset) {
                            AmbientPreset.WARM_LOFI -> {
                                val mod = 0.85 + 0.15 * sin(2.0 * PI * 0.25 * t)
                                (sin(2.0 * PI * 261.63 * t) * 0.28 +
                                    sin(2.0 * PI * 329.63 * t) * 0.22 +
                                    sin(2.0 * PI * 392.00 * t) * 0.20 +
                                    sin(2.0 * PI * 493.88 * t) * 0.16) * mod * 0.25
                            }
                            AmbientPreset.SOFT_RAIN -> {
                                val white = Random.nextDouble(-1.0, 1.0)
                                b0 = 0.997 * b0 + white * 0.029
                                b1 = 0.985 * b1 + white * 0.032
                                b2 = 0.950 * b2 + white * 0.048
                                (b0 + b1 + b2 + white * 0.04) * 0.35
                            }
                            AmbientPreset.REF_440 -> sin(2.0 * PI * 440.0 * t) * 0.18
                        }
                        buf[i] = (sample.coerceIn(-1.0, 1.0) * Short.MAX_VALUE).toInt().toShort()
                    }
                    phase += buf.size
                    track.write(buf, 0, buf.size)
                }
            } finally {
                runCatching { track.stop() }
                runCatching { track.release() }
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            activeAmbient = null
            stopFilePlayback()
        }
    }

    val accent = MaterialTheme.colorScheme.primary
    val currentFile = tracks.getOrNull(currentIndex)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .padding(14.dp)
            .testTag("media_player_app"),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        // Now Playing Hero Deck
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(16.dp))
                .background(
                    Brush.linearGradient(
                        listOf(
                            accent.copy(alpha = 0.22f),
                            MaterialTheme.colorScheme.surface
                        )
                    )
                )
                .border(0.75.dp, accent.copy(alpha = 0.35f), RoundedCornerShape(16.dp))
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Box(
                    modifier = Modifier
                        .size(52.dp)
                        .clip(RoundedCornerShape(14.dp))
                        .background(accent.copy(alpha = 0.24f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(
                        imageVector = if (activeAmbient != null) Icons.Rounded.GraphicEq else Icons.Rounded.MusicNote,
                        contentDescription = null,
                        tint = accent,
                        modifier = Modifier.size(28.dp)
                    )
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = activeAmbient?.title ?: currentFile?.nameWithoutExtension ?: "Ready to Play",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        text = activeAmbient?.subtitle ?: currentFile?.parentFile?.name?.let { "~/$it" } ?: "Pick a local audio file or start ambient synth",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1
                    )
                }
                OutlinedButton(
                    onClick = { audioPicker.launch(arrayOf("audio/*")) },
                    shape = RoundedCornerShape(10.dp),
                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 6.dp),
                    modifier = Modifier.testTag("media_import_btn")
                ) {
                    Icon(Icons.Rounded.FolderOpen, contentDescription = null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Import", fontSize = 11.sp)
                }
            }

            if (activeAmbient == null) {
                Slider(
                    value = if (durationMs > 0) positionMs.toFloat() / durationMs.toFloat() else 0f,
                    onValueChange = { frac ->
                        val target = (frac * durationMs).toInt()
                        positionMs = target
                        mediaPlayerHolder.value?.runCatching { seekTo(target) }
                    },
                    enabled = currentFile != null,
                    colors = SliderDefaults.colors(thumbColor = accent, activeTrackColor = accent)
                )
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Text(formatDurationMs(positionMs), fontFamily = MonoFontFamily, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text(formatDurationMs(durationMs), fontFamily = MonoFontFamily, fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.Center,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = { repeatOne = !repeatOne; mediaPlayerHolder.value?.isLooping = repeatOne }) {
                    Icon(Icons.Rounded.Repeat, contentDescription = "Repeat Track", tint = if (repeatOne) accent else MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(
                    onClick = { if (tracks.isNotEmpty()) playTrackAt((currentIndex - 1 + tracks.size) % tracks.size) },
                    enabled = tracks.isNotEmpty()
                ) {
                    Icon(Icons.Rounded.SkipPrevious, contentDescription = "Previous Track")
                }
                Button(
                    onClick = {
                        when {
                            activeAmbient != null -> activeAmbient = null
                            mediaPlayerHolder.value != null -> {
                                val mp = mediaPlayerHolder.value!!
                                if (isPlaying) { mp.pause(); isPlaying = false }
                                else { mp.start(); isPlaying = true }
                            }
                            tracks.isNotEmpty() -> playTrackAt(0)
                            else -> activeAmbient = AmbientPreset.WARM_LOFI
                        }
                    },
                    shape = CircleShape,
                    contentPadding = PaddingValues(14.dp),
                    modifier = Modifier.testTag("media_play_pause_btn")
                ) {
                    val active = isPlaying || activeAmbient != null
                    Icon(if (active) Icons.Rounded.Pause else Icons.Rounded.PlayArrow, contentDescription = if (active) "Pause" else "Play")
                }
                IconButton(
                    onClick = { if (tracks.isNotEmpty()) playTrackAt((currentIndex + 1) % tracks.size) },
                    enabled = tracks.isNotEmpty()
                ) {
                    Icon(Icons.Rounded.SkipNext, contentDescription = "Next Track")
                }
            }
        }

        // Built-in Ambient Focus Synthesizer
        Text("Built-In Focus Ambience (Live PCM Synth)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold, color = accent)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            AmbientPreset.entries.forEach { preset ->
                val selected = activeAmbient == preset
                Column(
                    modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(12.dp))
                        .background(if (selected) accent.copy(alpha = 0.20f) else MaterialTheme.colorScheme.surface)
                        .border(
                            width = if (selected) 1.2.dp else 0.75.dp,
                            color = if (selected) accent else MaterialTheme.colorScheme.outline.copy(alpha = 0.35f),
                            shape = RoundedCornerShape(12.dp)
                        )
                        .clickable { activeAmbient = if (selected) null else preset }
                        .padding(10.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    Icon(Icons.Rounded.GraphicEq, contentDescription = null, tint = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.height(4.dp))
                    Text(preset.title, fontSize = 11.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        // Local Library
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Local Library (~/Music & ~/Downloads)", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
            TextButton(onClick = { tracks = scanLocalAudioFiles(filesystem) }) {
                Text("Refresh", fontSize = 12.sp)
            }
        }

        if (tracks.isEmpty()) {
            Box(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(16.dp),
                contentAlignment = Alignment.Center
            ) {
                Text(
                    text = "No local MP3/WAV/FLAC files in ~/Music yet. Tap Import to add audio tracks, or play built-in Focus Ambience above.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        } else {
            LazyColumn(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                itemsIndexed(tracks, key = { _, f -> f.absolutePath }) { idx, file ->
                    val selected = idx == currentIndex && activeAmbient == null
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (selected) accent.copy(alpha = 0.16f) else MaterialTheme.colorScheme.surface)
                            .border(0.75.dp, if (selected) accent else MaterialTheme.colorScheme.outline.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
                            .clickable { playTrackAt(idx) }
                            .padding(horizontal = 12.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Icon(Icons.Rounded.AudioFile, contentDescription = null, tint = if (selected) accent else MaterialTheme.colorScheme.onSurfaceVariant)
                        Column(modifier = Modifier.weight(1f)) {
                            Text(file.nameWithoutExtension, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text("${file.extension.uppercase(Locale.US)} • ${file.length() / 1024} KB", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TextButton(onClick: () -> Unit, content: @Composable () -> Unit) {
    androidx.compose.material3.TextButton(onClick = onClick) { content() }
}
