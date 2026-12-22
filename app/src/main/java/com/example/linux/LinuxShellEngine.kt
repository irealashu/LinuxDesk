package com.example.linux

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import com.example.ui.theme.TerminalBlue
import com.example.ui.theme.TerminalCyan
import com.example.ui.theme.TerminalDim
import com.example.ui.theme.TerminalGreen
import com.example.ui.theme.TerminalMagenta
import com.example.ui.theme.TerminalRed
import com.example.ui.theme.TerminalText
import com.example.ui.theme.TerminalYellow
import com.example.ui.theme.UbuntuOrange
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

import com.example.domain.model.LinuxDistro
import com.example.domain.model.LinuxEngineCapabilities

sealed class ShellSideEffect {
    data object ClearScreen : ShellSideEffect()
    data class OpenEditor(val virtualPath: String) : ShellSideEffect()
    data class OpenFiles(val virtualPath: String) : ShellSideEffect()
    data class OpenImage(val virtualPath: String) : ShellSideEffect()
    data class OpenBrowser(val url: String) : ShellSideEffect()
    data object OpenSystemMonitor : ShellSideEffect()
    data object OpenSoftwareCenter : ShellSideEffect()
    data object RefreshFilesystem : ShellSideEffect()
    data class InstallDistro(val distro: LinuxDistro) : ShellSideEffect()
    data class EnterDistro(val distro: LinuxDistro) : ShellSideEffect()
    data class InstallCustomOci(val name: String, val imageRef: String) : ShellSideEffect()
    data class InstallCustomUrl(val name: String, val url: String) : ShellSideEffect()
    data class EnterAnyDistro(val query: String) : ShellSideEffect()
}

data class ShellExecutionResult(
    val newWorkingDir: String,
    val newEnv: Map<String, String>,
    val exitCode: Int = 0,
    val sideEffects: List<ShellSideEffect> = emptyList()
)

