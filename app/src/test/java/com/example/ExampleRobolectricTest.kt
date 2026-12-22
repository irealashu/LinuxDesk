package com.example

import android.content.Context
import android.graphics.Color
import androidx.compose.ui.geometry.Offset
import androidx.test.core.app.ApplicationProvider
import com.example.ui.apps.PaintDrawElement
import com.example.ui.apps.PaintExportEngine
import com.example.ui.apps.PaintTool
import com.example.ui.apps.decodeLocalImageBitmap
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class ExampleRobolectricTest {

  @Test
  fun `read string from context`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val appName = context.getString(R.string.app_name)
    assertEquals("LinuxDesk", appName)
  }

  @Test
  fun `paint export writes non-empty png and image viewer decodes it`() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val elements = listOf(
      PaintDrawElement(
        tool = PaintTool.BRUSH,
        colorArgb = Color.RED,
        strokeWidthPx = 14f,
        points = listOf(Offset(40f, 40f), Offset(280f, 200f))
      ),
      PaintDrawElement(
        tool = PaintTool.BRUSH,
        colorArgb = Color.BLUE,
        strokeWidthPx = 18f,
        points = listOf(Offset(120f, 120f))
      )
    )
    val bmp = PaintExportEngine.renderToBitmap(
      elements = elements,
      backdropColorArgb = Color.WHITE,
      showGrid = false,
      sourceWidthPx = 400,
      sourceHeightPx = 360
    )
    val outFile = File(context.cacheDir, "test_paint_export.png")
    try {
      val saved = PaintExportEngine.writePngFile(bmp, outFile).getOrThrow()
      assertTrue(saved.exists() && saved.length() > 100L)

      val decoded = decodeLocalImageBitmap(saved)
      assertNotNull(decoded)
      val (decodedBmp, dims) = decoded!!
      assertEquals(400 to 360, dims)
      assertEquals(Color.WHITE, decodedBmp.getPixel(5, 5))
      assertEquals(Color.RED, decodedBmp.getPixel(40, 40))
      assertEquals(Color.BLUE, decodedBmp.getPixel(120, 120))
      decodedBmp.recycle()
    } finally {
      bmp.recycle()
      outFile.delete()
    }
  }
}
