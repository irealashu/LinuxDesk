package com.example

import android.app.ApplicationExitInfo
import android.content.ComponentCallbacks2
import com.example.linux.runtime.DoctorCheckStatus
import com.example.linux.runtime.LinuxSetupProfile
import com.example.linux.runtime.OpenSshHelper
import com.example.linux.runtime.RootFsBackupManager
import com.example.linux.runtime.SystemDoctorEngine
import com.example.linux.runtime.SystemDoctorInput
import com.example.service.GuardrailState
import com.example.service.MemoryLimiterIncident
import com.example.service.MemoryPressureLevel
import com.example.service.MemorySwapSnapshot
import com.example.service.ThermalLevel
import com.example.service.ThermalMemoryGuard
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths

class Phase3UnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun `tar xz backup round-trip preserves files symlinks long paths and excludes transient dirs`() {
        val srcRoot = tempFolder.newFolder("src_rootfs")
        val binDir = File(srcRoot, "bin").apply { mkdirs() }
        val busybox = File(binDir, "busybox").apply {
            writeText("#!/bin/sh\necho ok\n")
            setExecutable(true, false)
        }
        val shLink = File(binDir, "sh")
        Files.createSymbolicLink(shLink.toPath(), Paths.get("busybox"))

        // Long path (> 100 chars) to exercise PAX extended header writer & parser
        val deepDir = File(
            srcRoot,
            "usr/share/linuxdesk/very_long_directory_segment_alpha/very_long_directory_segment_beta/very_long_directory_segment_gamma"
        ).apply { mkdirs() }
        val deepFile = File(deepDir, "config_payload_with_long_name.txt").apply {
            writeText("hello-linuxdesk-phase3")
        }

        // Transient directories that MUST be excluded from backup archive
        File(srcRoot, "proc/1").apply { mkdirs() }
        File(srcRoot, "proc/1/cmdline").writeText("init")
        File(srcRoot, "tmp").apply { mkdirs() }
        File(srcRoot, "tmp/ephemeral.tmp").writeText("should-not-archive")

        val baos = ByteArrayOutputStream()
        val exportResult = RootFsBackupManager.exportToTarXz(
            rootfsDir = srcRoot,
            outputStream = baos,
            compressionPreset = 1
        )
        val archiveBytes = baos.toByteArray()

        // Verify valid XZ magic header: FD 37 7A 58 5A 00
        assertTrue(archiveBytes.size > 32)
        assertEquals(0xFD.toByte(), archiveBytes[0])
        assertEquals('7'.code.toByte(), archiveBytes[1])
        assertEquals('z'.code.toByte(), archiveBytes[2])
        assertEquals('X'.code.toByte(), archiveBytes[3])
        assertEquals('Z'.code.toByte(), archiveBytes[4])
        assertEquals(0x00.toByte(), archiveBytes[5])
        assertTrue(exportResult.entriesArchived >= 4)

        // Restore into a clean directory
        val restoredRoot = tempFolder.newFolder("restored_rootfs")
        val restoreResult = RootFsBackupManager.restoreFromStream(
            inputStream = ByteArrayInputStream(archiveBytes),
            targetRootfsDir = restoredRoot
        )
        assertTrue(restoreResult.entriesRestored >= 4)

        // Verify regular file + symlink + PAX long path restored intact
        assertEquals(busybox.readText(), File(restoredRoot, "bin/busybox").readText())
        val restoredLink = File(restoredRoot, "bin/sh").toPath()
        assertTrue(Files.isSymbolicLink(restoredLink))
        assertEquals("busybox", Files.readSymbolicLink(restoredLink).toString())

        val restoredDeep = File(
            restoredRoot,
            "usr/share/linuxdesk/very_long_directory_segment_alpha/very_long_directory_segment_beta/very_long_directory_segment_gamma/config_payload_with_long_name.txt"
        )
        assertTrue("Long PAX path should be restored", restoredDeep.isFile)
        assertEquals(deepFile.readText(), restoredDeep.readText())

