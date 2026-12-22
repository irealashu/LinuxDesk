package com.example.ui.apps

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.NavigateBefore
import androidx.compose.material.icons.automirrored.rounded.NavigateNext
import androidx.compose.material.icons.automirrored.rounded.RotateRight
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.linux.LinuxFilesystem
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

private val IMAGE_EXTENSIONS = setOf("png", "jpg", "jpeg", "webp", "gif", "bmp")

private data class DecodedImageState(
    val bitmap: ImageBitmap? = null,
    val widthPx: Int = 0,
    val heightPx: Int = 0,
    val fileSizeBytes: Long = 0L,
    val isLoading: Boolean = false,
    val error: String? = null
)

/**
 * Software-safe local image decoder (avoids Coil hardware-bitmap blank frames & stale file cache).
 */
internal fun decodeLocalImageBitmap(file: File, maxDim: Int = 4096): Pair<Bitmap, Pair<Int, Int>>? {
    if (!file.exists() || !file.isFile || file.length() <= 0L) return null
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null

    var sampleSize = 1
    while (bounds.outWidth / sampleSize > maxDim || bounds.outHeight / sampleSize > maxDim) {
        sampleSize *= 2
    }
    val opts = BitmapFactory.Options().apply {
        inSampleSize = sampleSize
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    val bmp = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
    return bmp to (bounds.outWidth to bounds.outHeight)
}

@Composable
fun ImageViewerApp(
    imageVirtualPath: String?,
    filesystem: LinuxFilesystem,
    onImportImage: (Uri) -> Unit,
    fsRevision: Int = 0,
    modifier: Modifier = Modifier
) {
    var activeVirtualPath by remember(imageVirtualPath) { mutableStateOf(imageVirtualPath) }
    var scale by remember(activeVirtualPath) { mutableFloatStateOf(1f) }
    var rotationDeg by remember(activeVirtualPath) { mutableFloatStateOf(0f) }
    var offsetX by remember(activeVirtualPath) { mutableFloatStateOf(0f) }
    var offsetY by remember(activeVirtualPath) { mutableFloatStateOf(0f) }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null) onImportImage(uri)
    }

    val realFile = remember(activeVirtualPath, fsRevision) {
        activeVirtualPath?.let { filesystem.resolveToRealFile(it) }?.takeIf { it.exists() && it.isFile }
    }

    val siblingImages = remember(realFile?.parentFile?.absolutePath, realFile?.lastModified(), fsRevision) {
        val dir = realFile?.parentFile ?: filesystem.picturesDir
        dir.listFiles()
            ?.filter { it.isFile && it.extension.lowercase(Locale.US) in IMAGE_EXTENSIONS }
            ?.sortedByDescending { it.lastModified() }
            .orEmpty()
    }
    LaunchedEffect(fsRevision, siblingImages) {
        if (activeVirtualPath == null && siblingImages.isNotEmpty()) {
            activeVirtualPath = filesystem.toVirtualPath(siblingImages.first())
        }
    }
    val currentSiblingIdx = remember(siblingImages, realFile?.absolutePath) {
        if (realFile == null) -1
        else siblingImages.indexOfFirst { it.absolutePath == realFile.absolutePath }
    }

    var decoded by remember { mutableStateOf(DecodedImageState()) }
    val fileStamp = realFile?.let { "${it.absolutePath}:${it.lastModified()}:${it.length()}" }

    LaunchedEffect(fileStamp) {
        if (realFile == null) {
            decoded = DecodedImageState()
            return@LaunchedEffect
        }
        decoded = DecodedImageState(isLoading = true, fileSizeBytes = realFile.length())
        val loaded = withContext(Dispatchers.IO) { decodeLocalImageBitmap(realFile) }
        decoded = if (loaded != null) {
            val (bmp, dims) = loaded
            DecodedImageState(
                bitmap = bmp.asImageBitmap(),
                widthPx = dims.first,
                heightPx = dims.second,
                fileSizeBytes = realFile.length(),
                isLoading = false,
                error = null
            )
        } else {
            DecodedImageState(
                fileSizeBytes = realFile.length(),
                isLoading = false,
                error = "Could not decode ${realFile.name} (${realFile.length()} bytes)"
            )
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(Color(0xFF14171D))
            .testTag("image_viewer_app")
    ) {
        // Viewer Toolbar (48dp touch targets on all IconButtons)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF1E222B))
                .padding(horizontal = 8.dp, vertical = 2.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f).padding(start = 4.dp)) {
                Text(
                    text = realFile?.name ?: "No image selected",
                    color = Color.White.copy(alpha = 0.92f),
                    style = MaterialTheme.typography.labelLarge,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (realFile != null && decoded.widthPx > 0) {
                    val kb = (decoded.fileSizeBytes / 1024L).coerceAtLeast(1L)
                    Text(
                        text = "${decoded.widthPx} × ${decoded.heightPx} • $kb KB • ${(scale * 100).toInt()}%",
                        color = Color.White.copy(alpha = 0.58f),
                        fontSize = 11.sp,
                        maxLines = 1
                    )
                }
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (siblingImages.size > 1 && currentSiblingIdx >= 0) {
                    IconButton(
                        onClick = {
                            val prevIdx = (currentSiblingIdx - 1 + siblingImages.size) % siblingImages.size
                            activeVirtualPath = filesystem.toVirtualPath(siblingImages[prevIdx])
                        }
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.NavigateBefore,
                            contentDescription = "Previous Image",
                            tint = Color.White
                        )
                    }
                    IconButton(
                        onClick = {
                            val nextIdx = (currentSiblingIdx + 1) % siblingImages.size
                            activeVirtualPath = filesystem.toVirtualPath(siblingImages[nextIdx])
                        }
                    ) {
                        Icon(
                            Icons.AutoMirrored.Rounded.NavigateNext,
                            contentDescription = "Next Image",
                            tint = Color.White
                        )
                    }
                }
                if (realFile != null) {
                    IconButton(onClick = { scale = (scale - 0.25f).coerceAtLeast(0.5f) }) {
                        Icon(Icons.Rounded.ZoomOut, contentDescription = "Zoom Out", tint = Color.White)
                    }
                    IconButton(onClick = { scale = (scale + 0.25f).coerceAtMost(5f) }) {
                        Icon(Icons.Rounded.ZoomIn, contentDescription = "Zoom In", tint = Color.White)
                    }
                    IconButton(onClick = { rotationDeg = (rotationDeg + 90f) % 360f }) {
                        Icon(
                            Icons.AutoMirrored.Rounded.RotateRight,
                            contentDescription = "Rotate 90 Degrees",
                            tint = Color.White
                        )
                    }
                    IconButton(
                        onClick = {
                            scale = 1f
                            rotationDeg = 0f
                            offsetX = 0f
                            offsetY = 0f
                        }
                    ) {
                        Icon(Icons.Rounded.RestartAlt, contentDescription = "Reset View", tint = Color.White)
                    }
                }
                IconButton(
                    onClick = {
                        picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    }
                ) {
                    Icon(
                        Icons.Rounded.AddPhotoAlternate,
                        contentDescription = "Import Photo",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        // Main Viewport
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(12.dp)
                .pointerInput(activeVirtualPath) {
                    detectTransformGestures { _, pan, zoom, _ ->
                        scale = (scale * zoom).coerceIn(0.5f, 5f)
                        if (scale > 1f) {
                            offsetX += pan.x
                            offsetY += pan.y
                        } else {
                            offsetX = 0f
                            offsetY = 0f
                        }
                    }
                },
            contentAlignment = Alignment.Center
        ) {
            when {
                decoded.isLoading -> {
                    CircularProgressIndicator(color = MaterialTheme.colorScheme.primary)
                }
                decoded.bitmap != null -> {
                    Box(
                        modifier = Modifier
                            .graphicsLayer(
                                scaleX = scale,
                                scaleY = scale,
                                rotationZ = rotationDeg,
                                translationX = offsetX,
                                translationY = offsetY
                            )
                            .border(1.dp, Color.White.copy(alpha = 0.22f), RoundedCornerShape(4.dp))
                    ) {
                        Image(
                            bitmap = decoded.bitmap!!,
                            contentDescription = realFile?.name ?: "Image",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier
                                .fillMaxSize()
                                .testTag("image_viewer_bitmap")
                        )
                    }
                }
                decoded.error != null -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.BrokenImage,
                            contentDescription = null,
                            tint = Color(0xFFEF4444),
                            modifier = Modifier.size(52.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(decoded.error!!, color = Color.White.copy(alpha = 0.8f))
                    }
                }
                else -> {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(
                            imageVector = Icons.Rounded.PhotoLibrary,
                            contentDescription = null,
                            tint = Color.White.copy(alpha = 0.45f),
                            modifier = Modifier.size(56.dp)
                        )
                        Spacer(Modifier.height(10.dp))
                        Text(
                            "Open any image from ~/Pictures or import one",
                            color = Color.White.copy(alpha = 0.72f)
                        )
                        Spacer(Modifier.height(14.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            if (siblingImages.isNotEmpty()) {
                                Button(
                                    onClick = {
                                        activeVirtualPath = filesystem.toVirtualPath(siblingImages.first())
                                    },
                                    shape = RoundedCornerShape(10.dp)
                                ) {
                                    Text("Open Latest (${siblingImages.first().name})")
                                }
                            }
                            Button(
                                onClick = {
                                    picker.launch(
                                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                                    )
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = MaterialTheme.colorScheme.primary),
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Icon(
                                    Icons.Rounded.AddPhotoAlternate,
                                    contentDescription = null,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(Modifier.width(6.dp))
                                Text("Import to ~/Pictures")
                            }
                        }
                    }
                }
            }
        }
    }
}
