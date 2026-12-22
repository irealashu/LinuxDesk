package com.example

import com.example.data.local.LinuxDeskDatabase
import com.example.linux.runtime.InstanceConfigUtils
import com.example.linux.runtime.ProotBackend
import com.example.linux.runtime.RuntimeLaunchRequest
import com.example.service.MemorySwapMonitor
import com.example.ui.apps.RealmeKeepAliveHelper
import com.example.ui.apps.TerminalExtraKey
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class Phase2UnitTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun parseExtraBinds_filtersCommentsAndInvalidLines() {
        val raw = """
            # User bind mounts
            /sdcard/Projects:/mnt/projects
            /sdcard/Download:/mnt/dl ; /sdcard/Documents:/mnt/docs
            relative/path:/mnt/bad
            /sdcard/Projects:/mnt/projects
        """.trimIndent()

        val parsed = InstanceConfigUtils.parseExtraBinds(raw)
        assertEquals(
            listOf(
                "/sdcard/Projects:/mnt/projects",
                "/sdcard/Download:/mnt/dl",
                "/sdcard/Documents:/mnt/docs"
            ),
            parsed
        )
    }

    @Test
    fun parseCustomEnvVars_blocksHostLinkerLeakage() {
        val raw = """
            # Custom guest env
            EDITOR=nvim
            GOPROXY=https://proxy.golang.org,direct
            LD_LIBRARY_PATH=/data/app/host/lib/arm64
            LD_PRELOAD=/data/app/host/lib/libevil.so
            123BAD=nope
        """.trimIndent()

        val env = InstanceConfigUtils.parseCustomEnvVars(raw)
        assertEquals("nvim", env["EDITOR"])
        assertEquals("https://proxy.golang.org,direct", env["GOPROXY"])
        assertFalse(env.containsKey("LD_LIBRARY_PATH"))
        assertFalse(env.containsKey("LD_PRELOAD"))
        assertFalse(env.containsKey("123BAD"))
    }

    @Test
    fun copyDirectoryPreservingSymlinks_clonesFilesAndLinksVerbatim() {
        val src = tempFolder.newFolder("src_rootfs")
        val binDir = File(src, "bin").apply { mkdirs() }
        val busybox = File(binDir, "busybox").apply {
            writeText("#!/bin/sh\necho ok\n")
            setExecutable(true, false)
        }
        val shLink = File(binDir, "sh")
        Files.createSymbolicLink(shLink.toPath(), File("busybox").toPath())

        // Also add a circular symlink to verify size calculation does not recurse infinitely
        val loopLink = File(src, "loop_self")
        Files.createSymbolicLink(loopLink.toPath(), src.toPath())

        val dst = File(tempFolder.root, "cloned_rootfs")
        val copiedBytes = InstanceConfigUtils.copyDirectoryPreservingSymlinks(src, dst).getOrThrow()

        assertTrue(copiedBytes >= busybox.length())
        val clonedSh = File(dst, "bin/sh")
        assertTrue("Symlink must be preserved as symlink", Files.isSymbolicLink(clonedSh.toPath()))
        assertEquals("busybox", Files.readSymbolicLink(clonedSh.toPath()).toString())
        assertTrue("Executable bit must be preserved", File(dst, "bin/busybox").canExecute())

        val measuredSize = InstanceConfigUtils.computeDirectorySizeBytes(dst)
        assertEquals(copiedBytes, measuredSize)
    }

    @Test
    fun roomMigration1To2_addsAllPerInstanceColumns() {
        val sql = LinuxDeskDatabase.MIGRATION_1_2_STATEMENTS.joinToString("\n")
        assertTrue(sql.contains("defaultShell"))
        assertTrue(sql.contains("extraBinds"))
        assertTrue(sql.contains("customEnvVars"))
        assertTrue(sql.contains("startupCommand"))
        assertTrue(sql.contains("lowMemoryMode"))
        assertTrue(sql.contains("noSeccomp"))
        assertTrue(sql.contains("storageBytes"))
    }

    @Test
    fun prootBackend_appliesPerInstanceBindsEnvShellAndSeccompFlag() {
        val rootfs = tempFolder.newFolder("ubuntu_custom")
        File(rootfs, "usr/bin").mkdirs()
        File(rootfs, "usr/bin/env").writeText("#!/bin/sh\n")

        val spec = ProotBackend().buildCommand(
            RuntimeLaunchRequest(
                rootfsDir = rootfs,
                nativeLibraryDir = "/data/app/com.linuxdesk.app/lib/arm64",
                prootBinaryPath = "/data/app/com.linuxdesk.app/lib/arm64/libproot.so",
                prootTmpDir = tempFolder.newFolder("tmp"),
                devShmDir = tempFolder.newFolder("shm"),
                syntheticProcDir = tempFolder.newFolder("proc"),
                extraBinds = listOf("/sdcard/Code:/mnt/code"),
                guestShell = "/bin/zsh",
                customGuestEnv = mapOf(
                    "EDITOR" to "vim",
                    "LINUXDESK_LOW_MEMORY" to "1",
                    "LD_LIBRARY_PATH" to "/host/should/be/blocked"
                ),
                noSeccomp = false
            )
        )

        assertTrue(spec.arguments.contains("/sdcard/Code:/mnt/code"))
        assertTrue(spec.arguments.contains("EDITOR=vim"))
        assertTrue(spec.arguments.contains("LINUXDESK_LOW_MEMORY=1"))
        assertFalse(spec.arguments.any { it.startsWith("LD_LIBRARY_PATH=") })
        assertTrue(spec.arguments.contains("/bin/zsh"))
        assertFalse(spec.hostEnvironment.containsKey("PROOT_NO_SECCOMP"))
    }

    @Test
    fun terminalExtraKey_roundTripsCsvAndReorders() {
        val custom = listOf(TerminalExtraKey.ESC, TerminalExtraKey.TAB, TerminalExtraKey.CTRL, TerminalExtraKey.PIPE)
        val csv = TerminalExtraKey.toCsv(custom)
        assertEquals("ESC,TAB,CTRL,PIPE", csv)
        assertEquals(custom, TerminalExtraKey.parseCsv(csv))

        val moved = TerminalExtraKey.moveKey(custom, 2, -1)
        assertEquals(listOf(TerminalExtraKey.ESC, TerminalExtraKey.CTRL, TerminalExtraKey.TAB, TerminalExtraKey.PIPE), moved)

        // Blank or invalid CSV safely falls back to defaults
        assertEquals(TerminalExtraKey.DEFAULT_ORDER, TerminalExtraKey.parseCsv("   "))
        assertEquals(TerminalExtraKey.DEFAULT_ORDER, TerminalExtraKey.parseCsv("UNKNOWN_KEY"))
    }

    @Test
    fun memorySwapMonitor_parsesProcMemInfoAccurately() {
        val sampleProcMemInfo = """
            MemTotal:       12288000 kB
            MemFree:         2048000 kB
            MemAvailable:    6144000 kB
            Buffers:          256000 kB
            SwapTotal:       4096000 kB
            SwapFree:        3072000 kB
        """.trimIndent()

        val snap = MemorySwapMonitor.parseProcMemInfo(sampleProcMemInfo)
        assertEquals(12000L, snap.ramTotalMb)
        assertEquals(6000L, snap.ramUsedMb)
        assertEquals(4000L, snap.swapTotalMb)
        assertEquals(1000L, snap.swapUsedMb)
        assertTrue(snap.compactSummary().contains("RAM"))
        assertTrue(snap.compactSummary().contains("Swap"))
    }

    @Test
    fun realmeKeepAliveHelper_detectsOplusManufacturersCaseInsensitively() {
        assertTrue(RealmeKeepAliveHelper.isRealmeFamily("realme"))
        assertTrue(RealmeKeepAliveHelper.isRealmeFamily("Realme"))
        assertTrue(RealmeKeepAliveHelper.isRealmeFamily("OPPO"))
        assertTrue(RealmeKeepAliveHelper.isRealmeFamily("OnePlus"))
        assertFalse(RealmeKeepAliveHelper.isRealmeFamily("Google"))
        assertFalse(RealmeKeepAliveHelper.isRealmeFamily("Samsung"))
    }
}
