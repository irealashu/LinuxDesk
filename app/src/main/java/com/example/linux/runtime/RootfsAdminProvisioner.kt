package com.example.linux.runtime

import android.system.Os
import java.io.File

/**
 * Idempotent full-root admin provisioner for extracted Linux rootfs directories.
 * Guarded by `/root/.admin_provisioned` so subsequent launches skip work in < 1ms.
 *
 * Provisioning steps:
 * 1. Clear root password in `/etc/shadow` (unlocks passwordless root).
 * 2. Write `root ALL=(ALL:ALL) NOPASSWD: ALL` to `/etc/sudoers.d/00-linuxdesk-root` (0440).
 * 3. Comment out `pam_loginuid.so` in `/etc/pam.d/{su,su-l,sudo,common-session,system-auth}`.
 * 4. Append `--no-sandbox` aliases (VS Code, Chromium, Chrome) and X11/Mozilla env exports
 *    to `/root/.bashrc` and `/root/.profile`.
 */
object RootfsAdminProvisioner {

    private const val MARKER_REL_PATH = "root/.admin_provisioned"
    private const val PROFILE_MARKER = "# >>> LinuxDesk Full-Root Admin Profile >>>"

    private val PAM_TARGET_FILES = listOf(
        "etc/pam.d/su",
        "etc/pam.d/su-l",
        "etc/pam.d/sudo",
        "etc/pam.d/common-session",
        "etc/pam.d/system-auth"
    )

    private val ROOT_PROFILE_BLOCK = """

$PROFILE_MARKER
export HOME=/root
export USER=root
export LOGNAME=root
export MOZ_FAKE_NO_SANDBOX=1
export QT_X11_NO_MITSHM=1
export LIBGL_ALWAYS_SOFTWARE=1
alias code='code --no-sandbox --user-data-dir=/root/.vscode-root'
alias chromium='chromium --no-sandbox'
alias chromium-browser='chromium-browser --no-sandbox'
alias google-chrome='google-chrome --no-sandbox'
# <<< LinuxDesk Full-Root Admin Profile <<<
""".trimStart('\n')

    /**
     * Provisions the rootfs directory if `/root/.admin_provisioned` does not exist (or if `force = true`).
     * Returns true if provisioning ran, false if already provisioned.
     */
    fun provision(rootfsDir: File, force: Boolean = false): Boolean {
        val rootHome = File(rootfsDir, "root").apply { mkdirs() }
        val marker = File(rootfsDir, MARKER_REL_PATH)
        if (!force && marker.isFile) return false

        // 1. Clear root password in /etc/shadow so root is unlocked & passwordless
        clearRootShadowPassword(File(rootfsDir, "etc/shadow"))

        // 2. Write passwordless sudoers rule for root (0440)
        val sudoersDir = File(rootfsDir, "etc/sudoers.d").apply { mkdirs() }
        val sudoersRule = File(sudoersDir, "00-linuxdesk-root")
        runCatching {
            sudoersRule.writeText("root ALL=(ALL:ALL) NOPASSWD: ALL\n")
            runCatching { Os.chmod(sudoersRule.absolutePath, 0b100_100_000) } // 0440
        }

        // 3. Comment out pam_loginuid.so in PAM configs to bypass Android kernel audit EPERM blocks
        PAM_TARGET_FILES.forEach { rel ->
            commentOutPamLoginUid(File(rootfsDir, rel))
        }

        // 4. Append --no-sandbox aliases & X11/Mozilla env exports to /root/.bashrc & /root/.profile
        appendProfileBlockIfMissing(File(rootHome, ".bashrc"))
        appendProfileBlockIfMissing(File(rootHome, ".profile"))

        // 5. Write idempotency marker
        runCatching {
            marker.writeText("provisioned_at=${System.currentTimeMillis()}\nuid=0\ngid=0\n")
        }
        return true
    }

    private fun clearRootShadowPassword(shadowFile: File) {
        if (!shadowFile.isFile) return
        runCatching {
            val original = shadowFile.readText()
            val updated = original.lines().joinToString("\n") { line ->
                if (line.startsWith("root:")) {
                    val parts = line.split(":")
                    if (parts.size >= 2) {
                        val rest = parts.drop(2).joinToString(":")
                        "root::$rest"
                    } else {
                        line
                    }
                } else {
                    line
                }
            }
            if (updated != original) {
                shadowFile.writeText(updated)
            }
        }
    }

    private fun commentOutPamLoginUid(pamFile: File) {
        if (!pamFile.isFile) return
        runCatching {
            val original = pamFile.readText()
            if (!original.contains("pam_loginuid.so")) return
            val updated = original.lines().joinToString("\n") { line ->
                val trimmed = line.trimStart()
                if (!trimmed.startsWith("#") && trimmed.contains("pam_loginuid.so")) {
                    "# [LinuxDesk] disabled for Android PRoot: $line"
                } else {
                    line
                }
            }
            if (updated != original) {
                pamFile.writeText(updated)
            }
        }
    }

    private fun appendProfileBlockIfMissing(file: File) {
        runCatching {
            val existing = if (file.isFile) file.readText() else ""
            if (!existing.contains(PROFILE_MARKER)) {
                val sep = if (existing.isNotEmpty() && !existing.endsWith("\n")) "\n" else ""
                file.writeText(existing + sep + ROOT_PROFILE_BLOCK)
            }
        }
    }
}
