package com.wodooh.app

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wodooh.app.engine.Models
import com.wodooh.app.engine.Tools
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlinx.coroutines.runBlocking

@RunWith(AndroidJUnit4::class)
class EngineTest {

    private fun testBitmap(w: Int, h: Int): Bitmap {
        val px = IntArray(w * h)
        for (y in 0 until h) {
            for (x in 0 until w) {
                val v = ((x * 255) / (w - 1) + (y * 60) / (h - 1)).coerceIn(0, 255)
                px[y * w + x] = Color.rgb(v, (v * 3) / 4, 255 - v)
            }
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun runTool(toolId: String, w: Int, h: Int): Bitmap {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val tool = Tools.byId(toolId)
        val started = System.currentTimeMillis()
        val out = runBlocking { Tools.run(ctx, tool, tool.model, testBitmap(w, h), null, 1f, { true }) {} }
        println("$toolId -> ${out.width}x${out.height} in ${System.currentTimeMillis() - started}ms")
        return out
    }

    @Test
    fun realEsrganModelRuns() {
        val out = runTool("enhance", 96, 72)
        assertEquals(96 * 4, out.width)
        assertEquals(72 * 4, out.height)
        val px = IntArray(out.width * out.height)
        out.getPixels(px, 0, out.width, 0, 0, out.width, out.height)
        assertTrue("output is blank", px.any { it != px[0] })
    }

    @Test
    fun upscaleKeepsModelOutput() {
        val out = runTool("upscale", 64, 48)
        assertEquals(256, out.width)
        assertEquals(192, out.height)
    }

    @Test
    fun colourToolRuns() {
        val out = runTool("colour", 240, 160)
        assertEquals(240, out.width)
    }

    @Test
    fun contrastToolRuns() {
        val out = runTool("contrast", 240, 160)
        assertEquals(240, out.width)
    }

    @Test
    fun dehazeToolRuns() {
        val out = runTool("dehaze", 240, 160)
        assertEquals(240, out.width)
        val px = IntArray(out.width * out.height)
        out.getPixels(px, 0, out.width, 0, 0, out.width, out.height)
        assertTrue(px.any { it != px[0] })
    }

    @Test
    fun chainedUpscaleReachesSixteen() {
        val out = runTool("upscale16", 96, 72)
        assertEquals(96 * 16, out.width)
        assertEquals(72 * 16, out.height)
    }

    @Test
    fun cinematicLookRuns() {
        val out = runTool("cinematic", 240, 160)
        assertEquals(240, out.width)
    }

    @Test
    fun bundledModelIsRegistered() {
        assertEquals("realesr-general", Models.realEsrGeneral.id)
        assertTrue(Models.all.size >= 7)
    }
}
