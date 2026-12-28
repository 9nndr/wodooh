package com.wodooh.app.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtSession
import android.graphics.Bitmap
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Runs a fully convolutional ONNX model over a photo in overlapping tiles, so a phone
 * never holds a whole float tensor at once. Handles the 4x upscalers and the 1x
 * denoisers with the same code.
 */
object Tiled {

    fun run(
        session: OrtSession,
        inputName: String,
        src: Bitmap,
        scale: Int,
        tile: Int,
        cut: Int,
        maxWorkSide: Int,
        isActive: () -> Boolean = { true },
        onProgress: (Int) -> Unit = {}
    ): Bitmap {
        val longSide = maxOf(src.width, src.height)
        val work: Bitmap = if (longSide > maxWorkSide) {
            val s = maxWorkSide.toFloat() / longSide
            Bitmap.createScaledBitmap(src, (src.width * s).toInt().coerceAtLeast(1), (src.height * s).toInt().coerceAtLeast(1), true)
        } else src

        val w = work.width
        val h = work.height
        val pw = maxOf(w, tile)
        val ph = maxOf(h, tile)

        val wp = IntArray(w * h)
        work.getPixels(wp, 0, w, 0, 0, w, h)
        val padded = IntArray(pw * ph)
        for (y in 0 until ph) {
            val sy = if (y < h) y else h - 1
            val srcRow = sy * w
            val dstRow = y * pw
            for (x in 0 until pw) {
                val sx = if (x < w) x else w - 1
                padded[dstRow + x] = wp[srcRow + sx]
            }
        }
        if (work !== src) work.recycle()

        val outSide = tile * scale
        val outPixels = outSide * outSide
        val out = Bitmap.createBitmap(pw * scale, ph * scale, Bitmap.Config.ARGB_8888)

        val inBuf: FloatBuffer = ByteBuffer.allocateDirect(3 * tile * tile * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val outArr = FloatArray(3 * outPixels)
        val env = Ort.environment()

        val step = tile - 2 * cut
        fun starts(total: Int): IntArray {
            if (total <= tile) return intArrayOf(0)
            val list = ArrayList<Int>()
            var p = 0
            while (p + tile < total) { list.add(p); p += step }
            val last = total - tile
            if (list.isEmpty() || list[list.size - 1] != last) list.add(last)
            return list.toIntArray()
        }

        val xs = starts(pw)
        val ys = starts(ph)
        val total = xs.size * ys.size
        var done = 0
        var cancelled = false

        for (y0 in ys) {
            if (cancelled) break
            for (x0 in xs) {
                if (!isActive()) { cancelled = true; break }

                inBuf.clear()
                for (c in 0 until 3) {
                    val shift = when (c) { 0 -> 16; 1 -> 8; else -> 0 }
                    for (y in 0 until tile) {
                        val row = (y0 + y) * pw + x0
                        for (x in 0 until tile) {
                            inBuf.put(((padded[row + x] shr shift) and 0xFF) / 255f)
                        }
                    }
                }
                inBuf.rewind()

                val tensor = OnnxTensor.createTensor(env, inBuf, longArrayOf(1, 3, tile.toLong(), tile.toLong()))
                try {
                    session.run(mapOf(inputName to tensor)).use { res ->
                        val o = res.get(0) as OnnxTensor
                        val fb = o.floatBuffer
                        fb.rewind()
                        fb.get(outArr)
                    }
                } finally {
                    tensor.close()
                }

                val cx0 = x0 + if (x0 > 0) cut else 0
                val cx1 = x0 + tile - if (x0 + tile < pw) cut else 0
                val cy0 = y0 + if (y0 > 0) cut else 0
                val cy1 = y0 + tile - if (y0 + tile < ph) cut else 0

                val gw0 = cx0 * scale
                val gw1 = cx1 * scale
                val gh0 = cy0 * scale
                val gh1 = cy1 * scale
                val cw = gw1 - gw0
                val chh = gh1 - gh0
                val arr = IntArray(cw * chh)
                for (gy in gh0 until gh1) {
                    val rowBase = (gy - y0 * scale) * outSide
                    val arrRow = (gy - gh0) * cw
                    for (gx in gw0 until gw1) {
                        val idx = rowBase + (gx - x0 * scale)
                        val r = (outArr[idx] * 255f).toInt().coerceIn(0, 255)
                        val g = (outArr[outPixels + idx] * 255f).toInt().coerceIn(0, 255)
                        val b = (outArr[2 * outPixels + idx] * 255f).toInt().coerceIn(0, 255)
                        arr[arrRow + (gx - gw0)] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
                out.setPixels(arr, 0, cw, gw0, gh0, cw, chh)
                done++
                onProgress((done * 100) / total)
            }
        }

        if (pw == w && ph == h) return out
        val cropped = Bitmap.createBitmap(out, 0, 0, w * scale, h * scale)
        if (cropped !== out) out.recycle()
        return cropped
    }
}
