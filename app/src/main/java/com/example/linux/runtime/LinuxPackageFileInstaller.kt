package com.example.linux.runtime

import com.example.linux.LinuxFilesystem
import java.util.Locale

/**
 * Maps LinuxDesk virtual file paths to PRoot container paths and builds safe one-tap
 * install/execute commands for downloaded Linux packages (.deb, .rpm, .apk, .AppImage, .run, .sh).
 */
object LinuxPackageFileInstaller {

    fun isAutoInstallPackage(fileName: String): Boolean {
        val lower = fileName.lowercase(Locale.US)
        return lower.endsWith(".deb") ||
            lower.endsWith(".rpm") ||
            lower.endsWith(".apk") ||
            lower.endsWith(".appimage") ||
            lower.endsWith(".run")
    }

    fun isInstallableOrRunnable(fileName: String): Boolean {
        return isAutoInstallPackage(fileName) || fileName.lowercase(Locale.US).endsWith(".sh")
    }

    fun preferredPackageManagerForFile(fileName: String): String? {
        val lower = fileName.lowercase(Locale.US)
        return when {
            lower.endsWith(".deb") -> "apt"
            lower.endsWith(".rpm") -> "dnf"
            lower.endsWith(".apk") -> "apk"
            else -> null
        }
    }

    fun mapVirtualPathToProotPath(virtualPath: String): String {
        val normalized = virtualPath.trim()
        return when {
            normalized == LinuxFilesystem.HOME_VIRTUAL -> "/mnt/linuxdesk"
            normalized.startsWith("${LinuxFilesystem.HOME_VIRTUAL}/") ->
                "/mnt/linuxdesk/" + normalized.removePrefix("${LinuxFilesystem.HOME_VIRTUAL}/")
            else -> normalized
        }
    }

    fun buildInstallOrRunCommand(fileName: String, prootPath: String): String {
        val escaped = prootPath.replace("'", "'\"'\"'")
        val lower = fileName.lowercase(Locale.US)
        return when {
            lower.endsWith(".deb") ->
                "echo '[LinuxDesk] Installing DEB package: $escaped' && (apt-get install -y '$escaped' || (dpkg -i '$escaped' && apt-get install -f -y))"
            lower.endsWith(".rpm") ->
                "echo '[LinuxDesk] Installing RPM package: $escaped' && (dnf install -y '$escaped' || zypper install -y '$escaped' || rpm -ivh '$escaped')"
            lower.endsWith(".apk") ->
                "echo '[LinuxDesk] Installing Alpine APK package: $escaped' && apk add --allow-untrusted '$escaped'"
            lower.endsWith(".appimage") ->
                "echo '[LinuxDesk] Launching AppImage: $escaped' && chmod +x '$escaped' && DISPLAY=\${DISPLAY:-:1} '$escaped' --appimage-extract-and-run"
            lower.endsWith(".run") ->
                "echo '[LinuxDesk] Running installer: $escaped' && chmod +x '$escaped' && '$escaped'"
            else ->
                "echo '[LinuxDesk] Running script: $escaped' && chmod +x '$escaped' && sh '$escaped'"
        }
    }
}
