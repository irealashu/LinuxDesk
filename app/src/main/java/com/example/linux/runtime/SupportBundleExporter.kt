package com.example.linux.runtime

import android.app.ActivityManager
import android.content.Context
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * One-tap diagnostics & support bundle exporter (.zip):
 * Bundles `device_info.json`, `sessions_state.json` (active sessions + installed distro manifests),
 * and secret-scrubbed ring logs (`app.log`, `proot.log`, `x11.log`, `pulse.log`).
 */
object SupportBundleExporter {

    private const val MAX_RING_LINES = 400
    private val ringBuffers = mapOf(
        "app" to ArrayDeque<String>(),
        "proot" to ArrayDeque<String>(),
        "x11" to ArrayDeque<String>(),
        "pulse" to ArrayDeque<String>()
    )

    private val SECRET_PATTERNS = listOf(
        Regex("(?i)(authorization\\s*[:=]\\s*)(bearer\\s+)?[A-Za-z0-9._\\-+/=]{8,}"),
        Regex("(?i)(password|passwd|secret|token|api[_-]?key)\\s*[:=]\\s*[^\\s,;\"']+"),
        Regex("-----BEGIN [A-Z ]*PRIVATE KEY-----[\\s\\S]*?-----END [A-Z ]*PRIVATE KEY-----")
    )

    @Synchronized
    fun recordLog(channel: String, message: String) {
        val buf = ringBuffers[channel] ?: ringBuffers["app"] ?: return
        val scrubbed = scrubSecrets(message)
        buf.addLast("${System.currentTimeMillis()} $scrubbed")
        while (buf.size > MAX_RING_LINES) {
            buf.removeFirst()
        }
    }

    fun scrubSecrets(input: String): String {
        var out = input
        out = SECRET_PATTERNS[0].replace(out) { "${it.groupValues[1]}[REDACTED]" }
        out = SECRET_PATTERNS[1].replace(out) { "${it.groupValues[1]}=[REDACTED]" }
        out = SECRET_PATTERNS[2].replace(out, "[REDACTED_PRIVATE_KEY]")
        return out
    }

    fun exportToZip(
        context: Context,
        outputFile: File,
        sessions: Map<String, SessionStatus>,
        distrosRootDir: File
    ): Result<File> = runCatching {
        outputFile.parentFile?.mkdirs()

        val deviceJson = buildDeviceInfoJson(context)
        val sessionsJson = buildSessionsStateJson(sessions, distrosRootDir)

        ZipOutputStream(FileOutputStream(outputFile)).use { zos ->
            writeZipText(zos, "device_info.json", deviceJson.toString(2))
            writeZipText(zos, "sessions_state.json", sessionsJson.toString(2))
            synchronized(this) {
                ringBuffers.forEach { (name, lines) ->
                    val content = if (lines.isEmpty()) "(no logs recorded)\n" else lines.joinToString("\n") + "\n"
                    writeZipText(zos, "$name.log", content)
                }
            }
        }
        outputFile
    }

    private fun buildDeviceInfoJson(context: Context): JSONObject {
        val am = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
        val mi = ActivityManager.MemoryInfo()
        am?.getMemoryInfo(mi)
        return JSONObject().apply {
            put("manufacturer", Build.MANUFACTURER)
            put("model", Build.MODEL)
            put("socModel", if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) Build.SOC_MODEL else Build.HARDWARE)
            put("sdkInt", Build.VERSION.SDK_INT)
            put("release", Build.VERSION.RELEASE)
            put("supportedAbis", JSONArray(Build.SUPPORTED_ABIS.toList()))
            put("totalRamMb", mi.totalMem / (1024L * 1024L))
            put("availRamMb", mi.availMem / (1024L * 1024L))
            put("lowMemory", mi.lowMemory)
            put("exportedAtEpochMs", System.currentTimeMillis())
        }
    }

    private fun buildSessionsStateJson(
        sessions: Map<String, SessionStatus>,
        distrosRootDir: File
    ): JSONObject {
        val sessionsArr = JSONArray()
        sessions.values.forEach { s ->
            sessionsArr.put(
                JSONObject().apply {
                    put("sessionId", s.config.sessionId)
                    put("distroId", s.config.distroId)
                    put("displayNumber", s.config.displayNumber)
                    put("vncPort", s.config.vncPort)
                    put("pulsePort", s.config.pulsePort)
                    put("state", s.state.name)
                    put("rootPid", s.rootPid)
                    put("lowRamWarning", s.lowRamWarning)
                    put("lastError", s.lastError ?: "")
                }
            )
        }
        val manifestsArr = JSONArray()
        distrosRootDir.listFiles()?.forEach { dir ->
            val mf = File(dir, "manifest.json")
            if (mf.isFile) {
                runCatching { manifestsArr.put(JSONObject(mf.readText())) }
            }
        }
        return JSONObject().apply {
            put("sessions", sessionsArr)
            put("installedManifests", manifestsArr)
        }
    }

    private fun writeZipText(zos: ZipOutputStream, name: String, content: String) {
        zos.putNextEntry(ZipEntry(name))
        zos.write(content.toByteArray(Charsets.UTF_8))
        zos.closeEntry()
    }
}
