package com.example

import com.example.linux.runtime.DistroCatalogParser
import com.example.linux.runtime.ProotBackend
import com.example.linux.runtime.ProotFeatureFlags
import com.example.linux.runtime.RuntimeLaunchRequest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ProotBackendTest {

    @get:Rule
    val tempFolder = TemporaryFolder()

    @Test
    fun prootBackend_isolatesHostLdLibraryPathFromGuestAndGeneratesSyntheticProc() {
        val rootfs = tempFolder.newFolder("alpine_rootfs").apply {
            File(this, "usr/bin").mkdirs()
            File(this, "usr/bin/env").writeText("#!/bin/sh\n")
        }
        val tmpDir = tempFolder.newFolder("proot_tmp")
        val shmDir = tempFolder.newFolder("proot_shm")
        val procDir = tempFolder.newFolder("proot_proc")
        val nativeLibDir = "/data/app/com.linuxdesk.app/lib/arm64"

        val backend = ProotBackend()
        val spec = backend.buildCommand(
            RuntimeLaunchRequest(
                rootfsDir = rootfs,
                nativeLibraryDir = nativeLibDir,
                prootBinaryPath = "$nativeLibDir/libproot.so",
                prootLoaderPath = "$nativeLibDir/libproot-loader.so",
                prootTmpDir = tmpDir,
                devShmDir = shmDir,
                syntheticProcDir = procDir,
                guestShell = "/bin/ash",
                customGuestEnv = mapOf(
                    "FOO" to "bar",
                    "LD_LIBRARY_PATH" to "/should/never/leak",
                    "LD_PRELOAD" to "/should/never/leak.so"
                ),
                isInteractivePty = true,
                noSeccomp = true,
                featureFlags = ProotFeatureFlags(
                    supportsKillOnExit = true,
                    supportsSysvIpc = true,
                    supportsAshmemMemfd = true
                )
            )
        )

        // 1. Host ProcessBuilder env has required PRoot host variables
        assertEquals(nativeLibDir, spec.hostEnvironment["LD_LIBRARY_PATH"])
        assertEquals(tmpDir.absolutePath, spec.hostEnvironment["PROOT_TMP_DIR"])
        assertEquals("$nativeLibDir/libproot-loader.so", spec.hostEnvironment["PROOT_LOADER"])
        assertEquals("1", spec.hostEnvironment["PROOT_NO_SECCOMP"])

        // 2. PRoot flags & synthetic /proc binds present
        assertTrue(spec.arguments.contains("--link2symlink"))
        assertTrue(spec.arguments.contains("--kill-on-exit"))
        assertTrue(spec.arguments.contains("--sysvipc"))
        assertTrue(spec.arguments.contains("--ashmem-memfd"))
        assertTrue(spec.arguments.contains("-0"))
        assertTrue(spec.arguments.any { it.endsWith(":/proc/stat") })
        assertTrue(spec.arguments.any { it.endsWith(":/proc/loadavg") })
        assertTrue(spec.arguments.any { it.endsWith(":/proc/uptime") })
        assertTrue(spec.arguments.any { it.endsWith(":/proc/version") })
        assertTrue(spec.arguments.any { it.endsWith(":/proc/vmstat") })
        assertTrue(File(procDir, "stat").isFile)
        assertTrue(File(procDir, "loadavg").isFile)
        assertTrue(File(procDir, "uptime").isFile)
        assertTrue(File(procDir, "version").isFile)
        assertTrue(File(procDir, "vmstat").isFile)

        // 3. Guest env strictly isolated via `/usr/bin/env -i` — LD_LIBRARY_PATH & LD_PRELOAD MUST NOT leak
        val envIdx = spec.arguments.indexOf("/usr/bin/env")
        assertTrue("Expected /usr/bin/env in arguments", envIdx >= 0)
        assertEquals("-i", spec.arguments[envIdx + 1])
        val guestArgs = spec.arguments.subList(envIdx + 2, spec.arguments.size)
        assertFalse("Host LD_LIBRARY_PATH must never leak into guest", guestArgs.any { it.startsWith("LD_LIBRARY_PATH=") })
        assertFalse("Host LD_PRELOAD must never leak into guest", guestArgs.any { it.startsWith("LD_PRELOAD=") })
        assertTrue(guestArgs.contains("FOO=bar"))
        assertTrue(guestArgs.contains("LANG=C.UTF-8"))
        assertTrue(guestArgs.contains("/bin/ash"))
        assertTrue(guestArgs.contains("-l"))
    }

    @Test
    fun prootBackend_respectsNoSeccompFalseToggle() {
        val rootfs = tempFolder.newFolder("rootfs_seccomp")
        val spec = ProotBackend().buildCommand(
            RuntimeLaunchRequest(
                rootfsDir = rootfs,
                nativeLibraryDir = "/lib/arm64",
                prootBinaryPath = "/lib/arm64/libproot.so",
                prootTmpDir = tempFolder.newFolder("tmp"),
                devShmDir = tempFolder.newFolder("shm"),
                syntheticProcDir = tempFolder.newFolder("proc"),
                noSeccomp = false
            )
        )
        assertFalse(spec.hostEnvironment.containsKey("PROOT_NO_SECCOMP"))
    }

    @Test
    fun distroCatalogParser_rejectsHttpUrlsAndVerifiesSha256Files() {
        val insecureJson = """
            {
              "schemaVersion": 1,
              "distros": [
                {
                  "id": "bad-http",
                  "name": "Insecure",
                  "version": "1.0",
                  "url": "http://example.com/rootfs.tar.gz"
                }
              ]
            }
        """.trimIndent()
        assertTrue(DistroCatalogParser.parseJson(insecureJson).isFailure)

        val shaSums = """
            aaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaaa  other.tar.gz
            bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb *alpine-minirootfs-3.21.3-aarch64.tar.gz
        """.trimIndent()
        val parsedSha = DistroCatalogParser.extractSha256FromChecksumFile(
            shaSums,
            "alpine-minirootfs-3.21.3-aarch64.tar.gz"
        )
        assertEquals("bbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbbb", parsedSha)

        val sampleFile = tempFolder.newFile("sample.bin").apply { writeText("linuxdesk-sha256-test") }
        val actualSha = DistroCatalogParser.computeSha256(sampleFile)
        assertEquals(64, actualSha.length)
        assertTrue(DistroCatalogParser.verifySha256(sampleFile, actualSha))
        assertFalse(DistroCatalogParser.verifySha256(sampleFile, "0".repeat(64)))

        // Validate bundled assets/distros.json directly
        val bundledFile = File("src/main/assets/distros.json").takeIf { it.exists() }
            ?: File("app/src/main/assets/distros.json")
        if (bundledFile.exists()) {
            val catalog = DistroCatalogParser.parseJson(bundledFile.readText()).getOrThrow()
            assertTrue("Expected at least 6 distros in bundled catalog", catalog.distros.size >= 6)
            val ubuntuLatest = catalog.distros.firstOrNull { it.id == "ubuntu-26.04" }
            val alpineLatest = catalog.distros.firstOrNull { it.id == "alpine-3.25" }
            assertNotNull(ubuntuLatest)
            assertNotNull(alpineLatest)
            assertTrue(ubuntuLatest!!.isDefault)
            assertTrue(catalog.distros.all { DistroCatalogParser.isValidHttpsUrl(it.url) })
            assertTrue(catalog.distros.all { it.x86_64Url.isBlank() || DistroCatalogParser.isValidHttpsUrl(it.x86_64Url) })
        }
    }
}
