package com.example.domain.model

import android.os.Build
import androidx.compose.runtime.Immutable

enum class LinuxBackendType(
    val displayName: String,
    val shortBadge: String,
    val description: String,
    val supportsSystemd: Boolean
) {
    AVF(
        displayName = "Android Virtualization Framework",
        shortBadge = "AVF KVM",
        description = "Hardware-accelerated ARM64 Linux kernel via Android VirtualMachineManager / KVM",
        supportsSystemd = true
    ),
    PROOT(
        displayName = "PRoot Userspace Container",
        shortBadge = "PRoot",
        description = "Universal rootless Linux userspace container with syscall translation & fake-root",
        supportsSystemd = false
    ),
    QEMU(
        displayName = "QEMU System Emulation",
        shortBadge = "QEMU TCG",
        description = "Full ARM64/x86_64 machine emulation running unmodified Linux kernels",
        supportsSystemd = true
    ),
    CHROOT(
        displayName = "Rooted Chroot",
        shortBadge = "Chroot",
        description = "Direct kernel namespace chroot via su (requires rooted device)",
        supportsSystemd = false
    ),
    NATIVE_SH(
        displayName = "BusyBox / Host Linux Shell",
        shortBadge = "BusyBox",
        description = "Direct sandboxed execution on the host Android Linux kernel with 396 BusyBox applets",
        supportsSystemd = false
    );

    companion object {
        fun fromName(name: String): LinuxBackendType =
            entries.firstOrNull { it.name == name } ?: PROOT
    }
}

enum class LinuxDistro(
    val id: String,
    val displayName: String,
    val releaseLabel: String,
    val packageManager: String,
    val defaultShell: String,
    val defaultUser: String,
    val rootfsDownloadUrl: String,
    val x86_64RootfsDownloadUrl: String,
    val approxSizeMb: Int,
    val expectedSha256: String,
    val accentHex: Long
) {
    ALPINE_3_20(
        id = "alpine-3.25",
        displayName = "Alpine Linux 3.25",
        releaseLabel = "Fast Full Linux • apk (4 MB)",
        packageManager = "apk",
        defaultShell = "/bin/ash",
        defaultUser = "root",
        rootfsDownloadUrl = "https://dl-cdn.alpinelinux.org/alpine/v3.25/releases/aarch64/alpine-minirootfs-3.25.0-aarch64.tar.gz",
        x86_64RootfsDownloadUrl = "https://dl-cdn.alpinelinux.org/alpine/v3.25/releases/x86_64/alpine-minirootfs-3.25.0-x86_64.tar.gz",
        approxSizeMb = 4,
        expectedSha256 = "",
        accentHex = 0xFF0D597F
    ),
    UBUNTU_24_04(
        id = "ubuntu-26.04",
        displayName = "Ubuntu 26.04 LTS",
        releaseLabel = "Resolute Raccoon • Full apt (32 MB)",
        packageManager = "apt",
        defaultShell = "/bin/bash",
        defaultUser = "root",
        rootfsDownloadUrl = "https://cdimage.ubuntu.com/ubuntu-base/releases/26.04/release/ubuntu-base-26.04.1-base-arm64.tar.gz",
        x86_64RootfsDownloadUrl = "https://cdimage.ubuntu.com/ubuntu-base/releases/26.04/release/ubuntu-base-26.04.1-base-amd64.tar.gz",
        approxSizeMb = 32,
        expectedSha256 = "",
        accentHex = 0xFFE95420
    ),
    DEBIAN_12(
        id = "debian-13",
        displayName = "Debian 13 Trixie",
        releaseLabel = "Trixie Slim • Full apt (29 MB)",
        packageManager = "apt",
        defaultShell = "/bin/bash",
        defaultUser = "root",
        rootfsDownloadUrl = "https://github.com/debuerreotype/docker-debian-artifacts/raw/dist-arm64v8/trixie/slim/oci/blobs/rootfs.tar.gz",
        x86_64RootfsDownloadUrl = "https://github.com/debuerreotype/docker-debian-artifacts/raw/dist-amd64/trixie/slim/oci/blobs/rootfs.tar.gz",
        approxSizeMb = 29,
        expectedSha256 = "",
        accentHex = 0xFFD70A53
    ),
    KALI_ROLLING(
        id = "kali-rolling",
        displayName = "Kali Linux",
        releaseLabel = "Rolling NetHunter • apt (130 MB)",
        packageManager = "apt",
        defaultShell = "/bin/bash",
        defaultUser = "root",
        rootfsDownloadUrl = "https://kali.download/nethunter-images/current/rootfs/kali-nethunter-rootfs-minimal-arm64.tar.xz",
        x86_64RootfsDownloadUrl = "https://kali.download/nethunter-images/current/rootfs/kali-nethunter-rootfs-minimal-amd64.tar.xz",
        approxSizeMb = 130,
        expectedSha256 = "",
        accentHex = 0xFF367BF0
    ),
    ARCH_LINUX(
        id = "arch-arm64",
        displayName = "Arch Linux",
        releaseLabel = "Rolling • pacman (ARM64/x86_64)",
        packageManager = "pacman",
        defaultShell = "/bin/bash",
        defaultUser = "root",
        rootfsDownloadUrl = "https://fl.us.mirror.archlinuxarm.org/os/ArchLinuxARM-aarch64-latest.tar.gz",
        x86_64RootfsDownloadUrl = "https://geo.mirror.pkgbuild.com/iso/latest/archlinux-bootstrap-x86_64.tar.zst",
        approxSizeMb = 500,
        expectedSha256 = "",
        accentHex = 0xFF1793D1
    ),
    FEDORA_41(
        id = "fedora-44",
        displayName = "Fedora 44",
        releaseLabel = "Workstation Base • dnf (60 MB)",
        packageManager = "dnf",
        defaultShell = "/bin/bash",
        defaultUser = "root",
        rootfsDownloadUrl = "https://dl.fedoraproject.org/pub/fedora/linux/releases/44/Container/aarch64/images/Fedora-Container-Base-Generic-44-1.7.aarch64.oci.tar.xz",
        x86_64RootfsDownloadUrl = "https://dl.fedoraproject.org/pub/fedora/linux/releases/44/Container/x86_64/images/Fedora-Container-Base-Generic-44-1.7.x86_64.oci.tar.xz",
        approxSizeMb = 60,
        expectedSha256 = "",
        accentHex = 0xFF294172
    );

    fun downloadUrlForHostAbi(): String {
        return if (isHostAbiX86_64()) x86_64RootfsDownloadUrl else rootfsDownloadUrl
    }

    companion object {
        fun isHostAbiX86_64(): Boolean {
            val primary = Build.SUPPORTED_ABIS.firstOrNull().orEmpty()
            return primary.equals("x86_64", ignoreCase = true) || primary.equals("x86", ignoreCase = true)
        }

        fun hostAbiLabel(): String {
            return Build.SUPPORTED_ABIS.firstOrNull() ?: "arm64-v8a"
        }

        fun fromId(id: String): LinuxDistro =
            entries.firstOrNull { it.id == id } ?: fromAlias(id) ?: UBUNTU_24_04

        fun fromAlias(alias: String): LinuxDistro? {
            val key = alias.trim().lowercase()
            return when {
                key == "alpine" || key.startsWith("alpine") -> ALPINE_3_20
                key == "ubuntu" || key.startsWith("ubuntu") || key == "resolute" || key == "noble" -> UBUNTU_24_04
                key == "debian" || key.startsWith("debian") || key == "trixie" || key == "bookworm" -> DEBIAN_12
                key == "kali" || key.startsWith("kali") -> KALI_ROLLING
                key == "arch" || key.startsWith("arch") -> ARCH_LINUX
                key == "fedora" || key.startsWith("fedora") -> FEDORA_41
                else -> entries.firstOrNull { it.id.equals(key, ignoreCase = true) }
            }
        }
    }
}

