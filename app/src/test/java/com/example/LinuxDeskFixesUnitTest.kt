package com.example

import com.example.linux.LinuxFilesystem
import com.example.linux.nativebridge.TerminalStreamBuffer
import com.example.linux.parseAnsiToAnnotatedString
import com.example.linux.runtime.LinuxSetupProfile
import com.example.linux.runtime.OpenSshHelper
import com.example.linux.runtime.RootFsPathUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.GZIPOutputStream

class LinuxDeskFixesUnitTest {

    @Test
    fun terminalStreamBuffer_consumesCharsetDesignatorAndPreservesAltScreen() {
        val buf = TerminalStreamBuffer()
        buf.feed("main line\r\n")
        // ESC ( B must not leak 'B' into text
        buf.feed("\u001B(Bhello\r\n")
        // Backspace after ANSI SGR must delete visible char, not corrupt escape sequence
        buf.feed("\u001B[32mab\b\u001B[0m\r\n")
        // Enter alternate screen, write TUI content, then exit alternate screen
        buf.feed("\u001B[?1049hTUI_SCREEN\r\n\u001B[?1049l")

        val lines = buf.snapshotLines()
        assertEquals(3, lines.size)
        assertEquals("main line", lines[0])
        assertEquals("hello", lines[1])
        assertEquals("\u001B[32ma\u001B[0m", lines[2])
    }

    @Test
    fun parseAnsiToAnnotatedString_doesNotResetBoldOnRgbZeroChannel() {
        val parsed = parseAnsiToAnnotatedString("\u001B[1;38;2;0;128;255mBlueBold\u001B[0m")
        assertEquals("BlueBold", parsed.text)
        val styles = parsed.spanStyles
        assertTrue(styles.isNotEmpty())
        assertEquals(androidx.compose.ui.text.font.FontWeight.Bold, styles.first().item.fontWeight)
    }

    @Test
    fun parsePaxHeaders_usesUtf8ByteLengthForNonAsciiPaths() {
        val pathValue = "path=dir/café.txt\n"
        val utf8Len = pathValue.toByteArray(Charsets.UTF_8).size
        // Total record length includes "<digits> " + pathValue
        val digits = (utf8Len + 3).toString()
        val record = "$digits $pathValue".toByteArray(Charsets.UTF_8)
        val parsed = RootFsPathUtils.parsePaxHeaders(record)
        assertEquals("dir/café.txt", parsed["path"])
    }

    @Test
    fun openSshHelper_avoidsSelfKillingPkillAndUnlocksRootForPubkey() {
        val startScript = OpenSshHelper.buildSetupAndStartScript(
            packageManager = "apt",
            port = 8022,
            rootPassword = null,
            authorizedPublicKey = "ssh-ed25519 AAAAC3NzaC1lZDI1NTE5AAAAITest user@host"
        )
        assertTrue(startScript.contains("PidFile /run/sshd/linuxdesk-sshd.pid"))
        assertTrue(startScript.contains("[s]shd.*sshd_config.linuxdesk"))
        assertTrue(startScript.contains("usermod -p '*' root"))

        val stopScript = OpenSshHelper.buildStopScript(8022)
        assertTrue(stopScript.contains("[s]shd.*8022"))
        assertFalse(stopScript.contains("pkill -f 'sshd"))
    }

    @Test
    fun setupProfiles_vncScriptCleansLocksAndRunsCompositorInsideDbus() {
        val script = LinuxSetupProfile.DESKTOP.buildInstallScript("apt", lowMemoryMode = true)
        assertTrue(script.contains("/tmp/linuxdesk-xvnc-1.pid"))
        assertTrue(script.contains("rm -f /tmp/.X1-lock /tmp/.X11-unix/X1"))
        assertTrue(script.contains("exec dbus-launch --exit-with-session sh -c"))
        assertTrue(script.contains("xfconf-query -c xfwm4"))
    }

    @Test
    fun linuxFilesystem_extractArchiveDoesNotInjectProotFilesOrDeleteExisting() {
        val tempDir = Files.createTempDirectory("linuxfs_archive_test").toFile()
        try {
            val fakeContext = object : android.content.ContextWrapper(null) {
                override fun getFilesDir(): File = tempDir
            }
            val fs = LinuxFilesystem(fakeContext)
            // Pre-create a file in target extract dir to ensure it is NOT wiped
            val targetDir = File(fs.homeDir, "myarchive").apply { mkdirs() }
            val existingFile = File(targetDir, "keep.txt").apply { writeText("keep-me") }

            // Build a minimal USTAR .tar.gz containing "hello.txt"
            val tarBytes = buildMinimalTar("hello.txt", "world".toByteArray())
            val archiveFile = File(fs.homeDir, "myarchive.tar.gz")
            GZIPOutputStream(FileOutputStream(archiveFile)).use { it.write(tarBytes) }

            val res = fs.extractArchive("/home/ubuntu/myarchive.tar.gz")
            assertTrue("extractArchive failed: ${res.exceptionOrNull()}", res.isSuccess)
            assertTrue("Existing file should be preserved", existingFile.exists())
            assertEquals("world", File(targetDir, "hello.txt").readText())
            assertFalse("Must not inject /etc/resolv.conf into user archive", File(targetDir, "etc/resolv.conf").exists())
        } finally {
            tempDir.deleteRecursively()
        }
    }

