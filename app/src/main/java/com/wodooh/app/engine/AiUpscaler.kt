package com.wodooh.app.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer

/**
 * Real-ESRGAN general x4 v3 (SRVGG compact) on ONNX Runtime, tiled so a phone
 * never has to hold a whole 4x float tensor at once. Everything runs on the device.
 */
object AiUpscaler {

    private const val TILE = 256
    private const val CUT = 24
    private const val STEP = TILE - 2 * CUT
    private const val SCALE = 4

    private var env: OrtEnvironment? = null
    private var session: OrtSession? = null
    private var modelBytes: ByteArray? = null

    val modelSizeBytes: Int get() = modelBytes?.size ?: 0

    @Synchronized
    private fun session(context: Context): OrtSession {
        session?.let { return it }
        val e = OrtEnvironment.getEnvironment()
        val bytes = modelBytes ?: context.applicationContext.assets.open("model.onnx").use { it.readBytes() }
        modelBytes = bytes
        val opts = OrtSession.SessionOptions()
        opts.setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
        opts.setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
        try {
            opts.addXnnpack(mapOf("intra_op_num_threads" to "4"))
        } catch (t: Throwable) {
            // older runtime without the XNNPACK provider: the default CPU kernels still run it
        }
        val s = e.createSession(bytes, opts)
        env = e
        session = s
        return s
    }

    private fun starts(total: Int): IntArray {
        if (total <= TILE) return intArrayOf(0)
        val list = ArrayList<Int>()
        var p = 0
        while (p + TILE < total) {
            list.add(p)
            p += STEP
        }
        val last = total - TILE
        if (list.isEmpty() || list[list.size - 1] != last) list.add(last)
        return list.toIntArray()
    }

    fun upscale(
        context: Context,
        src: Bitmap,
        maxWorkSide: Int = 896,
        isActive: () -> Boolean = { true },
        onProgress: (Int) -> Unit = {}
    ): Bitmap {
        val longSide = maxOf(src.width, src.height)
        val work: Bitmap = if (longSide > maxWorkSide) {
            val s = maxWorkSide.toFloat() / longSide
            Bitmap.createScaledBitmap(
                src,
                (src.width * s).toInt().coerceAtLeast(1),
                (src.height * s).toInt().coerceAtLeast(1),
                true
            )
        } else src

        val w = work.width
        val h = work.height
        val pw = maxOf(w, TILE)
        val ph = maxOf(h, TILE)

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

        val outW = pw * SCALE
        val outH = ph * SCALE
        val out = Bitmap.createBitmap(outW, outH, Bitmap.Config.ARGB_8888)

        val tileOutSide = TILE * SCALE
        val tileOutPixels = tileOutSide * tileOutSide
        val inBuf = ByteBuffer.allocateDirect(3 * TILE * TILE * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val outArr = FloatArray(3 * tileOutPixels)
        val sess = session(context)
        val envRef = env!!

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
                    for (y in 0 until TILE) {
                        val row = (y0 + y) * pw + x0
                        for (x in 0 until TILE) {
                            val p = padded[row + x]
                            inBuf.put(((p shr shift) and 0xFF) / 255f)
                        }
                    }
                }
                inBuf.rewind()

                val tensor = OnnxTensor.createTensor(envRef, inBuf, longArrayOf(1, 3, TILE.toLong(), TILE.toLong()))
                try {
                    sess.run(mapOf("input" to tensor)).use { res ->
                        val o = res.get(0) as OnnxTensor
                        val fb: FloatBuffer = o.floatBuffer
                        fb.rewind()
                        fb.get(outArr)
                    }
                } finally {
                    tensor.close()
                }

                val cx0 = x0 + if (x0 > 0) CUT else 0
                val cx1 = x0 + TILE - if (x0 + TILE < pw) CUT else 0
                val cy0 = y0 + if (y0 > 0) CUT else 0
                val cy1 = y0 + TILE - if (y0 + TILE < ph) CUT else 0

                val gw0 = cx0 * SCALE
                val gw1 = cx1 * SCALE
                val gh0 = cy0 * SCALE
                val gh1 = cy1 * SCALE
                val cw = gw1 - gw0
                val ch = gh1 - gh0
                val arr = IntArray(cw * ch)

                for (gy in gh0 until gh1) {
                    val oy = gy - y0 * SCALE
                    val rowBase = oy * tileOutSide
                    val arrRow = (gy - gh0) * cw
                    for (gx in gw0 until gw1) {
                        val ox = gx - x0 * SCALE
                        val idx = rowBase + ox
                        val r = (outArr[idx] * 255f).toInt().coerceIn(0, 255)
                        val g = (outArr[tileOutPixels + idx] * 255f).toInt().coerceIn(0, 255)
                        val b = (outArr[2 * tileOutPixels + idx] * 255f).toInt().coerceIn(0, 255)
                        arr[arrRow + (gx - gw0)] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
                    }
                }
                out.setPixels(arr, 0, cw, gw0, gh0, cw, ch)

                done++
                onProgress((done * 100) / total)
            }
        }

        if (pw == w && ph == h) return out
        val cropped = Bitmap.createBitmap(out, 0, 0, w * SCALE, h * SCALE)
        if (cropped !== out) out.recycle()
        return cropped
    }
}
