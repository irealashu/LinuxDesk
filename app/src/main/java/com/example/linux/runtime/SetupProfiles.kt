package com.example.linux.runtime

/**
 * One-Tap Setup Profiles runnable inside any PRoot Linux container.
 * Automatically adapts package commands for `apt`, `apk`, `pacman`, `dnf`, `zypper`, and `xbps`.
 */
enum class LinuxSetupProfile(
    val id: String,
    val title: String,
    val approxSize: String,
    val summary: String,
    val isHeavyProfile: Boolean
) {
    MINIMAL(
        id = "minimal",
        title = "Minimal Essentials",
        approxSize = "~25 MB",
        summary = "ca-certificates, curl, nano, bash, procps & core TLS certificates",
        isHeavyProfile = false
    ),
    DEV(
        id = "dev",
        title = "Developer Toolchain",
        approxSize = "~180 MB",
        summary = "git, python3, pip, gcc/build-essential, vim, nano, tmux, curl, wget & openssh",
        isHeavyProfile = false
    ),
    DESKTOP(
        id = "desktop",
        title = "XFCE4 Graphical Desktop",
        approxSize = "~480 MB",
        summary = "XFCE4 desktop + TigerVNC (:1 / 5901) + dbus-x11 + xterm (auto-optimizes for Low-Memory Mode)",
        isHeavyProfile = true
    );

    fun buildInstallScript(packageManager: String, lowMemoryMode: Boolean = false): String {
        val pm = packageManager.lowercase()
        val installBlock = when (this) {
            MINIMAL -> when (pm) {
                "apt" -> "apt-get update && apt-get install -y ca-certificates curl nano bash procps"
                "apk" -> "apk update && apk add ca-certificates curl nano bash procps"
                "pacman" -> "pacman -Sy --noconfirm ca-certificates curl nano bash procps-ng"
                "dnf" -> "dnf install -y ca-certificates curl nano bash procps-ng"
                "zypper" -> "zypper refresh && zypper install -y ca-certificates curl nano bash procps"
                "xbps" -> "xbps-install -Sy ca-certificates curl nano bash procps-ng"
                else -> "echo 'Unknown package manager ($pm); verify /etc/os-release manually'"
            }

            DEV -> when (pm) {
                "apt" -> "apt-get update && apt-get install -y build-essential git curl wget python3 python3-pip vim nano tmux htop openssh-client ca-certificates"
                "apk" -> "apk update && apk add build-base git curl wget python3 py3-pip vim nano tmux htop openssh-client bash ca-certificates"
                "pacman" -> "pacman -Sy --noconfirm base-devel git curl wget python python-pip vim nano tmux htop openssh"
                "dnf" -> "dnf install -y gcc gcc-c++ make git curl wget python3 python3-pip vim nano tmux htop openssh-clients"
                "zypper" -> "zypper refresh && zypper install -y gcc gcc-c++ make git curl wget python3 python3-pip vim nano tmux htop openssh"
                "xbps" -> "xbps-install -Sy base-devel git curl wget python3 python3-pip vim nano tmux htop openssh"
                else -> "echo 'Unknown package manager ($pm); install git, python3, gcc manually'"
            }

            DESKTOP -> when (pm) {
                "apt" -> "DEBIAN_FRONTEND=noninteractive apt-get update && DEBIAN_FRONTEND=noninteractive apt-get install -y xfce4 xfce4-terminal tigervnc-standalone-server dbus-x11 xterm pulseaudio"
                "apk" -> "apk update && apk add xfce4 xfce4-terminal tigervnc dbus-x11 xterm font-dejavu pulseaudio"
                "pacman" -> "pacman -Sy --noconfirm xfce4 xfce4-terminal tigervnc dbus xterm ttf-dejavu pulseaudio"
                "dnf" -> "dnf install -y xfce4-session xfce4-panel xfwm4 xfdesktop xfce4-terminal tigervnc-server dbus-x11 xterm pulseaudio"
                "zypper" -> "zypper refresh && zypper install -y patterns-xfce-xfce tigervnc dbus-1-x11 xterm pulseaudio"
                "xbps" -> "xbps-install -Sy xfce4 xfce4-terminal tigervnc dbus-x11 xterm pulseaudio"
                else -> "echo 'Unknown package manager ($pm); install xfce4 & tigervnc manually'"
            }
        }

        if (this != DESKTOP) {
            return buildString {
                appendLine("echo '[LinuxDesk] Applying Setup Profile: $title ($pm)...'")
                appendLine(installBlock)
                appendLine("echo '[LinuxDesk] Profile $title complete.'")
            }
        }

        val xstartupBody = VncStartupHelper.buildXstartupScript(
            displayNumber = 1,
            pulsePort = 4713,
            desktopCommand = "startxfce4",
            lowMemoryMode = lowMemoryMode
        ).trimEnd()
        val launcherBody = VncStartupHelper.buildStartVncLauncherScript(
            displayNumber = 1,
            geometry = "1280x720",
            lowMemoryMode = lowMemoryMode
        ).trimEnd()

        return buildString {
            appendLine("echo '[LinuxDesk] Applying Setup Profile: $title ($pm, lowMemoryMode=$lowMemoryMode)...'")
            appendLine(installBlock)
            appendLine("mkdir -p /root/.vnc")
            appendLine("cat <<'EOF' > /root/.vnc/xstartup")
            appendLine(xstartupBody)
            appendLine("EOF")
            appendLine("chmod +x /root/.vnc/xstartup")
            appendLine("cat <<'EOF' > /usr/local/bin/start-linuxdesk-vnc")
            appendLine(launcherBody)
            appendLine("EOF")
            appendLine("chmod +x /usr/local/bin/start-linuxdesk-vnc")
            appendLine("echo '[LinuxDesk] Desktop profile ready! Run start-linuxdesk-vnc then open X11 Display.'")
        }
    }
}