    @Test
    fun linuxPackageFileInstaller_mapsPathsAndBuildsSafeInstallCommands() {
        assertTrue(com.example.linux.runtime.LinuxPackageFileInstaller.isAutoInstallPackage("code_arm64.deb"))
        assertTrue(com.example.linux.runtime.LinuxPackageFileInstaller.isAutoInstallPackage("Obsidian.AppImage"))
        assertTrue(com.example.linux.runtime.LinuxPackageFileInstaller.isAutoInstallPackage("pkg.rpm"))
        assertTrue(com.example.linux.runtime.LinuxPackageFileInstaller.isAutoInstallPackage("tool.apk"))
        assertFalse(com.example.linux.runtime.LinuxPackageFileInstaller.isAutoInstallPackage("readme.txt"))
        assertFalse(com.example.linux.runtime.LinuxPackageFileInstaller.isAutoInstallPackage("script.sh"))
        assertTrue(com.example.linux.runtime.LinuxPackageFileInstaller.isInstallableOrRunnable("script.sh"))

        val mapped = com.example.linux.runtime.LinuxPackageFileInstaller.mapVirtualPathToProotPath("/home/ubuntu/Downloads/app.deb")
        assertEquals("/mnt/linuxdesk/Downloads/app.deb", mapped)
        assertEquals("apt", com.example.linux.runtime.LinuxPackageFileInstaller.preferredPackageManagerForFile("app.deb"))
        assertEquals("dnf", com.example.linux.runtime.LinuxPackageFileInstaller.preferredPackageManagerForFile("app.rpm"))
        assertEquals("apk", com.example.linux.runtime.LinuxPackageFileInstaller.preferredPackageManagerForFile("app.apk"))

        val debCmd = com.example.linux.runtime.LinuxPackageFileInstaller.buildInstallOrRunCommand("app.deb", mapped)
        assertTrue(debCmd.contains("apt-get install -y '/mnt/linuxdesk/Downloads/app.deb'"))
        val appImgCmd = com.example.linux.runtime.LinuxPackageFileInstaller.buildInstallOrRunCommand("MyApp.AppImage", "/mnt/linuxdesk/Downloads/MyApp.AppImage")
        assertTrue(appImgCmd.contains("--appimage-extract-and-run"))
    }

