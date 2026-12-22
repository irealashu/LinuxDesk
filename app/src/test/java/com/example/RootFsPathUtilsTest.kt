package com.example

import com.example.linux.runtime.RootFsPathUtils
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files
import java.nio.file.Paths

class RootFsPathUtilsTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun parsePaxHeaders_extractsLongPathAndLinkpath() {
        val pathRec = "path=usr/lib/python3.12/site-packages/very_long_directory_name/module.py\n"
        val linkRec = "linkpath=/usr/bin/python3.12\n"
        val paxPayload = "${pathRec.length + 3} $pathRec${linkRec.length + 3} $linkRec"
        val parsed = RootFsPathUtils.parsePaxHeaders(paxPayload.toByteArray(Charsets.UTF_8))
        assertEquals("usr/lib/python3.12/site-packages/very_long_directory_name/module.py", parsed["path"])
        assertEquals("/usr/bin/python3.12", parsed["linkpath"])
    }

    @Test
    fun isSafeRelativeTarPath_rejectsTraversalAllowsNormal() {
        assertTrue(RootFsPathUtils.isSafeRelativeTarPath("bin/sh"))
        assertTrue(RootFsPathUtils.isSafeRelativeTarPath("usr/lib/apt/methods/http"))
        assertFalse(RootFsPathUtils.isSafeRelativeTarPath(""))
        assertFalse(RootFsPathUtils.isSafeRelativeTarPath("../etc/passwd"))
        assertFalse(RootFsPathUtils.isSafeRelativeTarPath("bin/../../evil"))
    }

    @Test
    fun hasValidRootFsShell_detectsDanglingAlpineAbsoluteSymlink() {
        val alpineRoot = tempFolder.newFolder("alpine_rootfs")
        val binDir = File(alpineRoot, "bin").apply { mkdirs() }
        // Simulate Alpine minirootfs where /bin/sh -> /bin/busybox (dangling on host!)
        val shLink = File(binDir, "sh").toPath()
        Files.createSymbolicLink(shLink, Paths.get("/bin/busybox"))

        assertFalse("Java File.exists() returns false on dangling absolute symlink", File(alpineRoot, "bin/sh").exists())
        assertTrue("entryExistsOrSymlink must detect dangling guest symlink", RootFsPathUtils.entryExistsOrSymlink(File(alpineRoot, "bin/sh")))
        assertTrue("hasValidRootFsShell must detect Alpine symlinked shell", RootFsPathUtils.hasValidRootFsShell(alpineRoot))
    }

    @Test
    fun hasValidRootFsShell_detectsUbuntuMergedUsrBash() {
        val ubuntuRoot = tempFolder.newFolder("ubuntu_rootfs")
        val usrBin = File(ubuntuRoot, "usr/bin").apply { mkdirs() }
        File(usrBin, "bash").writeText("#!/bin/sh\n")
        Files.createSymbolicLink(File(ubuntuRoot, "bin").toPath(), Paths.get("usr/bin"))

        assertTrue(RootFsPathUtils.hasValidRootFsShell(ubuntuRoot))
    }

    @Test
    fun ensurePRootPackageManagerConfig_writesAptSandboxAndReplacesBrokenResolvSymlink() {
        val ubuntuRoot = tempFolder.newFolder("ubuntu_apt_rootfs")
        val etc = File(ubuntuRoot, "etc").apply { mkdirs() }
        File(etc, "apt").mkdirs()
        // Simulate broken systemd-resolved symlink in Ubuntu 24.04 tarball
        Files.createSymbolicLink(
            File(etc, "resolv.conf").toPath(),
            Paths.get("/run/systemd/resolve/stub-resolv.conf")
        )

        RootFsPathUtils.ensurePRootPackageManagerConfig(ubuntuRoot, "apt")

        val resolv = File(etc, "resolv.conf")
        assertTrue(resolv.isFile)
        assertTrue(resolv.readText().contains("nameserver 1.1.1.1"))

        val prootAptConf = File(etc, "apt/apt.conf.d/99linuxdesk-proot")
        assertTrue(prootAptConf.exists())
        assertTrue(prootAptConf.readText().contains("APT::Sandbox::User \"root\""))
        assertTrue(File(ubuntuRoot, "var/lib/apt/lists/partial").isDirectory)
        assertTrue(File(ubuntuRoot, "var/cache/apt/archives/partial").isDirectory)
    }

    @Test
    fun ensurePRootPackageManagerConfig_writesAlpineRepositoriesIfMissing() {
        val alpineRoot = tempFolder.newFolder("alpine_apk_rootfs")
        File(alpineRoot, "etc/apk").mkdirs()

        RootFsPathUtils.ensurePRootPackageManagerConfig(alpineRoot, "apk")

        val repos = File(alpineRoot, "etc/apk/repositories")
        assertTrue(repos.exists())
        assertTrue(repos.readText().contains("dl-cdn.alpinelinux.org/alpine/v3.25/main"))
    }

    @Test
    fun parseImageReference_handlesDockerHubShortAndFullRefs() {
        val alpine = com.example.linux.runtime.OciRegistryPuller.parseImageReference("alpine:edge")
        assertEquals("registry-1.docker.io", alpine.registryHost)
        assertEquals("library/alpine", alpine.repository)
        assertEquals("edge", alpine.tag)

        val suse = com.example.linux.runtime.OciRegistryPuller.parseImageReference("opensuse/tumbleweed")
        assertEquals("registry-1.docker.io", suse.registryHost)
        assertEquals("opensuse/tumbleweed", suse.repository)
        assertEquals("latest", suse.tag)

        val ghcr = com.example.linux.runtime.OciRegistryPuller.parseImageReference("ghcr.io/void-linux/void-glibc:2025")
        assertEquals("ghcr.io", ghcr.registryHost)
        assertEquals("void-linux/void-glibc", ghcr.repository)
        assertEquals("2025", ghcr.tag)
    }

    @Test
    fun detectPackageManager_identifiesCustomDistros() {
        val suseRoot = tempFolder.newFolder("opensuse_root")
        File(suseRoot, "etc/zypp").mkdirs()
        assertEquals("zypper", RootFsPathUtils.detectPackageManager(suseRoot))

        val voidRoot = tempFolder.newFolder("void_root")
        File(voidRoot, "etc/xbps.d").mkdirs()
        assertEquals("xbps", RootFsPathUtils.detectPackageManager(voidRoot))

        val rockyRoot = tempFolder.newFolder("rocky_root")
        File(rockyRoot, "etc/dnf").mkdirs()
        assertEquals("dnf", RootFsPathUtils.detectPackageManager(rockyRoot))
    }

    @Test
    fun ensurePRootPackageManagerConfig_installsSudoAndSmartAptWrappersAndPreservesValidResolv() {
        val ubuntuRoot = tempFolder.newFolder("ubuntu_wrappers_rootfs")
        File(ubuntuRoot, "etc/apt").mkdirs()
        val usrBin = File(ubuntuRoot, "usr/bin").apply { mkdirs() }
        File(usrBin, "apt").writeText("#!/bin/sh\n")
        File(usrBin, "apt-get").writeText("#!/bin/sh\n")
        val customResolv = File(ubuntuRoot, "etc/resolv.conf")
        customResolv.writeText("nameserver 10.0.0.53\nnameserver 1.1.1.1\n")

        RootFsPathUtils.ensurePRootPackageManagerConfig(ubuntuRoot, "apt")

        // Real host-synced resolv.conf must be preserved
        assertTrue(customResolv.readText().contains("nameserver 10.0.0.53"))

        // Universal PRoot sudo shim installed & executable
        val sudoShim = File(ubuntuRoot, "usr/local/bin/sudo")
        assertTrue(sudoShim.isFile)
        assertTrue(sudoShim.canExecute())
        assertTrue(sudoShim.readText().contains("exec \"\$@\""))

        // Smart apt & apt-get wrappers installed & executable with auto-update + non-TTY -y
        val aptWrapper = File(ubuntuRoot, "usr/local/bin/apt")
        val aptGetWrapper = File(ubuntuRoot, "usr/local/bin/apt-get")
        assertTrue(aptWrapper.isFile && aptWrapper.canExecute())
        assertTrue(aptGetWrapper.isFile && aptGetWrapper.canExecute())
        assertTrue(aptWrapper.readText().contains("/usr/bin/apt-get update"))
        assertTrue(aptWrapper.readText().contains("Apt::Cmd::Disable-Script-Warning=true"))

        // dpkg force-unsafe-io & policy-rc.d
        assertTrue(File(ubuntuRoot, "etc/dpkg/dpkg.cfg.d/99linuxdesk-proot").readText().contains("force-unsafe-io"))
        val policyRcD = File(ubuntuRoot, "usr/sbin/policy-rc.d")
        assertTrue(policyRcD.isFile && policyRcD.canExecute())
        assertTrue(policyRcD.readText().contains("exit 101"))
    }
}