class LinuxShellEngine(
    private val fs: LinuxFilesystem,
    private val packageManager: LinuxPackageManager,
    private val telemetryProvider: SystemTelemetryProvider,
    private val capabilitiesProvider: () -> LinuxEngineCapabilities = { LinuxEngineCapabilities() }
) {
    private val httpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(15, TimeUnit.SECONDS)
        .build()

    @Volatile
    private var activeProcess: Process? = null

    fun interruptActiveProcess() {
        runCatching { activeProcess?.destroyForcibly() }
        activeProcess = null
    }

    suspend fun executeCommand(
        rawInput: String,
        currentDir: String,
        envVars: Map<String, String>,
        history: List<String>,
        onOutputLine: (String) -> Unit
    ): ShellExecutionResult = withContext(Dispatchers.IO) {
        val trimmed = rawInput.trim()
        if (trimmed.isEmpty()) {
            return@withContext ShellExecutionResult(currentDir, envVars, 0)
        }

        val tokens = tokenizeCommand(trimmed)
        val cmd = tokens.firstOrNull().orEmpty()
        val args = if (tokens.size > 1) tokens.drop(1) else emptyList()
        val hasShellOperators = trimmed.contains("|") || trimmed.contains(">") ||
            trimmed.contains(";") || trimmed.contains("&&") || trimmed.contains("$(")

        // Built-in stateful or GUI-integrated commands when not piped/chained
        if (!hasShellOperators) {
            when (cmd) {
                "clear", "cls" -> {
                    return@withContext ShellExecutionResult(
                        newWorkingDir = currentDir,
                        newEnv = envVars,
                        sideEffects = listOf(ShellSideEffect.ClearScreen)
                    )
                }

                "pwd" -> {
                    onOutputLine(currentDir)
                    return@withContext ShellExecutionResult(currentDir, envVars)
                }

                "cd" -> {
                    val targetArg = args.firstOrNull() ?: "~"
                    val targetVirtual = fs.normalizeVirtualPath(targetArg, currentDir)
                    val targetFile = fs.resolveToRealFile(targetVirtual)
                    return@withContext if (targetFile.exists() && targetFile.isDirectory) {
                        ShellExecutionResult(targetVirtual, envVars)
                    } else {
                        onOutputLine("\u001B[31mbash: cd: $targetArg: No such directory\u001B[0m")
                        ShellExecutionResult(currentDir, envVars, 1)
                    }
                }

                "export" -> {
                    val updated = envVars.toMutableMap()
                    if (args.isEmpty()) {
                        updated.entries.sortedBy { it.key }.forEach { (k, v) ->
                            onOutputLine("declare -x $k=\"$v\"")
                        }
                    } else {
                        args.forEach { assignment ->
                            val idx = assignment.indexOf('=')
                            if (idx > 0) {
                                updated[assignment.substring(0, idx)] = assignment.substring(idx + 1)
                            }
                        }
                    }
                    return@withContext ShellExecutionResult(currentDir, updated)
                }

                "unset" -> {
                    val updated = envVars.toMutableMap()
                    args.forEach { updated.remove(it) }
                    return@withContext ShellExecutionResult(currentDir, updated)
                }

                "history" -> {
                    history.forEachIndexed { i, item ->
                        onOutputLine(String.format(Locale.US, "%4d  %s", i + 1, item))
                    }
                    return@withContext ShellExecutionResult(currentDir, envVars)
                }

                "whoami" -> {
                    onOutputLine("ubuntu")
                    return@withContext ShellExecutionResult(currentDir, envVars)
                }

                "hostname" -> {
                    onOutputLine("linuxdesk-android")
                    return@withContext ShellExecutionResult(currentDir, envVars)
                }

                "help" -> {
                    printHelp(onOutputLine)
                    return@withContext ShellExecutionResult(currentDir, envVars)
                }

                "neofetch", "screenfetch" -> {
                    printNeofetch(onOutputLine)
                    return@withContext ShellExecutionResult(currentDir, envVars)
                }

                "free" -> {
                    printFreeMemory(onOutputLine)
                    return@withContext ShellExecutionResult(currentDir, envVars)
                }

                "uptime" -> {
                    val t = telemetryProvider.sample()
                    val now = SimpleDateFormat("HH:mm:ss", Locale.US).format(Date())
                    onOutputLine(" $now up ${t.uptimeFormatted},  1 user,  load average: ${t.loadAverage}")
                    return@withContext ShellExecutionResult(currentDir, envVars)
                }

                "ls", "ll" -> {
                    val showAll = cmd == "ll" || args.any { it.startsWith("-") && (it.contains("a")) }
                    val longFmt = cmd == "ll" || args.any { it.startsWith("-") && (it.contains("l")) }
                    val targetArg = args.firstOrNull { !it.startsWith("-") }
                    val targetVirtual = if (targetArg != null) {
                        fs.normalizeVirtualPath(targetArg, currentDir)
                    } else currentDir
                    val real = fs.resolveToRealFile(targetVirtual)
                    if (!real.exists()) {
                        onOutputLine("\u001B[31mls: cannot access '${targetArg ?: targetVirtual}': No such file or directory\u001B[0m")
                        return@withContext ShellExecutionResult(currentDir, envVars, 1)
                    }
                    val entries = if (real.isDirectory) {
                        fs.listDirectory(targetVirtual, showHidden = showAll)
                    } else {
                        listOf(fs.toEntry(real))
                    }
                    if (longFmt) {
                        val df = SimpleDateFormat("MMM dd HH:mm", Locale.US)
                        onOutputLine("total ${entries.size}")
                        entries.forEach { entry ->
                            val color = colorForEntry(entry)
                            val sizeStr = if (entry.isDirectory) "4.0K" else formatBytes(entry.sizeBytes)
                            val dateStr = df.format(Date(entry.lastModified))
                            onOutputLine(
                                "${entry.permissions}  1 ubuntu ubuntu ${sizeStr.padStart(8)} $dateStr $color${entry.name}\u001B[0m"
                            )
                        }
                    } else {
                        if (entries.isEmpty()) {
                            onOutputLine("\u001B[90m(empty directory)\u001B[0m")
                        } else {
                            val line = entries.joinToString("   ") { entry ->
                                "${colorForEntry(entry)}${entry.name}\u001B[0m"
                            }
                            onOutputLine(line)
                        }
                    }
                    return@withContext ShellExecutionResult(currentDir, envVars)
                }

                "apt", "apt-get" -> {
                    val effects = handleAptCommand(args, onOutputLine)
                    return@withContext ShellExecutionResult(currentDir, envVars, 0, effects)
                }

                "gedit", "nano", "vim", "vi", "code", "edit" -> {
                    val fileArg = args.firstOrNull()
                    if (fileArg == null) {
                        onOutputLine("\u001B[33mOpening Code Editor...\u001B[0m")
                        return@withContext ShellExecutionResult(
                            currentDir,
                            envVars,
                            0,
                            listOf(ShellSideEffect.OpenEditor(""))
                        )
                    }
                    val targetVirtual = fs.normalizeVirtualPath(fileArg, currentDir)
                    val realFile = fs.resolveToRealFile(targetVirtual)
                    if (!realFile.exists()) {
                        fs.writeText(targetVirtual, "")
                    }
                    onOutputLine("\u001B[32mLaunching Code Editor -> $targetVirtual\u001B[0m")
                    return@withContext ShellExecutionResult(
                        currentDir,
                        envVars,
                        0,
                        listOf(
                            ShellSideEffect.RefreshFilesystem,
                            ShellSideEffect.OpenEditor(targetVirtual)
                        )
                    )
                }

                "open", "xdg-open", "nautilus" -> {
                    val targetArg = args.firstOrNull() ?: "."
                    if (targetArg.startsWith("http://") || targetArg.startsWith("https://")) {
                        onOutputLine("\u001B[36mOpening Web Browser -> $targetArg\u001B[0m")
                        return@withContext ShellExecutionResult(
                            currentDir,
                            envVars,
                            0,
                            listOf(ShellSideEffect.OpenBrowser(targetArg))
                        )
                    }
                    val targetVirtual = fs.normalizeVirtualPath(targetArg, currentDir)
                    val real = fs.resolveToRealFile(targetVirtual)
                    return@withContext when {
                        real.isDirectory -> {
                            onOutputLine("\u001B[36mOpening Files -> $targetVirtual\u001B[0m")
                            ShellExecutionResult(currentDir, envVars, 0, listOf(ShellSideEffect.OpenFiles(targetVirtual)))
                        }
                        real.extension.lowercase(Locale.US) in setOf("png", "jpg", "jpeg", "webp", "gif") -> {
                            onOutputLine("\u001B[36mOpening Image Viewer -> $targetVirtual\u001B[0m")
                            ShellExecutionResult(currentDir, envVars, 0, listOf(ShellSideEffect.OpenImage(targetVirtual)))
                        }
                        else -> {
                            onOutputLine("\u001B[36mOpening Editor -> $targetVirtual\u001B[0m")
                            ShellExecutionResult(currentDir, envVars, 0, listOf(ShellSideEffect.OpenEditor(targetVirtual)))
                        }
                    }
                }

                "monitor", "gnome-system-monitor" -> {
                    onOutputLine("\u001B[36mLaunching System Monitor...\u001B[0m")
                    return@withContext ShellExecutionResult(
                        currentDir,
                        envVars,
                        0,
                        listOf(ShellSideEffect.OpenSystemMonitor)
                    )
                }

                "distro", "proot-distro", "linux" -> {
                    val sub = args.firstOrNull()?.lowercase(Locale.US).orEmpty()
                    val target = args.getOrNull(1)
                    return@withContext when (sub) {
                        "list", "ls", "" -> {
                            onOutputLine("\u001B[1m\u001B[36mAvailable Full Linux Distros (PRoot Rootless):\u001B[0m")
                            LinuxDistro.entries.forEach { d ->
                                onOutputLine("  \u001B[32m${d.id.padEnd(14)}\u001B[0m ${d.displayName} — ${d.releaseLabel}")
                            }
                            onOutputLine("\u001B[90mRun: distro install alpine                    (4 MB, fastest full Linux with apk)\u001B[0m")
                            onOutputLine("\u001B[90mRun: distro pull opensuse/tumbleweed          (pull ANY Linux OCI/Docker image)\u001B[0m")
                            onOutputLine("\u001B[90mRun: distro install-url mylinux https://...   (install ANY .tar.gz/.tar.xz rootfs URL)\u001B[0m")
                            onOutputLine("\u001B[90mRun: distro enter <name>                      (launch live PRoot container shell)\u001B[0m")
                            ShellExecutionResult(currentDir, envVars)
                        }
                        "pull", "oci", "docker" -> {
                            val imageRef = target?.trim().orEmpty()
                            if (imageRef.isBlank()) {
                                onOutputLine("\u001B[31mUsage: distro pull <oci-image> [display-name]\u001B[0m")
                                onOutputLine("\u001B[90mExample: distro pull opensuse/tumbleweed\u001B[0m")
                                onOutputLine("\u001B[90mExample: distro pull rockylinux/rockylinux:9 Rocky9\u001B[0m")
                                ShellExecutionResult(currentDir, envVars, 1)
                            } else {
                                val customName = args.drop(2).joinToString(" ").ifBlank {
                                    imageRef.substringAfterLast('/').substringBefore(':')
                                        .replaceFirstChar { it.uppercaseChar() }
                                }
                                onOutputLine("\u001B[36mPulling OCI Linux image '$imageRef' as $customName...\u001B[0m")
                                ShellExecutionResult(
                                    currentDir,
                                    envVars,
                                    0,
                                    listOf(ShellSideEffect.InstallCustomOci(customName, imageRef))
                                )
                            }
                        }
                        "install-url", "url" -> {
                            val name = target?.trim().orEmpty()
                            val url = args.getOrNull(2)?.trim().orEmpty()
                            if (name.isBlank() || !(url.startsWith("http://") || url.startsWith("https://"))) {
                                onOutputLine("\u001B[31mUsage: distro install-url <name> <https://...tar.gz|.tar.xz>\u001B[0m")
                                ShellExecutionResult(currentDir, envVars, 1)
                            } else {
                                onOutputLine("\u001B[36mDownloading custom Linux '$name' from $url...\u001B[0m")
                                ShellExecutionResult(
                                    currentDir,
                                    envVars,
                                    0,
                                    listOf(ShellSideEffect.InstallCustomUrl(name, url))
                                )
                            }
                        }
                        "install", "add" -> {
                            val distro = target?.let { LinuxDistro.fromAlias(it) }
                            if (distro == null) {
                                onOutputLine("\u001B[31mUsage: distro install <alpine|ubuntu|debian|kali|arch|fedora>\u001B[0m")
                                onOutputLine("\u001B[90mOr pull any Linux: distro pull <oci-image> | distro install-url <name> <url>\u001B[0m")
                                ShellExecutionResult(currentDir, envVars, 1)
                            } else {
                                onOutputLine("\u001B[36mDownloading & installing ${distro.displayName} (~${distro.approxSizeMb} MB)...\u001B[0m")
                                ShellExecutionResult(
                                    currentDir,
                                    envVars,
                                    0,
                                    listOf(ShellSideEffect.InstallDistro(distro))
                                )
                            }
                        }
                        "enter", "login", "boot", "start" -> {
                            val query = args.drop(1).joinToString(" ").trim()
                            if (query.isBlank()) {
                                onOutputLine("\u001B[31mUsage: distro enter <distro-name-or-id>\u001B[0m")
                                ShellExecutionResult(currentDir, envVars, 1)
                            } else {
                                val builtIn = LinuxDistro.fromAlias(query)
                                if (builtIn != null) {
                                    onOutputLine("\u001B[32mLaunching PRoot container -> ${builtIn.displayName}...\u001B[0m")
                                    ShellExecutionResult(
                                        currentDir,
                                        envVars,
                                        0,
                                        listOf(ShellSideEffect.EnterDistro(builtIn))
                                    )
                                } else {
                                    onOutputLine("\u001B[32mLaunching custom PRoot container -> $query...\u001B[0m")
                                    ShellExecutionResult(
                                        currentDir,
                                        envVars,
                                        0,
                                        listOf(ShellSideEffect.EnterAnyDistro(query))
                                    )
                                }
                            }
                        }
                        else -> {
                            onOutputLine("Usage: distro [list | install <distro> | pull <oci-image> | install-url <name> <url> | enter <name>]")
                            ShellExecutionResult(currentDir, envVars, 1)
                        }
                    }
                }

                "curl", "wget" -> {
                    val urlArg = args.firstOrNull { it.startsWith("http://") || it.startsWith("https://") }
                        ?: args.lastOrNull()
                    if (urlArg.isNullOrBlank()) {
                        onOutputLine("\u001B[31mUsage: $cmd <https://url>\u001B[0m")
                        return@withContext ShellExecutionResult(currentDir, envVars, 1)
                    }
                    val fullUrl = if (urlArg.startsWith("http")) urlArg else "https://$urlArg"
                    return@withContext runHttpFetch(fullUrl, cmd == "wget", currentDir, envVars, onOutputLine)
                }
            }
        }

        // Execute real command against Android's Linux kernel via /system/bin/sh
        val realWorkDir = fs.resolveToRealFile(currentDir).let {
            if (it.exists() && it.isDirectory) it else fs.homeDir
        }

        // Rewrite ~ and virtual /home/ubuntu paths inside command for the sandboxed shell
        val expandedCmd = expandVirtualPathsForShell(trimmed)

        // Check if first token is an installed package in /usr/local/bin
        val installedBin = if (!hasShellOperators) packageManager.resolveInstalledBinary(cmd) else null
        val commandLine = if (installedBin != null) {
            val rest = trimmed.removePrefix(cmd).trim()
            val restExpanded = expandVirtualPathsForShell(rest)
            "sh \"${installedBin.absolutePath}\" $restExpanded"
        } else {
            expandedCmd
        }

        val exitCode = runRealShellProcess(commandLine, realWorkDir, envVars, onOutputLine)
        ShellExecutionResult(
            newWorkingDir = currentDir,
            newEnv = envVars,
            exitCode = exitCode,
            sideEffects = listOf(ShellSideEffect.RefreshFilesystem)
        )
    }

    fun autoComplete(currentInput: String, currentDir: String): Pair<String, List<String>> {
        val parts = currentInput.split(" ")
        val lastToken = parts.lastOrNull().orEmpty()

        if (parts.size <= 1) {
            val builtIns = listOf(
                "ls", "ll", "cd", "pwd", "cat", "mkdir", "touch", "rm", "cp", "mv",
                "grep", "find", "echo", "sh", "chmod", "ps", "df", "du", "uname",
                "free", "uptime", "whoami", "hostname", "neofetch", "apt", "gedit",
                "nano", "open", "curl", "wget", "clear", "history", "help", "monitor"
            ) + packageManager.getInstalledNames()
            val matches = builtIns.distinct().filter { it.startsWith(lastToken) }.sorted()
            return if (matches.size == 1) {
                Pair(matches.first() + " ", matches)
            } else {
                Pair(currentInput, matches)
            }
        }

        val slashIdx = lastToken.lastIndexOf('/')
        val dirPart = if (slashIdx >= 0) lastToken.substring(0, slashIdx + 1) else ""
        val prefix = if (slashIdx >= 0) lastToken.substring(slashIdx + 1) else lastToken
        val searchDirVirtual = if (dirPart.isEmpty()) currentDir else fs.normalizeVirtualPath(dirPart, currentDir)

        val entries = fs.listDirectory(searchDirVirtual, showHidden = prefix.startsWith("."))
        val matches = entries.filter { it.name.startsWith(prefix, ignoreCase = false) }
        return if (matches.size == 1) {
            val match = matches.first()
            val suffix = if (match.isDirectory) "/" else " "
            val completed = parts.dropLast(1).joinToString(" ") + " " + dirPart + match.name + suffix
            Pair(completed, listOf(match.name))
        } else {
            Pair(currentInput, matches.map { if (it.isDirectory) "${it.name}/" else it.name })
        }
    }

    private fun runRealShellProcess(
        commandLine: String,
        workDir: File,
        envVars: Map<String, String>,
        onOutputLine: (String) -> Unit
    ): Int {
        return try {
            val caps = capabilitiesProvider()
            val busyboxLink = caps.busyboxSymlinkPath?.takeIf { File(it).exists() }
            val pb = if (busyboxLink != null) {
                ProcessBuilder(busyboxLink, "ash", "-c", commandLine)
            } else {
                ProcessBuilder("/system/bin/sh", "-c", commandLine)
            }
            pb.directory(workDir)
            pb.redirectErrorStream(true)
            val env = pb.environment()
            env["HOME"] = fs.homeDir.absolutePath
            env["ROOTFS"] = fs.rootDir.absolutePath
            env["TMPDIR"] = fs.tmpDir.absolutePath
            env["USER"] = "ubuntu"
            env["HOSTNAME"] = "linuxdesk-android"
            env["TERM"] = "xterm-256color"
            val existingPath = env["PATH"] ?: "/system/bin:/system/xbin"
            val pathPrefix = listOfNotNull(
                fs.localBinDir.absolutePath,
                caps.busyboxBinDir
            ).joinToString(":")
            env["PATH"] = "$pathPrefix:$existingPath"
            envVars.forEach { (k, v) -> env[k] = v }

            val process = pb.start()
            activeProcess = process
            process.inputStream.bufferedReader().use { reader ->
                var line: String?
                while (reader.readLine().also { line = it } != null) {
                    val sanitized = line.orEmpty()
                        .replace(fs.rootDir.canonicalPath, "")
                        .replace(fs.rootDir.absolutePath, "")
                    onOutputLine(sanitized)
                }
            }
            val code = process.waitFor()
            activeProcess = null
            code
        } catch (e: Exception) {
            activeProcess = null
            onOutputLine("\u001B[31msh: ${e.message ?: "execution error"}\u001B[0m")
            1
        }
    }

    private fun runHttpFetch(
        url: String,
        saveToFile: Boolean,
        currentDir: String,
        envVars: Map<String, String>,
        onOutputLine: (String) -> Unit
    ): ShellExecutionResult {
        return try {
            onOutputLine("\u001B[36mConnecting to $url...\u001B[0m")
            val request = Request.Builder()
                .url(url)
                .header("User-Agent", "LinuxDesk-curl/8.5 (Android Linux)")
                .build()
            httpClient.newCall(request).execute().use { response ->
                val body = response.body?.string().orEmpty()
                if (!response.isSuccessful) {
                    onOutputLine("\u001B[31mHTTP ${response.code} ${response.message}\u001B[0m")
                    return ShellExecutionResult(currentDir, envVars, 1)
                }
                if (saveToFile) {
                    val fileName = url.substringAfterLast('/').substringBefore('?').ifBlank { "index.html" }
                    val targetPath = fs.normalizeVirtualPath(fileName, currentDir)
                    fs.writeText(targetPath, body)
                    onOutputLine("\u001B[32mSaved ${formatBytes(body.length.toLong())} -> $targetPath\u001B[0m")
                    ShellExecutionResult(currentDir, envVars, 0, listOf(ShellSideEffect.RefreshFilesystem))
                } else {
                    val preview = body.lines().take(35)
                    preview.forEach { onOutputLine(it) }
                    if (body.lines().size > 35) {
                        onOutputLine("\u001B[90m... (${body.lines().size - 35} more lines truncated)\u001B[0m")
                    }
                    ShellExecutionResult(currentDir, envVars, 0)
                }
            }
        } catch (e: Exception) {
            onOutputLine("\u001B[31mNetwork error: ${e.message}\u001B[0m")
            ShellExecutionResult(currentDir, envVars, 1)
        }
    }

    private fun handleAptCommand(args: List<String>, onOutputLine: (String) -> Unit): List<ShellSideEffect> {
        val sub = args.firstOrNull().orEmpty()
        val installed = packageManager.getInstalledNames()
        return when (sub) {
            "update" -> {
                onOutputLine("Hit:1 https://archive.linuxdesk.local noble InRelease")
                onOutputLine("Hit:2 https://archive.linuxdesk.local noble-updates InRelease")
                onOutputLine("Reading package lists... Done")
                onOutputLine("\u001B[32m${packageManager.catalog.size} packages available (${installed.size} installed).\u001B[0m")
                emptyList()
            }

            "list" -> {
                onOutputLine("Listing... Done")
                packageManager.catalog.forEach { pkg ->
                    val status = if (pkg.name in installed) "\u001B[32m[installed]\u001B[0m" else "\u001B[90m[available]\u001B[0m"
                    onOutputLine("\u001B[1m${pkg.name}\u001B[0m/${pkg.category.lowercase(Locale.US)} ${pkg.version} $status — ${pkg.summary}")
                }
                emptyList()
            }

            "search" -> {
                val query = args.drop(1).joinToString(" ").lowercase(Locale.US)
                val matches = packageManager.catalog.filter {
                    it.name.contains(query, true) || it.summary.contains(query, true)
                }
                if (matches.isEmpty()) {
                    onOutputLine("No matching packages found for '$query'.")
                } else {
                    matches.forEach { pkg ->
                        onOutputLine("\u001B[32m${pkg.name}\u001B[0m (${pkg.version}) - ${pkg.summary}")
                    }
                }
                emptyList()
            }

            "install" -> {
                val pkgName = args.getOrNull(1)
                if (pkgName.isNullOrBlank()) {
                    onOutputLine("\u001B[31mUsage: apt install <package>\u001B[0m")
                    return emptyList()
                }
                onOutputLine("Reading package lists... Done")
                onOutputLine("Unpacking $pkgName into /usr/local/bin/$pkgName...")
                packageManager.install(pkgName).fold(
                    onSuccess = { pkg ->
                        onOutputLine("\u001B[32mSetting up ${pkg.name} (${pkg.version}) ... Done!\u001B[0m")
                        onOutputLine("Try running: \u001B[33m${pkg.sampleCommand}\u001B[0m")
                        listOf(ShellSideEffect.RefreshFilesystem)
                    },
                    onFailure = { err ->
                        onOutputLine("\u001B[31mE: ${err.message}\u001B[0m")
                        onOutputLine("\u001B[36mTip: For full Debian/Ubuntu apt packages (python3, git, gcc, nmap, vim), run:\u001B[0m")
                        onOutputLine("  \u001B[33mdistro install ubuntu\u001B[0m  (or \u001B[33mdistro install alpine\u001B[0m for 4 MB instant full Linux)")
                        emptyList()
                    }
                )
            }

            "remove", "purge" -> {
                val pkgName = args.getOrNull(1)
                if (pkgName.isNullOrBlank()) {
                    onOutputLine("\u001B[31mUsage: apt remove <package>\u001B[0m")
                    return emptyList()
                }
                packageManager.remove(pkgName).fold(
                    onSuccess = {
                        onOutputLine("\u001B[33mRemoved $it successfully.\u001B[0m")
                        listOf(ShellSideEffect.RefreshFilesystem)
                    },
                    onFailure = {
                        onOutputLine("\u001B[31mE: ${it.message}\u001B[0m")
                        emptyList()
                    }
                )
            }

            else -> {
                onOutputLine("apt 2.7.14 (linuxdesk-host)")
                onOutputLine("Usage: apt [update | list | search <term> | install <pkg> | remove <pkg>]")
                onOutputLine("\u001B[90mFor full Ubuntu/Debian/Kali apt repositories, run: distro install ubuntu\u001B[0m")
                emptyList()
            }
        }
    }

    private fun printNeofetch(onOutputLine: (String) -> Unit) {
        val t = telemetryProvider.sample()
        val storage = fs.getStorageStats()
        val caps = capabilitiesProvider()
        val shellDesc = if (caps.busyboxAppletCount > 0) {
            "BusyBox ash (${caps.busyboxAppletCount} applets)"
        } else {
            "/system/bin/sh (POSIX)"
        }
        val engineDesc = if (caps.prootBinaryPath != null) "PRoot Rootless Ready" else "Host Kernel"
        val art = listOf(
            "\u001B[38;5;202m            .-/+oossssoo+/-.               \u001B[0m\u001B[1m\u001B[32mubuntu\u001B[0m@\u001B[1m\u001B[32mlinuxdesk-android\u001B[0m",
            "\u001B[38;5;202m        `:+ssssssssssssssssss+:`           \u001B[0m-------------------------",
            "\u001B[38;5;202m      -+ssssssssssssssssssyyssss+-         \u001B[0m\u001B[38;5;202mOS:\u001B[0m LinuxDesk Core OS (${t.architecture})",
            "\u001B[38;5;202m    .ossssssssssssssssssdMMMNysssso.       \u001B[0m\u001B[38;5;202mHost:\u001B[0m ${t.deviceModel}",
            "\u001B[38;5;202m   /ssssssssssshdmmNNmmyNMMMMhssssss/      \u001B[0m\u001B[38;5;202mKernel:\u001B[0m ${t.kernelVersion}",
            "\u001B[38;5;202m  +ssssssssshmydMMMMMMMNddddyssssssss+     \u001B[0m\u001B[38;5;202mRuntime:\u001B[0m $engineDesc",
            "\u001B[38;5;202m /sssssssshNMMMyhhyyyyhmNMMMNhssssssss/    \u001B[0m\u001B[38;5;202mShell:\u001B[0m $shellDesc",
            "\u001B[38;5;202m.ssssssssdMMMNhsssssssssshNMMMdssssssss.   \u001B[0m\u001B[38;5;202mUptime:\u001B[0m ${t.uptimeFormatted}",
            "\u001B[38;5;202m+sssshhhyNMMNyssssssssssssyNMMMysssssss+   \u001B[0m\u001B[38;5;202mCPU:\u001B[0m ${t.cpuCores} cores (${t.architecture})",
            "\u001B[38;5;202m.ssssssssdMMMNhsssssssssshNMMMdssssssss.   \u001B[0m\u001B[38;5;202mMemory:\u001B[0m ${t.memoryUsedMb}MiB / ${t.memoryTotalMb}MiB",
            "\u001B[38;5;202m /sssssssshNMMMyhhyyyyhdNMMMNhssssssss/    \u001B[0m\u001B[38;5;202mDisk:\u001B[0m ${formatBytes(storage.freeBytes)} free",
            "\u001B[38;5;202m  +sssssssssdmydMMMMMMMMddddyssssssss+     \u001B[0m\u001B[38;5;202mBattery:\u001B[0m ${t.batteryPercent}%"
        )
        art.forEach(onOutputLine)
    }

    private fun printFreeMemory(onOutputLine: (String) -> Unit) {
        val t = telemetryProvider.sample()
        val avail = (t.memoryTotalMb - t.memoryUsedMb).coerceAtLeast(0L)
        onOutputLine("               total        used        free      available")
        onOutputLine(
            String.format(
                Locale.US,
                "Mem:        %6dM     %6dM     %6dM        %6dM",
                t.memoryTotalMb,
                t.memoryUsedMb,
                avail,
                avail
            )
        )
    }

    private fun printHelp(onOutputLine: (String) -> Unit) {
        val count = capabilitiesProvider().busyboxAppletCount
        onOutputLine("\u001B[1m\u001B[38;5;202mLinuxDesk Full Linux Shell Help\u001B[0m")
        onOutputLine("  \u001B[32mdistro list | distro install alpine | distro install ubuntu\u001B[0m — Install & boot real PRoot Linux")
        onOutputLine("  \u001B[32mdistro enter ubuntu | distro enter alpine\u001B[0m — Enter live full Linux container (real apt/apk/python/git)")
        onOutputLine("  \u001B[32mbusybox --list\u001B[0m — Show all ${if (count > 0) count else 396} built-in Linux CLI tools (awk, sed, tar, xz, nc, bc, vi...)")
        onOutputLine("  \u001B[32mls, cd, pwd, cat, grep, find, tar, gzip, xz, unzip, diff, sha256sum\u001B[0m — Ready out of the box")
        onOutputLine("  \u001B[32mgedit <file> | open <path|url> | monitor\u001B[0m — Launch native LinuxDesk GUI apps")
    }

    private fun colorForEntry(entry: LinuxFileEntry): String = when {
        entry.isDirectory -> "\u001B[1m\u001B[34m"
        entry.extension == "sh" -> "\u001B[1m\u001B[32m"
        entry.extension in setOf("png", "jpg", "jpeg", "webp") -> "\u001B[35m"
        entry.extension in setOf("zip", "tar", "gz") -> "\u001B[31m"
        else -> "\u001B[0m"
    }

    private fun expandVirtualPathsForShell(command: String): String {
        val homeReal = fs.homeDir.absolutePath
        val rootReal = fs.rootDir.absolutePath
        return command
            .replace(Regex("(?<=^|\\s)~(?=/|\\s|$)"), homeReal)
            .replace("/home/ubuntu", homeReal)
            .replace("/etc/os-release", "$rootReal/etc/os-release")
            .replace("/etc/hostname", "$rootReal/etc/hostname")
            .replace("/etc/motd", "$rootReal/etc/motd")
            .replace("/var/log/syslog", "$rootReal/var/log/syslog")
            .replace("/usr/local/bin", "$rootReal/usr/local/bin")
    }

    private fun tokenizeCommand(input: String): List<String> {
        val tokens = mutableListOf<String>()
        val current = StringBuilder()
        var inSingle = false
        var inDouble = false
        for (ch in input) {
            when {
                ch == '\'' && !inDouble -> inSingle = !inSingle
                ch == '"' && !inSingle -> inDouble = !inDouble
                ch.isWhitespace() && !inSingle && !inDouble -> {
                    if (current.isNotEmpty()) {
                        tokens.add(current.toString())
                        current.clear()
                    }
                }
                else -> current.append(ch)
            }
        }
        if (current.isNotEmpty()) tokens.add(current.toString())
        return tokens
    }
}

