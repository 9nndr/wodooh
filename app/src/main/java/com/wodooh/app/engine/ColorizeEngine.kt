package com.wodooh.app.engine

import ai.onnxruntime.OnnxTensor
import android.content.Context
import android.graphics.Bitmap
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * siggraph17 colouriser: the model only sees the lightness channel and predicts the two
 * colour channels (a, b). Those are upscaled and recombined with the original lightness,
 * so detail is untouched and only colour is added.
 */
object ColorizeEngine {

    fun run(
        context: Context,
        spec: ModelSpec,
        src: Bitmap,
        isActive: () -> Boolean = { true },
        onProgress: (Int) -> Unit = {}
    ): Bitmap {
        val session = Ort.session(context, spec)
        val env = Ort.environment()
        val w = src.width
        val h = src.height
        val px = IntArray(w * h)
        src.getPixels(px, 0, w, 0, 0, w, h)

        val workSide = 384
        val s = min(1f, workSide.toFloat() / max(w, h))
        val ww = max(32, (w * s).roundToInt())
        val wh = max(32, (h * s).roundToInt())

        // lightness of every pixel, 0..100
        val luma = FloatArray(w * h)
        for (i in 0 until w * h) {
            val p = px[i]
            val r = (p shr 16) and 0xFF
            val g = (p shr 8) and 0xFF
            val b = p and 0xFF
            luma[i] = (0.299f * r + 0.587f * g + 0.114f * b) / 255f * 100f
        }

        val small = FloatArray(ww * wh)
        for (y in 0 until wh) {
            val sy = (y * h / wh).coerceIn(0, h - 1)
            for (x in 0 until ww) {
                val sx = (x * w / ww).coerceIn(0, w - 1)
                small[y * ww + x] = luma[sy * w + sx]
            }
        }

        val buf = ByteBuffer.allocateDirect(ww * wh * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        for (i in 0 until ww * wh) buf.put(small[i] / 50f - 1f)
        buf.rewind()
        onProgress(20)

        val tensor = OnnxTensor.createTensor(env, buf, longArrayOf(1, 1, wh.toLong(), ww.toLong()))
        val result = try {
            session.run(mapOf("input" to tensor))
        } finally {
            tensor.close()
        }
        val ab: FloatArray
        result.use { res ->
            val t = res.get(0) as OnnxTensor
            val fb = t.floatBuffer
            fb.rewind()
            ab = FloatArray(fb.remaining())
            fb.get(ab)
        }
        onProgress(60)

        val plane = ww * wh
        // ab comes out in units of ab/110 and runs hot; damp it and clamp to a natural range
        fun abAt(i: Int, offset: Int): Float = (ab[offset + i] * 35f).coerceIn(-70f, 70f)

        // upscale the two channels by packing them into a bitmap and scaling it
        val packed = IntArray(plane)
        for (i in 0 until plane) {
            val a = (abAt(i, 0) + 128f).roundToInt().coerceIn(0, 255)
            val b = (abAt(i, plane) + 128f).roundToInt().coerceIn(0, 255)
            packed[i] = (0xFF shl 24) or (a shl 16) or (b shl 8)
        }
        val packedBmp = Bitmap.createBitmap(packed, ww, wh, Bitmap.Config.ARGB_8888)
        val big = Bitmap.createScaledBitmap(packedBmp, w, h, true)
        val bigPx = IntArray(w * h)
        big.getPixels(bigPx, 0, w, 0, 0, w, h)
        onProgress(75)

        val out = IntArray(w * h)
        for (i in 0 until w * h) {
            val a = ((bigPx[i] shr 16) and 0xFF) - 128f
            val b = ((bigPx[i] shr 8) and 0xFF) - 128f
            out[i] = (px[i] and 0xFF000000.toInt()) or labToRgb(luma[i], a, b)
        }
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        bmp.setPixels(out, 0, w, 0, 0, w, h)
        packedBmp.recycle()
        big.recycle()
        onProgress(100)
        return bmp
    }

    private fun labToRgb(l: Float, a: Float, b: Float): Int {
        val fy = (l + 16f) / 116f
        val fx = fy + a / 500f
        val fz = fy - b / 200f
        fun inv(t: Float): Float {
            val t3 = t * t * t
            return if (t3 > 0.008856f) t3 else (t - 16f / 116f) / 7.787f
        }
        val x = 0.95047f * inv(fx)
        val y = 1.00000f * inv(fy)
        val z = 1.08883f * inv(fz)
        var r = x * 3.2406f + y * -1.5372f + z * -0.4986f
        var g = x * -0.9689f + y * 1.8758f + z * 0.0415f
        var bl = x * 0.0557f + y * -0.2040f + z * 1.0570f
        fun gamma(c: Float): Float {
            val v = if (c <= 0.0031308f) 12.92f * c else 1.055f * c.coerceAtLeast(0f).pow(1f / 2.4f) - 0.055f
            return (v * 255f).roundToInt().coerceIn(0, 255).toFloat()
        }
        r = gamma(r); g = gamma(g); bl = gamma(bl)
        return (r.toInt() shl 16) or (g.toInt() shl 8) or bl.toInt()
    }
}
