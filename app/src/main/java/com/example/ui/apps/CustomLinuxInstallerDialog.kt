package com.example.ui.apps

import android.net.Uri
import android.provider.OpenableColumns
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.domain.model.LinuxDistro
import com.example.linux.runtime.OciRegistryPuller
import com.example.ui.theme.MonoFontFamily

private data class OciLinuxPreset(
    val displayName: String,
    val imageRef: String,
    val pkgHint: String
)

private data class UrlLinuxPreset(
    val displayName: String,
    val arm64Url: String,
    val x86_64Url: String,
    val pkgHint: String
) {
    fun urlForHostAbi(): String = if (LinuxDistro.isHostAbiX86_64()) x86_64Url else arm64Url
}

private val OciPresets = listOf(
    OciLinuxPreset("openSUSE Tumbleweed", "opensuse/tumbleweed", "zypper"),
    OciLinuxPreset("Rocky Linux 9", "rockylinux/rockylinux:9", "dnf"),
    OciLinuxPreset("AlmaLinux 9", "almalinux:9", "dnf"),
    OciLinuxPreset("Chimera Linux", "chimeralinux/chimera:latest", "apk"),
    OciLinuxPreset("Alpine Edge", "alpine:edge", "apk"),
    OciLinuxPreset("Debian 13 Trixie", "debian:trixie-slim", "apt"),
    OciLinuxPreset("Ubuntu 26.04 LTS", "ubuntu:26.04", "apt"),
    OciLinuxPreset("Ubuntu 24.04 LTS", "ubuntu:24.04", "apt"),
    OciLinuxPreset("Fedora 44", "fedora:44", "dnf"),
    OciLinuxPreset("Oracle Linux 9", "oraclelinux:9-slim", "microdnf"),
    OciLinuxPreset("Amazon Linux 2023", "amazonlinux:2023", "dnf"),
    OciLinuxPreset("BusyBox Linux", "busybox:glibc", "sh")
)

private val DirectUrlPresets = listOf(
    UrlLinuxPreset(
        displayName = "Ubuntu 26.04.1 LTS",
        arm64Url = "https://cdimage.ubuntu.com/ubuntu-base/releases/26.04/release/ubuntu-base-26.04.1-base-arm64.tar.gz",
        x86_64Url = "https://cdimage.ubuntu.com/ubuntu-base/releases/26.04/release/ubuntu-base-26.04.1-base-amd64.tar.gz",
        pkgHint = "apt"
    ),
    UrlLinuxPreset(
        displayName = "Ubuntu 24.04.3 LTS",
        arm64Url = "https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.3-base-arm64.tar.gz",
        x86_64Url = "https://cdimage.ubuntu.com/ubuntu-base/releases/24.04/release/ubuntu-base-24.04.3-base-amd64.tar.gz",
        pkgHint = "apt"
    ),
    UrlLinuxPreset(
        displayName = "Alpine 3.25.0",
        arm64Url = "https://dl-cdn.alpinelinux.org/alpine/v3.25/releases/aarch64/alpine-minirootfs-3.25.0-aarch64.tar.gz",
        x86_64Url = "https://dl-cdn.alpinelinux.org/alpine/v3.25/releases/x86_64/alpine-minirootfs-3.25.0-x86_64.tar.gz",
        pkgHint = "apk"
    ),
    UrlLinuxPreset(
        displayName = "Debian 13 Trixie",
        arm64Url = "https://github.com/debuerreotype/docker-debian-artifacts/raw/dist-arm64v8/trixie/slim/oci/blobs/rootfs.tar.gz",
        x86_64Url = "https://github.com/debuerreotype/docker-debian-artifacts/raw/dist-amd64/trixie/slim/oci/blobs/rootfs.tar.gz",
        pkgHint = "apt"
    ),
    UrlLinuxPreset(
        displayName = "Debian 12 Bookworm",
        arm64Url = "https://github.com/debuerreotype/docker-debian-artifacts/raw/dist-arm64v8/bookworm/slim/oci/blobs/rootfs.tar.gz",
        x86_64Url = "https://github.com/debuerreotype/docker-debian-artifacts/raw/dist-amd64/bookworm/slim/oci/blobs/rootfs.tar.gz",
        pkgHint = "apt"
    )
)

