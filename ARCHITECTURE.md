# LinuxDesk Architecture

LinuxDesk is structured into four main layers inside a single Android application module (`:app`, `applicationId = "com.linuxdesk.app"`).

## 1. Native Layer (`app/src/main/cpp/` & `app/src/main/jniLibs/`)

- **`liblinuxcore_pty.so`** (`pty_engine.cpp`): C++17 JNI bridge providing real POSIX PTY sessions (`open("/dev/ptmx")`, `grantpt`/`unlockpt`/`ptsname_r`, `setsid`, `TIOCSCTTY`, `TIOCSWINSZ`, `SIGWINCH`), non-blocking `poll()` reads into a 32 KB stack buffer, process-group signaling, and `waitpid`.
- **Bundled Native Binaries** (`arm64-v8a` & `x86_64`, `useLegacyPackaging = true` for SELinux `execve` from `nativeLibraryDir`):
  - `libproot.so` + `libloader.so` / `libloader32.so` — rootless PRoot userspace container runtime.
  - `libbusybox.so` — symlinked into `filesDir/busybox_bin/` (396+ POSIX/GNU applets) with cached warm-start probing in `.busybox_target`.

## 2. Linux Runtime Layer (`com.example.linux`)

| Component | Responsibility |
| --- | --- |
| `ProotCommandBuilder` | Unconditional UID 0 / GID 0 PRoot launch spec, clean `/usr/bin/env -i`, synthetic `/proc`, per-instance `/tmp` & `/dev/shm`, `/mnt/android`. |
| `RootfsAdminProvisioner` | Idempotent (`/root/.admin_provisioned`) shadow unlock, `0440` passwordless sudoers, `pam_loginuid.so` comment-out, `--no-sandbox` aliases. |
| `LinuxSessionManager` | `SupervisorJob` + immutable `StateFlow<Map<String, SessionStatus>>`, isolated display/VNC/Pulse ports, `< 15%` RAM warning, `/proc/<pid>/environ` orphan cleanup. |
| `ExecutionEngine` | Tiered engine selection (`AVF` → `PRoot` → `QEMU` → `Chroot` → `HostLinuxEngine`) and `/etc/resolv.conf` DNS sync (filtering link-local IPv6). |
| `RootFsInstaller` | Resumable HTTPS downloads (with HTTP `416` recovery), SHA-256 verification, `StatFs` `2.8×` space check, UTF-8 PAX parsing, ordered multi-layer OCI extraction, atomic `rootfs_staging_<uuid>/` commit + `manifest.json`. |
| `DistroCatalogManager` / `Parser` | Loads bundled `assets/distros.json`, supports optional custom HTTPS catalog URLs with safe fallback when empty/404. |
| `LinuxPackageFileInstaller` | Maps `/home/ubuntu/...` → `/mnt/linuxdesk/...` and builds safe one-tap commands for `.deb`, `.rpm`, `.apk`, `.AppImage`, `.run`, and `.sh`. |
| `VncStartupHelper` & `SetupProfiles` | Direct zero-login `Xvnc :<N> -localhost yes -SecurityTypes None` with per-display PID file and `dbus-launch --exit-with-session startxfce4`. |
| `OpenSshHelper` | Unprivileged OpenSSH server setup on port `8022` with `PidFile` and non-self-killing `pkill`. |
| `SupportBundleExporter` | Exports `.zip` with `device_info.json`, `sessions_state.json`, installed manifests, and secret-scrubbed ring logs. |
| `LinuxFilesystem` | Sandboxed host rootfs operations, canonical traversal guards, symlink-safe traversal, and plain TAR/TAR.GZ/TAR.XZ/ZIP extraction. |

## 3. Display, Audio & Service Layer

- **`RfbDisplayClient`** (`com.example.linux.display`): RFB 3.8 client with DES auth, Raw / CopyRect / DesktopSize encodings, `ServerCutText` overflow draining, ordered outbound input `Channel`, serialized `SurfaceView` rendering, `FIT`/`FILL`/`PIXEL_1_1` viewport modes, and full modifier/function KeySym mapping.
- **`PulseAudioBridge`** (`com.example.linux.audio`): Localhost TCP PCM16 sink (`127.0.0.1:4713`) feeding Android low-latency `AudioTrack` with 4-byte stereo frame alignment, 2s underrun auto-scaling (`1× → 2× → 4×`), and `AudioDeviceCallback` route-switch rebuilds.
- **`ForegroundLinuxService`** (`com.example.service`): Keeps active PRoot/VNC/SSH sessions alive with `specialUse|dataSync` foreground service type, wake/Wi-Fi locks, and memory/thermal guardrails.

## 4. Desktop & App UI Layer (`com.example.desktop`, `com.example.ui`)

- Jetpack Compose + Material 3 desktop shell (`MainActivity`, `DesktopViewModel`, `DesktopSettingsStore` via DataStore, Room persistence via `LinuxDeskDatabase`).
- Multi-window manager (`UbuntuWindowManager`, `UbuntuWindowFrame`, `Windows11Taskbar`, `UbuntuDesktopHome`, `UbuntuOverlays`) with rounded-corner & display-cutout safe insets, system/manual brightness control, and paused background wallpaper animation under maximized windows.
