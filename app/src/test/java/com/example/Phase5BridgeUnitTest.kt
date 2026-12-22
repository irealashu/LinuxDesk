package com.example

import android.view.KeyEvent
import com.example.linux.display.RfbDisplayClient
import com.example.linux.display.RfbKeySymMapper
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class Phase5BridgeUnitTest {

    @Test
    fun vncBitReversalMatchesRfc6143() {
        assertEquals(0x80.toByte(), RfbDisplayClient.reverseBits(0x01.toByte()))
        assertEquals(0x4D.toByte(), RfbDisplayClient.reverseBits(0xB2.toByte()))
    }

    @Test
    fun vncDesChallengeResponseProduces16ByteCiphertext() {
        val challenge = ByteArray(16) { it.toByte() }
        val response = RfbDisplayClient.encryptVncChallenge(challenge, "ubuntu24")
        assertNotNull(response)
        assertEquals(16, response.size)
        assertTrue(!response.contentEquals(challenge))
    }

    @Test
    fun rfbKeySymMappingHandlesControlAndAsciiKeys() {
        assertEquals(RfbKeySymMapper.KEYSYM_RETURN, RfbKeySymMapper.mapAndroidKeyCode(KeyEvent.KEYCODE_ENTER))
        assertEquals(RfbKeySymMapper.KEYSYM_ESCAPE, RfbKeySymMapper.mapAndroidKeyCode(KeyEvent.KEYCODE_ESCAPE))
        assertEquals(RfbKeySymMapper.KEYSYM_F4, RfbKeySymMapper.mapAndroidKeyCode(KeyEvent.KEYCODE_F4))
        assertEquals('A'.code, RfbKeySymMapper.mapAndroidKeyCode(KeyEvent.KEYCODE_A, 'A'.code))
    }

    @Test
    fun aspectFitRectPreservesFramebufferAspectRatio() {
        val rect = RfbDisplayClient.computeAspectFitRect(viewW = 1000, viewH = 1000, fbW = 1280, fbH = 720)
        assertEquals(0, rect.left)
        assertEquals(1000, rect.right)
        assertEquals(562, rect.height())
        assertEquals(219, rect.top)
    }
}