    @Test
    fun prootCommandBuilder_enforcesDirectFullRootAndCleanEnv() {
        val tempRoot = Files.createTempDirectory("proot_fullroot_test").toFile()
        try {
            val rootfs = File(tempRoot, "ubuntu").apply { mkdirs() }
            File(rootfs, "bin/bash").apply { parentFile?.mkdirs(); writeText("#!/bin/sh\n") }
            val spec = com.example.linux.runtime.ProotCommandBuilder.build(
                com.example.linux.runtime.ProotCommandBuilder.FullRootLaunchConfig(
                    rootfsDir = rootfs,
                    nativeLibraryDir = "/data/app/lib/arm64",
                    prootBinaryPath = "/data/app/lib/arm64/libproot.so",
                    prootTmpDir = File(tempRoot, "tmp"),
                    syntheticProcDir = File(tempRoot, "proc"),
                    sharedDir = File(tempRoot, "shared"),
                    sessionId = "sess-uuid-1234",
                    displayNumber = 2,
                    pulsePort = 4714
                )
            )
            assertTrue(spec.arguments.contains("--kill-on-exit"))
            assertTrue(spec.arguments.contains("--link2symlink"))
            assertTrue(spec.arguments.contains("-0"))
            assertTrue(spec.arguments.contains("-w"))
            assertTrue(spec.arguments.contains("/root"))
            assertTrue(spec.arguments.contains("HOME=/root"))
            assertTrue(spec.arguments.contains("USER=root"))
            assertTrue(spec.arguments.contains("MOZ_FAKE_NO_SANDBOX=1"))
            assertTrue(spec.arguments.contains("QT_X11_NO_MITSHM=1"))
            assertTrue(spec.arguments.contains("DISPLAY=:2"))
            assertTrue(spec.arguments.contains("PULSE_SERVER=tcp:127.0.0.1:4714"))
            assertTrue(spec.arguments.contains("LINUXDESK_SESSION_ID=sess-uuid-1234"))
            assertTrue(spec.arguments.contains("/bin/bash"))
            assertTrue(spec.arguments.contains("--login"))
            assertEquals("1", spec.hostEnvironment["PROOT_NO_SECCOMP"])
            assertEquals("sess-uuid-1234", spec.hostEnvironment["LINUXDESK_SESSION_ID"])
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun rootfsAdminProvisioner_isIdempotentAndProvisionsRootFiles() {
        val tempRoot = Files.createTempDirectory("admin_prov_test").toFile()
        try {
            val shadow = File(tempRoot, "etc/shadow").apply {
                parentFile?.mkdirs()
                writeText("root:!:19000:0:99999:7:::\nubuntu:*:19000:0:99999:7:::\n")
            }
            val pamSu = File(tempRoot, "etc/pam.d/su").apply {
                parentFile?.mkdirs()
                writeText("session required pam_loginuid.so\n")
            }

            assertTrue(com.example.linux.runtime.RootfsAdminProvisioner.provision(tempRoot))
            assertFalse("Second run must be idempotent no-op", com.example.linux.runtime.RootfsAdminProvisioner.provision(tempRoot))

            assertTrue(shadow.readText().startsWith("root::19000:"))
            assertEquals("root ALL=(ALL:ALL) NOPASSWD: ALL\n", File(tempRoot, "etc/sudoers.d/00-linuxdesk-root").readText())
            assertTrue(pamSu.readText().startsWith("# [LinuxDesk] disabled"))
            val bashrc = File(tempRoot, "root/.bashrc").readText()
            assertTrue(bashrc.contains("code --no-sandbox --user-data-dir=/root/.vscode-root"))
            assertTrue(bashrc.contains("chromium --no-sandbox"))
            assertTrue(File(tempRoot, "root/.admin_provisioned").isFile)
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun vncStartupHelper_andSessionManager_isolatePortsAndAvoidLoginManagers() {
        val xstartup = com.example.linux.runtime.VncStartupHelper.buildXstartupScript(displayNumber = 2, pulsePort = 4714)
        assertTrue(xstartup.contains("export DISPLAY=:2"))
        assertTrue(xstartup.contains("export PULSE_SERVER=tcp:127.0.0.1:4714"))
        assertTrue(xstartup.contains("dbus-launch --exit-with-session startxfce4"))
        assertFalse(xstartup.contains("lightdm"))
        assertFalse(xstartup.contains("gdm"))

        val launcher = com.example.linux.runtime.VncStartupHelper.buildStartVncLauncherScript(displayNumber = 2)
        assertTrue(launcher.contains("Xvnc :2"))
        assertTrue(launcher.contains("-localhost yes -SecurityTypes None"))

        val sm = com.example.linux.runtime.LinuxSessionManager()
        val c1 = sm.allocateSessionConfig("ubuntu-26.04")
        sm.markStarting(c1)
        sm.markRunning(c1.sessionId, 12345)
        val c2 = sm.allocateSessionConfig("alpine-3.25")
        assertEquals(1, c1.displayNumber)
        assertEquals(5901, c1.vncPort)
        assertEquals(4713, c1.pulsePort)
        assertEquals(2, c2.displayNumber)
        assertEquals(5902, c2.vncPort)
        assertEquals(4714, c2.pulsePort)

        val scrubbed = com.example.linux.runtime.SupportBundleExporter.scrubSecrets("Authorization: Bearer abcdef1234567890 password=mysecret")
        assertFalse(scrubbed.contains("abcdef1234567890"))
        assertFalse(scrubbed.contains("mysecret"))
    }

    @Test
    fun distroCatalog_noPlaceholderUrlAndPlaceholderDetected() {
        val bundledFile = File("src/main/assets/distros.json").takeIf { it.exists() }
            ?: File("app/src/main/assets/distros.json")
        val parsed = com.example.linux.runtime.DistroCatalogParser.parseJson(bundledFile.readText()).getOrThrow()
        assertFalse(
            "Bundled distros.json must not ship a dead placeholder catalogUrl",
            com.example.linux.runtime.DistroCatalogManager.isPlaceholderCatalogUrl(parsed.catalogUrl)
        )
        assertTrue(
            com.example.linux.runtime.DistroCatalogManager.isPlaceholderCatalogUrl(
                "https://raw.githubusercontent.com/linuxdesk-app/catalog/main/distros.json"
            )
        )
        assertTrue(parsed.distros.isNotEmpty())
    }

    private fun buildMinimalTar(name: String, content: ByteArray): ByteArray {
        val out = ByteArrayOutputStream()
        val header = ByteArray(512)
        val nameBytes = name.toByteArray(Charsets.UTF_8)
        System.arraycopy(nameBytes, 0, header, 0, nameBytes.size)
        "0000644\u0000".toByteArray().copyInto(header, 100)
        "0000000\u0000".toByteArray().copyInto(header, 108)
        "0000000\u0000".toByteArray().copyInto(header, 116)
        String.format("%011o\u0000", content.size).toByteArray().copyInto(header, 124)
        "00000000000\u0000".toByteArray().copyInto(header, 136)
        for (i in 148 until 156) header[i] = ' '.code.toByte()
        header[156] = '0'.code.toByte()
        "ustar\u000000".toByteArray().copyInto(header, 257)
        val checksum = header.sumOf { it.toInt() and 0xFF }
        String.format("%06o\u0000 ", checksum).toByteArray().copyInto(header, 148)
        out.write(header)
        out.write(content)
        val pad = (512 - (content.size % 512)) % 512
        if (pad > 0) out.write(ByteArray(pad))
        out.write(ByteArray(1024))
        return out.toByteArray()
    }
}
