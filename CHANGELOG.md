# Changelog

All notable changes to **LinuxDesk** are documented in this file.

## [2.2.0-gt7] - 2026-12-22

### Added
- **Direct Full-Root PRoot Provisioning**: `ProotCommandBuilder`, `RootfsAdminProvisioner` (idempotent via `/root/.admin_provisioned`), and `VncStartupHelper` (direct zero-login `Xvnc` + `dbus-launch`).
- **Core Reliability & Orchestration**: `LinuxSessionManager` (state machine, isolated display/VNC/Pulse ports, orphan `/proc/<pid>/environ` cleanup), atomic `rootfs_staging_<uuid>/` extraction with `manifest.json` and `2.8×` `StatFs` check, and `SupportBundleExporter` (secret-scrubbed `.zip` diagnostics).
- **One-Tap Package Installer in File Explorer**: `LinuxPackageFileInstaller` supports `.deb`, `.rpm`, `.apk`, `.AppImage` (`--appimage-extract-and-run`), `.run`, and `.sh` with package icons and context menu actions.
- **Android Auto-Brightness & Manual Override**: `useSystemBrightness` defaults to `true` (`BRIGHTNESS_OVERRIDE_NONE`) with quick toggle in Action Center and Settings → Display & Brightness.
- **X11 & Audio Hardening**: `FIT` / `FILL` / `PIXEL_1_1` viewport modes, `SOURCE_MOUSE` hover & `AXIS_VSCROLL` wheel events, Android 13+ `EXTRA_IS_SENSITIVE` clipboard filtering, Trackpad tap/two-finger click + soft-keyboard trigger, 4-byte PCM frame alignment, underrun buffer auto-scaling (`1× → 2× → 4×`), and `AudioDeviceCallback` route-switch rebuilds.
- **Native POSIX PTY**: Enabled CMake/NDK compilation of `liblinuxcore_pty.so` (`arm64-v8a` & `x86_64`) with a zero-heap 32 KB stack read buffer.

### Fixed
- **HTTP 404 Fetching Distro Catalog**: Removed dead placeholder `catalogUrl` from `assets/distros.json`, stopped persisting failed URLs to DataStore, added safe fallback to bundled catalog, and fixed `bundled.updatedAt` cache comparison.
- **Window Corner Clipping**: Added `WindowInsets.displayCutout` and Android 12+ physical `RoundedCorner` safe-inset padding, plus subtle rounding on maximized windows.
- **Desktop Touch Grain/Sparkle Effect**: Disabled full-screen `combinedClickable` ripple indication (`indication = null`) on `UbuntuDesktopHome`.
- **Terminal & Runtime Bugs**: Fixed `NativeFdPtySession.isAlive` `ECHILD` loop, ANSI charset/backspace/alt-screen handling, RGB/256-color SGR `0` reset bug, live PTY arrow/`Tab`/`Esc`/`Ctrl` forwarding, UTF-8 PAX header lengths, HTTP `416` resume recovery, ordered multi-layer OCI extraction, per-instance `/tmp` isolation, IPv6 link-local DNS filtering, safe plain-TAR archive extraction in `LinuxFilesystem`, OpenSSH non-self-killing `pkill` + locked-root pubkey unlock, and `WindowManager` drag/first-tap issues.
- **Performance**: Removed composition-time `filesystemHasTrash()` I/O, moved `refreshFilesystemViews()` and `MediaPlayerApp` scans to `Dispatchers.IO`, slowed idle telemetry polling to 10s, paused animated wallpapers under maximized windows, cached BusyBox warm-start applet counts, and excluded PRoot directories from Auto Backup.
- **Project Branding**: Renamed all remaining `LinuxFlow` references to `LinuxDesk`.