private val ANSI_SGR_REGEX = Regex("\u001B\\[([0-9;:]*)m")

private data class AnsiCacheKey(val raw: String, val defaultColorBits: ULong)

private object AnsiParseCache {
    private const val MAX_ENTRIES = 2048
    private val map = object : java.util.LinkedHashMap<AnsiCacheKey, AnnotatedString>(256, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<AnsiCacheKey, AnnotatedString>?): Boolean {
            return size > MAX_ENTRIES
        }
    }

    @Synchronized
    fun get(key: AnsiCacheKey): AnnotatedString? = map[key]

    @Synchronized
    fun put(key: AnsiCacheKey, value: AnnotatedString) {
        map[key] = value
    }
}

fun parseAnsiToAnnotatedString(raw: String, defaultColor: Color = TerminalText): AnnotatedString {
    if (raw.isEmpty()) return AnnotatedString("")
    if (!raw.contains('\u001B')) {
        return AnnotatedString(
            text = raw,
            spanStyles = listOf(AnnotatedString.Range(SpanStyle(color = defaultColor), 0, raw.length))
        )
    }
    val cacheKey = if (raw.length <= 2048) AnsiCacheKey(raw, defaultColor.value) else null
    if (cacheKey != null) {
        AnsiParseCache.get(cacheKey)?.let { return it }
    }

    val parsed = buildAnnotatedString {
        var fgColor = defaultColor
        var bgColor = Color.Transparent
        var isBold = false
        var isItalic = false
        var isUnderline = false
        var isStrikethrough = false
        var isReverse = false
        var lastIndex = 0

        fun activeSpanStyle(): SpanStyle {
            val resolvedFg = if (isReverse) {
                if (bgColor == Color.Transparent) Color(0xFF0D1117) else bgColor
            } else fgColor
            val resolvedBg = if (isReverse) fgColor else bgColor
            val decoration = when {
                isUnderline && isStrikethrough -> androidx.compose.ui.text.style.TextDecoration.combine(
                    listOf(
                        androidx.compose.ui.text.style.TextDecoration.Underline,
                        androidx.compose.ui.text.style.TextDecoration.LineThrough
                    )
                )
                isUnderline -> androidx.compose.ui.text.style.TextDecoration.Underline
                isStrikethrough -> androidx.compose.ui.text.style.TextDecoration.LineThrough
                else -> null
            }
            return SpanStyle(
                color = resolvedFg,
                background = resolvedBg,
                fontWeight = if (isBold) FontWeight.Bold else FontWeight.Normal,
                fontStyle = if (isItalic) androidx.compose.ui.text.font.FontStyle.Italic else androidx.compose.ui.text.font.FontStyle.Normal,
                textDecoration = decoration
            )
        }

        ANSI_SGR_REGEX.findAll(raw).forEach { match ->
            if (match.range.first > lastIndex) {
                val segment = raw.substring(lastIndex, match.range.first)
                pushStyle(activeSpanStyle())
                append(segment)
                pop()
            }
            val codes = match.groupValues[1].split(';', ':').filter { it.isNotEmpty() }.mapNotNull { it.toIntOrNull() }
            if (codes.isEmpty()) {
                fgColor = defaultColor
                bgColor = Color.Transparent
                isBold = false
                isItalic = false
                isUnderline = false
                isStrikethrough = false
                isReverse = false
            }
            var i = 0
            while (i < codes.size) {
                when (val code = codes[i]) {
                    0 -> {
                        fgColor = defaultColor
                        bgColor = Color.Transparent
                        isBold = false
                        isItalic = false
                        isUnderline = false
                        isStrikethrough = false
                        isReverse = false
                    }
                    1 -> isBold = true
                    2 -> fgColor = TerminalDim
                    3 -> isItalic = true
                    4 -> isUnderline = true
                    7 -> isReverse = true
                    9 -> isStrikethrough = true
                    22 -> isBold = false
                    23 -> isItalic = false
                    24 -> isUnderline = false
                    27 -> isReverse = false
                    29 -> isStrikethrough = false
                    30 -> fgColor = Color(0xFF2E3436)
                    31 -> fgColor = TerminalRed
                    32 -> fgColor = TerminalGreen
                    33 -> fgColor = TerminalYellow
                    34 -> fgColor = TerminalBlue
                    35 -> fgColor = TerminalMagenta
                    36 -> fgColor = TerminalCyan
                    37 -> fgColor = TerminalText
                    39 -> fgColor = defaultColor
                    40 -> bgColor = Color(0xFF2E3436)
                    41 -> bgColor = Color(0xFFCC0000)
                    42 -> bgColor = Color(0xFF4E9A06)
                    43 -> bgColor = Color(0xFFC4A000)
                    44 -> bgColor = Color(0xFF3465A4)
                    45 -> bgColor = Color(0xFF75507B)
                    46 -> bgColor = Color(0xFF06989A)
                    47 -> bgColor = Color(0xFFD3D7CF)
                    49 -> bgColor = Color.Transparent
                    in 90..97 -> fgColor = brightAnsiColor(code - 90)
                    in 100..107 -> bgColor = brightAnsiColor(code - 100)
                    38, 48 -> {
                        val isBg = code == 48
                        val mode = codes.getOrNull(i + 1)
                        if (mode == 5 && i + 2 < codes.size) {
                            val resolved = xterm256Color(codes[i + 2])
                            if (isBg) bgColor = resolved else fgColor = resolved
                            i += 2
                        } else if (mode == 2 && i + 4 < codes.size) {
                            val r = codes[i + 2].coerceIn(0, 255)
                            val g = codes[i + 3].coerceIn(0, 255)
                            val b = codes[i + 4].coerceIn(0, 255)
                            val resolved = Color(r, g, b)
                            if (isBg) bgColor = resolved else fgColor = resolved
                            i += 4
                        }
                    }
                }
                i++
            }
            lastIndex = match.range.last + 1
        }

        if (lastIndex < raw.length) {
            pushStyle(activeSpanStyle())
            append(raw.substring(lastIndex))
            pop()
        }
    }
    if (cacheKey != null) {
        AnsiParseCache.put(cacheKey, parsed)
    }
    return parsed
}

private fun brightAnsiColor(index: Int): Color = when (index) {
    0 -> TerminalDim
    1 -> Color(0xFFFF5555)
    2 -> Color(0xFF8AE234)
    3 -> Color(0xFFFCE94F)
    4 -> Color(0xFF729FCF)
    5 -> Color(0xFFAD7FA8)
    6 -> Color(0xFF34E2E2)
    else -> Color.White
}

private fun xterm256Color(code: Int): Color {
    if (code == 202) return UbuntuOrange
    return when {
        code < 8 -> when (code) {
            0 -> Color(0xFF2E3436)
            1 -> TerminalRed
            2 -> TerminalGreen
            3 -> TerminalYellow
            4 -> TerminalBlue
            5 -> TerminalMagenta
            6 -> TerminalCyan
            else -> TerminalText
        }
        code < 16 -> brightAnsiColor(code - 8)
        code in 16..231 -> {
            val c = code - 16
            val r = (c / 36) * 51
            val g = ((c / 6) % 6) * 51
            val b = (c % 6) * 51
            Color(r, g, b)
        }
        code in 232..255 -> {
            val gray = (8 + (code - 232) * 10).coerceIn(0, 255)
            Color(gray, gray, gray)
        }
        else -> TerminalText
    }
}