@Composable
fun CustomLinuxInstallerDialog(
    onDismiss: () -> Unit,
    onInstallOci: (name: String, imageRef: String, autoLaunch: Boolean) -> Unit,
    onInstallUrl: (name: String, url: String, autoLaunch: Boolean) -> Unit,
    onInstallLocalUri: (name: String, uri: Uri, autoLaunch: Boolean) -> Unit
) {
    val context = LocalContext.current
    var mode by remember { mutableIntStateOf(0) } // 0 = OCI/Docker, 1 = Direct URL, 2 = Local File
    var distroName by remember { mutableStateOf("") }
    var ociImageRef by remember { mutableStateOf("") }
    var directUrl by remember { mutableStateOf("") }
    var pickedUri by remember { mutableStateOf<Uri?>(null) }
    var pickedFileName by remember { mutableStateOf("") }
    var autoLaunch by remember { mutableStateOf(true) }

    val filePicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            pickedUri = uri
            val resolvedName = runCatching {
                context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
                    if (c.moveToFirst()) c.getString(0) else null
                }
            }.getOrNull() ?: uri.lastPathSegment?.substringAfterLast('/') ?: "rootfs.tar.gz"
            pickedFileName = resolvedName
            if (distroName.isBlank()) {
                distroName = resolvedName
                    .removeSuffix(".tar.gz")
                    .removeSuffix(".tgz")
                    .removeSuffix(".tar.xz")
                    .removeSuffix(".txz")
                    .removeSuffix(".tar.bz2")
                    .removeSuffix(".tar")
                    .replace('_', ' ')
                    .replace('-', ' ')
                    .trim()
                    .take(28)
                    .ifBlank { "Custom Linux" }
            }
        }
    }

    val isUrlValid = directUrl.trim().startsWith("http://", ignoreCase = true) ||
        directUrl.trim().startsWith("https://", ignoreCase = true)

    val canSubmit = when (mode) {
        0 -> ociImageRef.trim().isNotEmpty()
        1 -> distroName.trim().isNotEmpty() && isUrlValid
        else -> distroName.trim().isNotEmpty() && pickedUri != null
    }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            shape = RoundedCornerShape(18.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier
                .fillMaxWidth(0.94f)
                .border(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.3f), RoundedCornerShape(18.dp))
                .testTag("custom_linux_installer_dialog")
        ) {
            Column(
                modifier = Modifier
                    .padding(16.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                // Header
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Install Any Linux Distro",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Text(
                            text = "PRoot Rootless Container • Host ABI: ${LinuxDistro.hostAbiLabel()}",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = "Close",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                // 3-Mode Source Selector
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    listOf(
                        Triple(0, "OCI / Docker", Icons.Rounded.Hub),
                        Triple(1, "Direct URL", Icons.Rounded.Link),
                        Triple(2, "Local File", Icons.Rounded.FolderOpen)
                    ).forEach { (idx, label, icon) ->
                        val selected = mode == idx
                        FilterChip(
                            selected = selected,
                            onClick = { mode = idx },
                            leadingIcon = {
                                Icon(
                                    imageVector = icon,
                                    contentDescription = null,
                                    modifier = Modifier.size(15.dp)
                                )
                            },
                            label = { Text(label, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                            colors = FilterChipDefaults.filterChipColors(
                                selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                                selectedLabelColor = MaterialTheme.colorScheme.primary,
                                selectedLeadingIconColor = MaterialTheme.colorScheme.primary
                            ),
                            modifier = Modifier
                                .weight(1f)
                                .testTag("custom_linux_mode_$idx")
                        )
                    }
                }

                Spacer(Modifier.height(12.dp))

                when (mode) {
                    0 -> {
                        Text(
                            text = "Quick Multi-Arch Linux Presets (tap to fill):",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(OciPresets) { preset ->
                                val isChosen = ociImageRef.trim().equals(preset.imageRef, ignoreCase = true)
                                FilterChip(
                                    selected = isChosen,
                                    onClick = {
                                        distroName = preset.displayName
                                        ociImageRef = preset.imageRef
                                    },
                                    label = {
                                        Text("${preset.displayName} (${preset.pkgHint})", fontSize = 11.sp)
                                    },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                                        selectedLabelColor = MaterialTheme.colorScheme.primary
                                    )
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        OutlinedTextField(
                            value = ociImageRef,
                            onValueChange = { value ->
                                ociImageRef = value
                            },
                            label = { Text("OCI / Docker Image Reference") },
                            placeholder = { Text("opensuse/tumbleweed, rockylinux/rockylinux:9, ghcr.io/...") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("custom_linux_oci_input")
                        )

                        Spacer(Modifier.height(8.dp))

                        OutlinedTextField(
                            value = distroName,
                            onValueChange = { distroName = it },
                            label = { Text("Display Name (optional)") },
                            placeholder = { Text("e.g., openSUSE Tumbleweed") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("custom_linux_name_input")
                        )

                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Pulls public Linux images directly from Docker Hub, ghcr.io, or quay.io and automatically selects ${OciRegistryPuller.targetOciArch()} layers.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }

                    1 -> {
                        Text(
                            text = "Quick Direct RootFS Presets (${LinuxDistro.hostAbiLabel()}):",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Spacer(Modifier.height(6.dp))
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            items(DirectUrlPresets) { preset ->
                                val presetUrl = preset.urlForHostAbi()
                                val isChosen = directUrl.trim() == presetUrl
                                FilterChip(
                                    selected = isChosen,
                                    onClick = {
                                        distroName = preset.displayName
                                        directUrl = presetUrl
                                    },
                                    label = { Text("${preset.displayName} (${preset.pkgHint})", fontSize = 11.sp) },
                                    colors = FilterChipDefaults.filterChipColors(
                                        selectedContainerColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.2f),
                                        selectedLabelColor = MaterialTheme.colorScheme.primary
                                    )
                                )
                            }
                        }

                        Spacer(Modifier.height(10.dp))

                        OutlinedTextField(
                            value = distroName,
                            onValueChange = { distroName = it },
                            label = { Text("Distro Name") },
                            placeholder = { Text("e.g., Void Linux, Tiny Core, Gentoo") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("custom_linux_name_input")
                        )

                        Spacer(Modifier.height(8.dp))

                        OutlinedTextField(
                            value = directUrl,
                            onValueChange = { directUrl = it },
                            label = { Text("RootFS Archive URL (.tar.gz / .tar.xz / .tar.bz2 / .tar)") },
                            placeholder = { Text("https://example.org/distro-rootfs-aarch64.tar.gz") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("custom_linux_url_input")
                        )

                        if (directUrl.isNotBlank() && !isUrlValid) {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "URL must start with https:// or http://",
                                fontSize = 11.sp,
                                color = MaterialTheme.colorScheme.error
                            )
                        }
                    }

                    else -> {
                        OutlinedTextField(
                            value = distroName,
                            onValueChange = { distroName = it },
                            label = { Text("Distro Name") },
                            placeholder = { Text("e.g., piCore, Buildroot, Custom Linux") },
                            singleLine = true,
                            shape = RoundedCornerShape(10.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("custom_linux_name_input")
                        )

                        Spacer(Modifier.height(10.dp))

                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(12.dp))
                                .background(MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f))
                                .border(
                                    1.dp,
                                    if (pickedUri != null) Color(0xFF4CAF50) else MaterialTheme.colorScheme.outline.copy(alpha = 0.4f),
                                    RoundedCornerShape(12.dp)
                                )
                                .clickable { filePicker.launch(arrayOf("*/*")) }
                                .padding(14.dp)
                                .testTag("custom_linux_pick_file_btn"),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = if (pickedUri != null) Icons.Rounded.CheckCircle else Icons.Rounded.FolderOpen,
                                contentDescription = "Choose local RootFS archive",
                                tint = if (pickedUri != null) Color(0xFF4CAF50) else MaterialTheme.colorScheme.primary,
                                modifier = Modifier.size(24.dp)
                            )
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = if (pickedFileName.isNotBlank()) pickedFileName else "Tap to Pick RootFS Archive",
                                    style = MaterialTheme.typography.bodyMedium,
                                    fontWeight = FontWeight.SemiBold,
                                    color = MaterialTheme.colorScheme.onSurface,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                                Text(
                                    text = "Supports .tar.gz, .tgz, .tar.xz, .tar.bz2, .tar (no storage permission needed)",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        Spacer(Modifier.height(8.dp))
                        Text(
                            text = "Tip: RootFS tarball architecture must match your device (${LinuxDistro.hostAbiLabel()}). Bootable x86 PC ISOs cannot run directly in PRoot.",
                            fontFamily = MonoFontFamily,
                            fontSize = 10.sp,
                            lineHeight = 14.sp,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.height(10.dp))

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { autoLaunch = !autoLaunch }
                ) {
                    Checkbox(
                        checked = autoLaunch,
                        onCheckedChange = { autoLaunch = it },
                        colors = CheckboxDefaults.colors(checkedColor = MaterialTheme.colorScheme.primary)
                    )
                    Text(
                        text = "Launch Terminal automatically when ready",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }

                Spacer(Modifier.height(12.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.End,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedButton(
                        onClick = onDismiss,
                        shape = RoundedCornerShape(10.dp)
                    ) {
                        Text("Cancel")
                    }
                    Spacer(Modifier.width(8.dp))
                    Button(
                        enabled = canSubmit,
                        onClick = {
                            when (mode) {
                                0 -> onInstallOci(distroName.trim(), ociImageRef.trim(), autoLaunch)
                                1 -> onInstallUrl(distroName.trim(), directUrl.trim(), autoLaunch)
                                else -> pickedUri?.let { uri ->
                                    onInstallLocalUri(distroName.trim(), uri, autoLaunch)
                                }
                            }
                            onDismiss()
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = MaterialTheme.colorScheme.primary,
                            contentColor = MaterialTheme.colorScheme.onPrimary
                        ),
                        shape = RoundedCornerShape(10.dp),
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 10.dp),
                        modifier = Modifier.testTag("custom_linux_install_confirm")
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.CloudDownload,
                            contentDescription = null,
                            modifier = Modifier.size(16.dp)
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            text = when (mode) {
                                0 -> "Pull & Install"
                                1 -> "Download & Install"
                                else -> "Import & Install"
                            },
                            fontWeight = FontWeight.SemiBold
                        )
                    }
                }
            }
        }
    }
}