        // Verify transient files were excluded
        assertFalse(File(restoredRoot, "proc/1/cmdline").exists())
        assertFalse(File(restoredRoot, "tmp/ephemeral.tmp").exists())
    }

    @Test
    fun `setup profiles adapt package managers and low memory desktop mode`() {
        val aptDev = LinuxSetupProfile.DEV.buildInstallScript("apt", lowMemoryMode = false)
        assertTrue(aptDev.contains("apt-get install -y build-essential git"))

        val apkMinimal = LinuxSetupProfile.MINIMAL.buildInstallScript("apk", lowMemoryMode = false)
        assertTrue(apkMinimal.contains("apk add ca-certificates curl nano bash"))

        val pacmanDev = LinuxSetupProfile.DEV.buildInstallScript("pacman", lowMemoryMode = false)
        assertTrue(pacmanDev.contains("pacman -Sy --noconfirm base-devel"))

        val lowMemDesktop = LinuxSetupProfile.DESKTOP.buildInstallScript("apt", lowMemoryMode = true)
        assertTrue(lowMemDesktop.contains("use_compositing -s false"))
        assertTrue(lowMemDesktop.contains("-depth 16"))
        assertTrue(lowMemDesktop.contains("XFCE_DISABLE_COMPOSITOR=1"))

        val standardDesktop = LinuxSetupProfile.DESKTOP.buildInstallScript("apt", lowMemoryMode = false)
        assertTrue(standardDesktop.contains("-depth 24"))
        assertFalse(standardDesktop.contains("XFCE_DISABLE_COMPOSITOR=1"))
    }

    @Test
    fun `openssh helper generates unprivileged port 8022 config and ssh command`() {
        val script = OpenSshHelper.buildSetupAndStartScript(
            packageManager = "apt",
            port = 8022,
            rootPassword = "secret-pass",
            authorizedPublicKey = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAITest user@host"
        )
        assertTrue(script.contains("Port 8022"))
        assertTrue(script.contains("ssh-keygen -A"))
        assertTrue(script.contains("UsePAM no"))
        assertTrue(script.contains("PermitRootLogin yes"))
        assertTrue(script.contains("chpasswd"))
        assertTrue(script.contains("authorized_keys"))
        assertTrue(script.contains("-p 8022"))

        assertEquals(
            "ssh root@192.168.1.42 -p 8022",
            OpenSshHelper.formatSshCommand("192.168.1.42", "root", 8022)
        )
    }

    @Test
    fun `thermal and memory guardrails detect anonswap exits and trim pressure`() {
        assertTrue(
            ThermalMemoryGuard.isMemoryLimiterExit(
                ApplicationExitInfo.REASON_OTHER,
                "Process terminated by MemoryLimiter:AnonSwap threshold"
            )
        )
        assertFalse(
            ThermalMemoryGuard.isMemoryLimiterExit(
                ApplicationExitInfo.REASON_USER_REQUESTED,
                "Normal swipe close"
            )
        )

        val incident = MemoryLimiterIncident(detected = true, appUid = 10421)
        assertEquals("adb shell am memory-limiter ignore 10421", incident.ignoreAdbCommand())
        assertEquals("adb shell am memory-limiter status", incident.statusAdbCommand())

        assertEquals(
            MemoryPressureLevel.CRITICAL,
            ThermalMemoryGuard.mapTrimLevelToPressure(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL)
        )
        assertEquals(
            MemoryPressureLevel.LOW,
            ThermalMemoryGuard.mapTrimLevelToPressure(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW)
        )

        val highSwapSnap = MemorySwapSnapshot(
            ramUsedMb = 6000,
            ramTotalMb = 12000,
            swapUsedMb = 3600,
            swapTotalMb = 4000,
            lowMemory = false
        )
        assertEquals(
            MemoryPressureLevel.CRITICAL,
            ThermalMemoryGuard.evaluateMemoryPressure(highSwapSnap)
        )

        assertFalse(ThermalLevel.LIGHT.isWarning)
        assertTrue(ThermalLevel.MODERATE.isWarning)
        assertFalse(ThermalLevel.MODERATE.isSevereOrHigher)
        assertTrue(ThermalLevel.SEVERE.isSevereOrHigher)
    }

    @Test
    fun `system doctor evaluates healthy and degraded android 17 states and formats report`() {
        val degraded = SystemDoctorInput(
            supportedAbis = listOf("arm64-v8a"),
            prootBundled = true,
            prootLoaderBundled = true,
            nativePtyReady = true,
            noSeccompEnabled = true,
            freeStorageMb = 150L,
            memorySwap = MemorySwapSnapshot(10000, 12000, 3500, 4000, lowMemory = true),
            guardrail = GuardrailState(
                thermalLevel = ThermalLevel.SEVERE,
                memoryPressure = MemoryPressureLevel.CRITICAL,
                memoryLimiterIncident = MemoryLimiterIncident(detected = true, appUid = 10333)
            ),
            batteryOptimizationIgnored = false,
            serviceRunning = true,
            wakeLockHeld = true,
            wifiLockHeld = false,
            dnsServers = listOf("1.1.1.1"),
            safTreeConfigured = true,
            allFilesAccessGranted = false,
            isWorkOrPrivateProfile = true,
            deviceModel = "Realme GT 7",
            androidSdkInt = 37,
            appUid = 10333
        )

        val checks = SystemDoctorEngine.evaluateChecks(degraded)
        val byId = checks.associateBy { it.id }

        assertEquals(DoctorCheckStatus.PASS, byId["abi"]?.status)
        assertEquals(DoctorCheckStatus.PASS, byId["proot_binaries"]?.status)
        assertEquals(DoctorCheckStatus.FAIL, byId["storage"]?.status)
        assertEquals(DoctorCheckStatus.FAIL, byId["memory_limiter"]?.status)
        assertEquals(DoctorCheckStatus.FAIL, byId["thermal"]?.status)
        assertEquals(DoctorCheckStatus.WARN, byId["battery_keep_alive"]?.status)
        assertEquals(DoctorCheckStatus.WARN, byId["profile_isolation"]?.status)

        val report = SystemDoctorEngine.formatReport(
            checks = checks,
            deviceModel = "Realme GT 7",
            androidVersion = "Android 17 (API 37)",
            appUid = 10333
        )
        assertTrue(report.contains("LinuxDesk System Doctor Report"))
        assertTrue(report.contains("adb shell am memory-limiter ignore 10333"))
        assertTrue(report.contains(SystemDoctorEngine.PHANTOM_PROC_DISABLE_CMD))
        assertTrue(report.contains(SystemDoctorEngine.PHANTOM_PROC_MAX_CMD))
    }
}
