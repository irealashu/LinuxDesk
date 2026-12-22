package com.example.linux.runtime

import java.net.Inet4Address
import java.net.InetSocketAddress
import java.net.NetworkInterface
import java.net.Socket

/**
 * Built-in OpenSSH Server helper strictly configured for unprivileged PRoot port 8022
 * (Android non-root PRoot cannot bind privileged ports < 1024).
 */
object OpenSshHelper {

    const val DEFAULT_PORT = 8022

    fun buildSetupAndStartScript(
        packageManager: String,
        port: Int = DEFAULT_PORT,
        rootPassword: String? = null,
        authorizedPublicKey: String? = null
    ): String {
        val safePort = port.coerceIn(1024, 65535)
        val pm = packageManager.lowercase()
        val installCmd = when (pm) {
            "apt" -> "if ! command -v sshd >/dev/null 2>&1; then apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y openssh-server; fi"
            "apk" -> "if ! command -v sshd >/dev/null 2>&1; then apk update && apk add openssh; fi"
            "pacman" -> "if ! command -v sshd >/dev/null 2>&1; then pacman -Sy --noconfirm openssh; fi"
            "dnf" -> "if ! command -v sshd >/dev/null 2>&1; then dnf install -y openssh-server; fi"
            "zypper" -> "if ! command -v sshd >/dev/null 2>&1; then zypper refresh && zypper install -y openssh; fi"
            "xbps" -> "if ! command -v sshd >/dev/null 2>&1; then xbps-install -Sy openssh; fi"
            else -> "command -v sshd >/dev/null 2>&1 || echo 'Please install openssh-server manually'"
        }

        val sb = StringBuilder()
        sb.appendLine("echo '[LinuxDesk] Configuring OpenSSH Server on unprivileged port $safePort...'")
        sb.appendLine(installCmd)
        sb.appendLine("mkdir -p /run/sshd /var/run/sshd /etc/ssh /root/.ssh")
        sb.appendLine("chmod 700 /root/.ssh")
        sb.appendLine("ssh-keygen -A 2>/dev/null || true")
        sb.appendLine("cat <<'EOF' > /etc/ssh/sshd_config.linuxdesk")
        sb.appendLine("Port $safePort")
        sb.appendLine("PidFile /run/sshd/linuxdesk-sshd.pid")
        sb.appendLine("ListenAddress 0.0.0.0")
        sb.appendLine("PermitRootLogin yes")
        sb.appendLine("PasswordAuthentication yes")
        sb.appendLine("PubkeyAuthentication yes")
        sb.appendLine("UsePAM no")
        sb.appendLine("StrictModes no")
        sb.appendLine("Subsystem sftp internal-sftp")
        sb.appendLine("EOF")

        val cleanPass = rootPassword?.trim().orEmpty()
        if (cleanPass.isNotEmpty()) {
            val escaped = cleanPass.replace("'", "'\"'\"'")
            sb.appendLine("echo 'root:$escaped' | chpasswd 2>/dev/null || printf '%s\\n%s\\n' '$escaped' '$escaped' | passwd root 2>/dev/null || true")
        }

        val cleanPubKey = authorizedPublicKey?.trim().orEmpty()
        if (cleanPubKey.isNotEmpty()) {
            val escapedKey = cleanPubKey.replace("'", "'\"'\"'")
            sb.appendLine("grep -qxF '$escapedKey' /root/.ssh/authorized_keys 2>/dev/null || echo '$escapedKey' >> /root/.ssh/authorized_keys")
            sb.appendLine("chmod 600 /root/.ssh/authorized_keys")
            if (cleanPass.isEmpty()) {
                // Minimal rootfs images lock root with '!' in /etc/shadow, which blocks pubkey login too
                sb.appendLine("usermod -p '*' root 2>/dev/null || sed -i 's/^root:!/root:*/' /etc/shadow 2>/dev/null || true")
            }
        }

        sb.appendLine("if [ -f /run/sshd/linuxdesk-sshd.pid ]; then kill \"\$(cat /run/sshd/linuxdesk-sshd.pid)\" 2>/dev/null || true; rm -f /run/sshd/linuxdesk-sshd.pid; fi")
        sb.appendLine("pkill -f '[s]shd.*sshd_config.linuxdesk' 2>/dev/null || true")
        sb.appendLine("SSHD_BIN=\$(command -v sshd || echo /usr/sbin/sshd)")
        sb.appendLine("\"\$SSHD_BIN\" -f /etc/ssh/sshd_config.linuxdesk -p $safePort && echo '[LinuxDesk] OpenSSH listening on port $safePort' || echo '[LinuxDesk] sshd exited with error'")
        return sb.toString()
    }

    fun buildStopScript(port: Int = DEFAULT_PORT): String {
        val safePort = port.coerceIn(1024, 65535)
        return "if [ -f /run/sshd/linuxdesk-sshd.pid ]; then kill \"\$(cat /run/sshd/linuxdesk-sshd.pid)\" 2>/dev/null || true; rm -f /run/sshd/linuxdesk-sshd.pid; fi; pkill -f '[s]shd.*$safePort' 2>/dev/null || true; echo '[LinuxDesk] OpenSSH server stopped.'"
    }

    fun formatSshCommand(ipAddress: String, username: String = "root", port: Int = DEFAULT_PORT): String {
        val host = ipAddress.ifBlank { "127.0.0.1" }
        val user = username.ifBlank { "root" }
        return "ssh $user@$host -p $port"
    }

    fun getLocalLanIpv4Address(): String {
        return runCatching {
            val interfaces = NetworkInterface.getNetworkInterfaces() ?: return "127.0.0.1"
            val candidates = mutableListOf<String>()
            while (interfaces.hasMoreElements()) {
                val iface = interfaces.nextElement()
                if (!iface.isUp || iface.isLoopback) continue
                val addrs = iface.inetAddresses
                while (addrs.hasMoreElements()) {
                    val addr = addrs.nextElement()
                    if (addr is Inet4Address && !addr.isLoopbackAddress) {
                        val ip = addr.hostAddress ?: continue
                        if (addr.isSiteLocalAddress) return ip
                        candidates.add(ip)
                    }
                }
            }
            candidates.firstOrNull() ?: "127.0.0.1"
        }.getOrDefault("127.0.0.1")
    }

    fun isLocalPortOpen(port: Int = DEFAULT_PORT, timeoutMs: Int = 40): Boolean {
        return runCatching {
            Socket().use { sock ->
                sock.connect(InetSocketAddress("127.0.0.1", port), timeoutMs)
                true
            }
        }.getOrDefault(false)
    }
}
