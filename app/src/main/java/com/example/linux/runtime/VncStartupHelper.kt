package com.example.linux.runtime

/**
 * Direct zero-login VNC & Desktop Environment startup generator.
 * Never uses display managers (gdm/sddm/lightdm) or VNC password prompts:
 * binds strictly to localhost (`-localhost yes -SecurityTypes None`) and starts the DE
 * via `dbus-launch --exit-with-session <desktopCmd>`.
 */
object VncStartupHelper {

    fun buildXstartupScript(
        displayNumber: Int = 1,
        pulsePort: Int = 4713,
        desktopCommand: String = "startxfce4",
        lowMemoryMode: Boolean = false
    ): String {
        val safeDisplay = displayNumber.coerceIn(0, 99)
        val safePulse = pulsePort.coerceIn(1024, 65535)
        val compositorDisable = "xfconf-query -c xfwm4 -p /general/use_compositing -s false 2>/dev/null || true"
        return buildString {
            appendLine("#!/bin/sh")
            appendLine("unset SESSION_MANAGER")
            appendLine("unset DBUS_SESSION_BUS_ADDRESS")
            appendLine("export HOME=/root")
            appendLine("export USER=root")
            appendLine("export DISPLAY=:$safeDisplay")
            appendLine("export PULSE_SERVER=tcp:127.0.0.1:$safePulse")
            appendLine("export MOZ_FAKE_NO_SANDBOX=1")
            appendLine("export QT_X11_NO_MITSHM=1")
            appendLine("export LIBGL_ALWAYS_SOFTWARE=1")
            appendLine("# Bridge guest PulseAudio null-sink PCM16 stream to Android AudioTrack on :$safePulse")
            appendLine("if command -v pulseaudio >/dev/null 2>&1; then")
            appendLine("  pulseaudio --start --exit-idle-time=-1 --load=\"module-null-sink sink_name=linuxdesk\" 2>/dev/null || true")
            appendLine("  if command -v parec >/dev/null 2>&1 && command -v nc >/dev/null 2>&1; then")
            appendLine("    (sleep 1 && parec --raw --rate=44100 --channels=2 --format=s16le -d linuxdesk.monitor 2>/dev/null | nc 127.0.0.1 $safePulse >/dev/null 2>&1) &")
            appendLine("  fi")
            appendLine("fi")
            if (lowMemoryMode) {
                appendLine("export XFCE_DISABLE_COMPOSITOR=1")
                appendLine("exec dbus-launch --exit-with-session sh -c '(sleep 2 && $compositorDisable) & exec $desktopCommand'")
            } else {
                appendLine("exec dbus-launch --exit-with-session $desktopCommand")
            }
        }
    }

    fun buildStartVncLauncherScript(
        displayNumber: Int = 1,
        geometry: String = "1280x720",
        lowMemoryMode: Boolean = false
    ): String {
        val safeDisplay = displayNumber.coerceIn(0, 99)
        val depth = if (lowMemoryMode) 16 else 24
        val vncPort = 5900 + safeDisplay
        val pidFile = "/tmp/linuxdesk-xvnc-$safeDisplay.pid"
        return buildString {
            appendLine("#!/bin/sh")
            appendLine("if [ -f $pidFile ]; then kill \"\$(cat $pidFile)\" 2>/dev/null || true; rm -f $pidFile; fi")
            appendLine("vncserver -kill :$safeDisplay 2>/dev/null || true")
            appendLine("pkill -f '[X]vnc :$safeDisplay' 2>/dev/null || true")
            appendLine("rm -f /tmp/.X$safeDisplay-lock /tmp/.X11-unix/X$safeDisplay 2>/dev/null || true")
            appendLine("Xvnc :$safeDisplay -geometry $geometry -depth $depth -localhost yes -SecurityTypes None &")
            appendLine("echo \$! > $pidFile")
            appendLine("sleep 1")
            appendLine("DISPLAY=:$safeDisplay /root/.vnc/xstartup &")
            appendLine("echo '[LinuxDesk] Direct VNC desktop running on 127.0.0.1:$vncPort (display=:$safeDisplay, depth=${depth}-bit, no-auth localhost)'")
        }
    }
}
