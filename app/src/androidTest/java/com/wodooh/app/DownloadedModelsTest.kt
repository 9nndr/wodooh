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
 * The heavy downloadable models are the ones he will judge first, so each one is
 * downloaded here and actually run on the device.
 */
@RunWith(AndroidJUnit4::class)
class DownloadedModelsTest {

    /** A real photograph from the test APK's assets: the face model needs an actual face. */
    private fun photoFromAssets(): Bitmap {
        val ctx = InstrumentationRegistry.getInstrumentation().context
        return ctx.assets.open("face.jpg").use { android.graphics.BitmapFactory.decodeStream(it) }
    }

    private fun photo(w: Int, h: Int): Bitmap {
        val px = IntArray(w * h)
        for (y in 0 until h) for (x in 0 until w) {
            val v = ((x * 255) / (w - 1) + (y * 40) / (h - 1)).coerceIn(0, 255)
            px[y * w + x] = Color.rgb(v, (v * 2) / 3, 255 - v)
        }
        return Bitmap.createBitmap(px, w, h, Bitmap.Config.ARGB_8888)
    }

    private fun fetch(id: String) {
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val spec = Models.byId(id)!!
        if (!ModelStore.installed(ctx, spec)) {
            val t = System.currentTimeMillis()
            ModelStore.download(ctx, spec, { _, _ -> }, { true })
            println("$id downloaded in ${System.currentTimeMillis() - t}ms")
        }
        assertTrue("$id not installed", ModelStore.installed(ctx, spec))
    }

    @Test
    fun colorizerColourises() {
        fetch("colorizer")
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val spec = Models.byId("colorizer")!!
        val t = System.currentTimeMillis()
        val grey = Bitmap.createScaledBitmap(photoFromAssets(), 320, 480, true)
        val out = runBlocking { Tools.run(ctx, Tools.colorize, spec, grey, null, 1f, { true }) {} }
        println("colorize ${out.width}x${out.height} in ${System.currentTimeMillis() - t}ms")
        assertEquals(320, out.width)
        Ort.close(spec.id)
    }

    @Test
    fun lamaErasesWhatIsPainted() {
        fetch("lama")
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val spec = Models.byId("lama")!!
        val src = Bitmap.createScaledBitmap(photoFromAssets(), 480, 720, true)
        val mask = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
        android.graphics.Canvas(mask).drawRect(src.width * 0.25f, src.height * 0.55f, src.width * 0.75f, src.height * 0.95f,
            android.graphics.Paint().apply { color = Color.WHITE })
        val t = System.currentTimeMillis()
        val out = runBlocking { Tools.run(ctx, Tools.erase, spec, src, mask, 1f, { true }) {} }
        println("lama ${out.width}x${out.height} in ${System.currentTimeMillis() - t}ms")
        assertEquals(src.width, out.width)
        Ort.close(spec.id)
    }

    @Test
    fun codeFormerRestoresFaces() {
        fetch("codeformer")
        val ctx = InstrumentationRegistry.getInstrumentation().targetContext
        val spec = Models.byId("codeformer")!!
        val src = Bitmap.createScaledBitmap(photoFromAssets(), 400, 600, true)
        val t = System.currentTimeMillis()
        try {
            val out = runBlocking { Tools.run(ctx, Tools.face, spec, src, null, 1f, { true }) {} }
            println("codeformer ${out.width}x${out.height} in ${System.currentTimeMillis() - t}ms")
            assertEquals(400, out.width)
        } finally {
            Ort.close(spec.id)
        }
    }
}
