package com.wodooh.app

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wodooh.app.engine.Enhance
import com.wodooh.app.engine.EnhanceMode
import com.wodooh.app.engine.Strength
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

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

    @Test
    fun aiModeUpscalesFourTimes() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val src = testBitmap(96, 72)
        val started = System.currentTimeMillis()
        val out = Enhance.run(ctx, src, EnhanceMode.AI, Strength.NORMAL)
        val ms = System.currentTimeMillis() - started
        assertEquals(96 * 4, out.width)
        assertEquals(72 * 4, out.height)
        val px = IntArray(out.width * out.height)
        out.getPixels(px, 0, out.width, 0, 0, out.width, out.height)
        assertTrue("output is blank", px.any { it != px[0] })
        println("AI out ${out.width}x${out.height} in ${ms}ms")
    }

    @Test
    fun fastModeKeepsSize() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val src = testBitmap(240, 160)
        val out = Enhance.run(ctx, src, EnhanceMode.FAST, Strength.NORMAL)
        assertEquals(240, out.width)
        assertEquals(160, out.height)
    }
}
