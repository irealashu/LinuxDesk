# LinuxDesk

**LinuxDesk** is a native-density Ubuntu/Windows-style Linux desktop environment for Android featuring a real rootless **PRoot** Linux container runtime, a native **C++17 POSIX PTY** terminal engine, an **RFB 3.8 X11/VNC** display client, a low-latency **PulseAudio PCM16** audio bridge, a multi-window compositor, and a full suite of built-in desktop apps — no root required.

## Highlights

- **Direct Full-Root PRoot Containers (No Root Required)**
  - Bundled `libproot.so`, `libloader.so`, `libloader32.so`, and `libbusybox.so` (396+ applets) executed from `nativeLibraryDir` (SELinux W^X compliant).
  - Unconditional full-root UID 0 / GID 0 launch via `ProotCommandBuilder` with clean `/usr/bin/env -i` isolation, `PROOT_NO_SECCOMP=1`, synthetic SELinux-safe `/proc` overrides, and per-instance `/tmp` & `/dev/shm` isolation.
  - Idempotent `RootfsAdminProvisioner` (passwordless `root`, `0440` sudoers rule, `pam_loginuid.so` bypass, `--no-sandbox` aliases for VS Code / Chromium / Chrome).
- **Multi-Distro Installer & Atomic Staging**
  - Built-in catalog (`app/src/main/assets/distros.json`): **Ubuntu 26.04 LTS**, **Ubuntu 24.04 LTS**, **Alpine 3.25**, **Debian 13 Trixie**, **Fedora 44**, **Arch Linux**, and **Kali Linux** — plus custom OCI/Docker image pulls and arbitrary `.tar.gz`/`.tar.xz` URLs or local archives.
  - Atomic extraction into `rootfs_staging_<uuid>/`, SHA-256 verification, `StatFs` 2.8× space check, ordered multi-layer OCI unpacking with whiteout support, and `manifest.json` metadata.
- **One-Tap Linux Package Installer from File Explorer**
  - Tap downloaded `.deb`, `.rpm`, `.apk`, `.AppImage`, or `.run` files (or use the `⋮` menu for `.sh` scripts) to automatically launch or reuse the matching PRoot distro and install/run them (`--appimage-extract-and-run` for FUSE-less PRoot).
- **Native POSIX PTY Terminal**
  - Real `open("/dev/ptmx")` / `fork()` / `TIOCSWINSZ` C++17 JNI engine (`liblinuxcore_pty.so`) with 32 KB zero-heap stack reads, ANSI/256-color/truecolor SGR rendering, alternate screen (`?1049h`/`l`), customizable Extra Keys bar, and raw `Ctrl`/`Alt`/`Esc`/`Tab`/arrow forwarding.
- **X11 / VNC Display & PulseAudio Bridge**
  - Hardware-accelerated RFB 3.8 client over `SurfaceView` supporting `FIT` / `FILL` / `PIXEL_1_1` viewport modes, Direct Touch & Trackpad modes (with tap-to-click & two-finger right-click), `SOURCE_MOUSE` hover & scroll wheel, soft-keyboard toggle, and Android 13+ `EXTRA_IS_SENSITIVE` clipboard protection.
  - Low-latency TCP PCM16 `AudioTrack` sink (`127.0.0.1:4713`) with 4-byte stereo frame alignment, underrun-driven buffer auto-scaling (`1× → 2× → 4×`), and `AudioDeviceCallback` route rebuilds.
- **Desktop Environment & Built-in Apps**
  - Multi-window compositor (Maximized, Floating drag/resize, Split Left/Right, Show Desktop sliver, Trash tray, Action Center).
  - Follows **Android system/auto-brightness** by default (`BRIGHTNESS_OVERRIDE_NONE`) with instant manual override in Quick Settings and Settings.
  - Safe display-cutout and Android 12+ rounded-corner insets.
  - Apps: **Terminal**, **X11 Display**, **Software Center**, **File Manager**, **Code Editor**, **Web Browser**, **System Monitor**, **Network & Dev Tools**, **Settings & System Doctor**, **Notes**, **Paint Studio**, **Spreadsheet**, **Media Player**, **Image Viewer**, **Calculator**, and **Calendar & Clock**.

## Requirements

- **Android**: API 26+ (Android 8.0+), 64-bit ABI (`arm64-v8a` recommended; `x86_64` supported in debug builds).
- **Build Environment**:
  - JDK 21
  - Gradle 9.3.1+
  - Android SDK (compileSdk 36.1, build-tools 36.0.0)
  - Android NDK + CMake 3.22.1+ (optional; compiles `liblinuxcore_pty.so` for real POSIX PTY support)

## Build & Run

```bash
# Clone the repository
git clone https://github.com/irealashu/LinuxDesk.git
cd LinuxDesk

# Build debug APK (also copies app-debug.apk to project root)
./gradlew assembleDebug

# Run unit tests
./gradlew testDebugUnitTest --tests "com.example.LinuxDeskFixesUnitTest" --tests "com.example.ProotBackendTest"

# Install onto a connected Android device
adb install -r app-debug.apk
```

> **Note**: On Windows, if `gradlew.bat` is not present, run with your cached Gradle 9.x `gradle.bat` or generate the wrapper via `gradle wrapper`. Debug builds require a `debug.keystore` in the project root (see `app/build.gradle.kts`).

## Documentation

- [ARCHITECTURE.md](ARCHITECTURE.md) — Runtime layers, native PTY bridge, PRoot isolation, X11/Audio pipelines
- [CONTRIBUTING.md](CONTRIBUTING.md) — Development setup, testing, and PR guidelines
- [CHANGELOG.md](CHANGELOG.md) — Release history and key improvements

## License

Licensed under the [MIT License](LICENSE) — Copyright (c) 2026 Ashutosh Singh.
