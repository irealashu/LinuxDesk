package com.example

import com.example.domain.model.LinuxDistro
import com.example.linux.nativebridge.TerminalStreamBuffer
import com.example.linux.parseAnsiToAnnotatedString
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class TerminalStreamBufferTest {

    @Test
    fun streamBufferPreservesAnsiColorsAndHandlesCarriageReturnProgress() {
        val buf = TerminalStreamBuffer()
        buf.feed("\u001B[1;32mroot@alpine\u001B[0m# apk update\r\n")
        buf.feed("Downloading 20%\rDownloading 100%\n")
        val lines = buf.snapshotLines()
        assertEquals(2, lines.size)
        assertTrue(lines[0].contains("\u001B[1;32mroot@alpine\u001B[0m# apk update"))
        assertEquals("Downloading 100%", lines[1])
    }

    @Test
    fun streamBufferStripsOscTitlesAndHandlesClearScreen() {
        val buf = TerminalStreamBuffer()
        buf.feed("\u001B]0;root@ubuntu: /root\u0007hello\nworld\n")
        assertEquals(listOf("hello", "world"), buf.snapshotLines())

        buf.feed("\u001B[2Jfresh\n")
        assertEquals(listOf("fresh"), buf.snapshotLines())
    }

    @Test
    fun streamBufferMaintainsStableMonotonicLineIdsAcrossScrollbackTrim() {
        val buf = TerminalStreamBuffer(maxLines = 3)
        buf.feed("one\ntwo\nthree\n")
        val firstSnap = buf.snapshotNumberedLines()
        assertEquals(3, firstSnap.size)
        val idTwo = firstSnap[1].id
        val idThree = firstSnap[2].id

        buf.feed("four\n")
        val secondSnap = buf.snapshotNumberedLines()
        assertEquals(listOf("two", "three", "four"), secondSnap.map { it.text })
        assertEquals(idTwo, secondSnap[0].id)
        assertEquals(idThree, secondSnap[1].id)
        assertTrue(secondSnap[2].id > idThree)
    }

    @Test
    fun ansiParserFastPathAndCacheProduceConsistentResults() {
        val plain = parseAnsiToAnnotatedString("plain linux output")
        assertEquals("plain linux output", plain.text)

        val coloredRaw = "\u001B[1;32mOK\u001B[0m ready"
        val first = parseAnsiToAnnotatedString(coloredRaw)
        val cached = parseAnsiToAnnotatedString(coloredRaw)
        assertEquals("OK ready", first.text)
        assertEquals(first, cached)
    }

    @Test
    fun distroAliasesAndLatestDistinctArchitectureUrlsResolveCleanly() {
        assertEquals(LinuxDistro.ALPINE_3_20, LinuxDistro.fromAlias("alpine"))
        assertEquals(LinuxDistro.UBUNTU_24_04, LinuxDistro.fromAlias("ubuntu"))
        assertEquals(LinuxDistro.UBUNTU_24_04, LinuxDistro.fromAlias("resolute"))
        assertEquals(LinuxDistro.DEBIAN_12, LinuxDistro.fromAlias("debian"))
        assertEquals(LinuxDistro.DEBIAN_12, LinuxDistro.fromAlias("trixie"))
        assertEquals(LinuxDistro.KALI_ROLLING, LinuxDistro.fromAlias("kali"))
        assertEquals(LinuxDistro.FEDORA_41, LinuxDistro.fromAlias("fedora"))

        assertTrue(LinuxDistro.UBUNTU_24_04.rootfsDownloadUrl.contains("26.04.1"))
        assertTrue(LinuxDistro.ALPINE_3_20.rootfsDownloadUrl.contains("3.25.0"))
        assertTrue(LinuxDistro.DEBIAN_12.rootfsDownloadUrl.contains("trixie"))
        assertTrue(LinuxDistro.FEDORA_41.rootfsDownloadUrl.contains("/44/"))

        LinuxDistro.entries.forEach { distro ->
            assertNotEquals(
                "rootfsDownloadUrl and x86_64RootfsDownloadUrl must differ for ${distro.id}",
                distro.rootfsDownloadUrl,
                distro.x86_64RootfsDownloadUrl
            )
        }
    }
}