enum class LinuxInstanceStatus {
    NOT_INSTALLED,
    DOWNLOADING,
    EXTRACTING,
    STOPPED,
    STARTING,
    RUNNING,
    ERROR;

    companion object {
        fun fromName(name: String): LinuxInstanceStatus =
            entries.firstOrNull { it.name == name } ?: STOPPED
    }
}

enum class DesktopItemType {
    APP_SHORTCUT,
    FOLDER,
    FILE,
    LINUX_DESKTOP_ENTRY;

    companion object {
        fun fromName(name: String): DesktopItemType =
            entries.firstOrNull { it.name == name } ?: APP_SHORTCUT
    }
}

enum class WindowMode {
    MAXIMIZED,
    FLOATING,
    SNAP_LEFT,
    SNAP_RIGHT,
    MINIMIZED;

    companion object {
        fun fromName(name: String): WindowMode =
            entries.firstOrNull { it.name == name } ?: MAXIMIZED
    }
}

@Immutable
data class LinuxEngineCapabilities(
    val avfSupported: Boolean = false,
    val kvmAccessible: Boolean = false,
    val prootBinaryPath: String? = null,
    val prootLoaderPath: String? = null,
    val prootLoader32Path: String? = null,
    val busyboxBinaryPath: String? = null,
    val busyboxSymlinkPath: String? = null,
    val busyboxBinDir: String? = null,
    val busyboxAppletCount: Int = 0,
    val qemuBinaryPath: String? = null,
    val virglBinaryPath: String? = null,
    val nativePtyLoaded: Boolean = false,
    val rootSuAvailable: Boolean = false,
    val nativeLibraryDir: String = ""
) {
    val recommendedBackend: LinuxBackendType
        get() = when {
            avfSupported && kvmAccessible -> LinuxBackendType.AVF
            prootBinaryPath != null -> LinuxBackendType.PROOT
            qemuBinaryPath != null -> LinuxBackendType.QEMU
            else -> LinuxBackendType.NATIVE_SH
        }
}
