package com.example.ui.apps

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.data.local.LinuxInstanceEntity
import com.example.linux.formatBytes
import com.example.linux.runtime.DistroCatalogEntry
import com.example.ui.theme.MonoFontFamily

data class InstanceConfigUpdate(
    val name: String,
    val username: String,
    val hostname: String,
    val defaultShell: String,
    val extraBinds: String,
    val customEnvVars: String,
    val startupCommand: String,
    val lowMemoryMode: Boolean,
    val noSeccomp: Boolean
)

@Composable
fun InstanceConfigDialog(
    instance: LinuxInstanceEntity,
    onDismiss: () -> Unit,
    onSave: (InstanceConfigUpdate) -> Unit
) {
    var name by remember(instance.id) { mutableStateOf(instance.name) }
    var username by remember(instance.id) { mutableStateOf(instance.username.ifBlank { "root" }) }
    var hostname by remember(instance.id) { mutableStateOf(instance.hostname.ifBlank { "linuxdesk" }) }
    var defaultShell by remember(instance.id) { mutableStateOf(instance.defaultShell.ifBlank { "/bin/bash" }) }
    var extraBinds by remember(instance.id) { mutableStateOf(instance.extraBinds) }
    var customEnvVars by remember(instance.id) { mutableStateOf(instance.customEnvVars) }
    var startupCommand by remember(instance.id) { mutableStateOf(instance.startupCommand) }
    var lowMemoryMode by remember(instance.id) { mutableStateOf(instance.lowMemoryMode) }
    var noSeccomp by remember(instance.id) { mutableStateOf(instance.noSeccomp) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text("Configure Instance", fontWeight = FontWeight.Bold)
                Text(
                    text = "${instance.distroId} • ${if (instance.storageBytes > 0L) formatBytes(instance.storageBytes) else "calculating size…"}",
                    fontFamily = MonoFontFamily,
                    fontSize = 11.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                OutlinedTextField(
                    value = name,
                    onValueChange = { name = it },
                    label = { Text("Instance Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("instance_cfg_name")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    OutlinedTextField(
                        value = username,
                        onValueChange = { username = it },
                        label = { Text("Guest User") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                    OutlinedTextField(
                        value = hostname,
                        onValueChange = { hostname = it },
                        label = { Text("Hostname") },
                        singleLine = true,
                        modifier = Modifier.weight(1f)
                    )
                }
                OutlinedTextField(
                    value = defaultShell,
                    onValueChange = { defaultShell = it },
                    label = { Text("Default Shell") },
                    placeholder = { Text("/bin/bash or /bin/sh") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = extraBinds,
                    onValueChange = { extraBinds = it },
                    label = { Text("Extra Bind Mounts (one per line)") },
                    placeholder = { Text("/sdcard/Download:/mnt/dl") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = customEnvVars,
                    onValueChange = { customEnvVars = it },
                    label = { Text("Custom Env Vars (KEY=VALUE)") },
                    placeholder = { Text("EDITOR=nano\nGOPROXY=direct") },
                    minLines = 2,
                    maxLines = 4,
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = startupCommand,
                    onValueChange = { startupCommand = it },
                    label = { Text("Startup Command (optional)") },
                    placeholder = { Text("cd /mnt/linuxdesk && ls -la") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth()
                )

                HorizontalDivider(color = MaterialTheme.colorScheme.outline.copy(alpha = 0.3f))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Low-Memory Mode (Android 17)",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Disables XFCE compositor, forces 16-bit VNC & reduces background memory",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = lowMemoryMode,
                        onCheckedChange = { lowMemoryMode = it },
                        modifier = Modifier.testTag("instance_cfg_low_mem")
                    )
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "PROOT_NO_SECCOMP=1",
                            style = MaterialTheme.typography.bodyMedium,
                            fontWeight = FontWeight.SemiBold
                        )
                        Text(
                            text = "Recommended on Android 14–17 (Realme GT 7) to avoid seccomp ptrace hangs",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(
                        checked = noSeccomp,
                        onCheckedChange = { noSeccomp = it },
                        modifier = Modifier.testTag("instance_cfg_no_seccomp")
                    )
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val cleanName = name.trim().ifBlank { instance.name }
                    onSave(
                        InstanceConfigUpdate(
                            name = cleanName,
                            username = username.trim().ifBlank { "root" },
                            hostname = hostname.trim().ifBlank { "linuxdesk" },
                            defaultShell = defaultShell.trim().ifBlank { "/bin/sh" },
                            extraBinds = extraBinds.trim(),
                            customEnvVars = customEnvVars.trim(),
                            startupCommand = startupCommand.trim(),
                            lowMemoryMode = lowMemoryMode,
                            noSeccomp = noSeccomp
                        )
                    )
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag("instance_cfg_save_btn")
            ) {
                Text("Save Config")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun CloneInstanceDialog(
    source: LinuxInstanceEntity,
    onDismiss: () -> Unit,
    onConfirmClone: (newName: String) -> Unit
) {
    var cloneName by remember(source.id) { mutableStateOf("${source.name} Clone") }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Clone Linux Instance", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    text = "Creates an independent copy of '${source.name}' in app-private storage, preserving symlinks and configuration.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = cloneName,
                    onValueChange = { cloneName = it },
                    label = { Text("New Instance Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("clone_instance_name_input")
                )
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val clean = cloneName.trim().ifBlank { "${source.name} Clone" }
                    onConfirmClone(clean)
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag("clone_instance_confirm_btn")
            ) {
                Text("Clone")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun NewCatalogInstanceDialog(
    entry: DistroCatalogEntry,
    onDismiss: () -> Unit,
    onConfirmInstall: (instanceName: String, autoLaunch: Boolean) -> Unit
) {
    var instanceName by remember(entry.id) { mutableStateOf("${entry.name} (${entry.version.substringBefore(' ')})") }
    var autoLaunch by remember { mutableStateOf(true) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("New ${entry.name} Instance", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Install a fresh, isolated rootfs in app-private storage (filesDir/instances/<id>/rootfs).",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = instanceName,
                    onValueChange = { instanceName = it },
                    label = { Text("Instance Name") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("new_instance_name_input")
                )
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween
                ) {
                    Text("Launch terminal automatically after install", style = MaterialTheme.typography.bodySmall)
                    Switch(checked = autoLaunch, onCheckedChange = { autoLaunch = it })
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val clean = instanceName.trim().ifBlank { entry.name }
                    onConfirmInstall(clean, autoLaunch)
                },
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag("new_instance_confirm_btn")
            ) {
                Text("Download & Install")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}

@Composable
fun RefreshCatalogDialog(
    currentUrl: String,
    defaultUrl: String,
    lastUpdated: String,
    onDismiss: () -> Unit,
    onRefreshUrl: (String) -> Unit,
    onResetBundled: () -> Unit
) {
    val effectiveCurrent = currentUrl.takeUnless {
        com.example.linux.runtime.DistroCatalogManager.isPlaceholderCatalogUrl(it)
    }.orEmpty()
    val effectiveDefault = defaultUrl.takeUnless {
        com.example.linux.runtime.DistroCatalogManager.isPlaceholderCatalogUrl(it)
    }.orEmpty()
    var urlInput by remember(effectiveCurrent, effectiveDefault) {
        mutableStateOf(effectiveCurrent.ifBlank { effectiveDefault })
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Distro Catalog Source", fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    text = "Active: ${lastUpdated.ifBlank { "bundled" }} • Bundled catalog is built in. Optionally enter a custom HTTPS distros.json URL to override.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = urlInput,
                    onValueChange = { urlInput = it },
                    label = { Text("Catalog HTTPS URL") },
                    placeholder = { Text("https://.../distros.json") },
                    singleLine = true,
                    modifier = Modifier.fillMaxWidth().testTag("catalog_url_input")
                )
                Spacer(Modifier.height(2.dp))
                OutlinedButton(
                    onClick = {
                        onResetBundled()
                        onDismiss()
                    },
                    shape = RoundedCornerShape(8.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text("Restore Bundled distros.json")
                }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    onRefreshUrl(urlInput.trim())
                    onDismiss()
                },
                enabled = urlInput.trim().startsWith("https://", ignoreCase = true),
                shape = RoundedCornerShape(10.dp),
                modifier = Modifier.testTag("catalog_refresh_confirm_btn")
            ) {
                Text("Fetch Catalog")
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel") }
        }
    )
}
