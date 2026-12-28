package com.wodooh.app

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.wodooh.app.engine.ModelStore
import com.wodooh.app.engine.Models
import com.wodooh.app.engine.Ort
import com.wodooh.app.engine.Tools
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import kotlinx.coroutines.runBlocking

/**
 * The downloaded models are half the app, so the download path is tested for real:
 * fetch SCUNet from the network, load it (it has an external weights file), and denoise.
 */
@RunWith(AndroidJUnit4::class)
class DownloadTest {

    @Test
    fun downloadsScunetAndRunsIt() {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val spec = Models.scunet
        var lastPercent = -1
        val started = System.currentTimeMillis()
        ModelStore.download(ctx, spec, { done, total ->
            lastPercent = ((done * 100) / total.coerceAtLeast(1)).toInt()
        }, { true })
        val downloadMs = System.currentTimeMillis() - started
        println("SCUNet downloaded in ${downloadMs}ms, progress reached $lastPercent%")
        assertTrue("model not marked installed", ModelStore.installed(ctx, spec))
        assertEquals(100, lastPercent)

        val px = IntArray(128 * 128)
        for (y in 0 until 128) for (x in 0 until 128) {
            val v = ((x * 2 + y) % 255)
            px[y * 128 + x] = Color.rgb(v, (v * 3) / 4, 255 - v)
        }
        val src = Bitmap.createBitmap(px, 128, 128, Bitmap.Config.ARGB_8888)
        val t = System.currentTimeMillis()
        val out = runBlocking { Tools.run(ctx, Tools.denoise, spec, src, null, 1f, { true }) {} }
        println("SCUNet denoise ${out.width}x${out.height} in ${System.currentTimeMillis() - t}ms")
        assertEquals(128, out.width)
        assertEquals(128, out.height)
        val op = IntArray(out.width * out.height)
        out.getPixels(op, 0, out.width, 0, 0, out.width, out.height)
        assertTrue("denoised output is blank", op.any { it != op[0] })
        Ort.close(spec.id)
    }
}
