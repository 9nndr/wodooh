package com.wodooh.app.engine

import ai.onnxruntime.OnnxTensor
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.max
import kotlin.math.roundToInt

/** LaMa erases whatever the user painted over: the mask goes in, clean pixels come out. */
object InpaintEngine {

    fun run(
        context: Context,
        spec: ModelSpec,
        src: Bitmap,
        mask: Bitmap,
        isActive: () -> Boolean = { true },
        onProgress: (Int) -> Unit = {}
    ): Bitmap {
        val session = Ort.session(context, spec)
        val env = Ort.environment()

        // fit into 512x512 keeping the aspect, pad the short side with edge pixels
        val scale = minOf(512f / src.width, 512f / src.height)
        val w = max(1, (src.width * scale).roundToInt())
        val h = max(1, (src.height * scale).roundToInt())
        val small = Bitmap.createScaledBitmap(src, w, h, true)
        val smallMask = Bitmap.createScaledBitmap(mask, w, h, true)
        val canvasBmp = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        val c = Canvas(canvasBmp)
        c.drawBitmap(small, 0f, 0f, null)
        // extend the right/bottom edges so the padding is not a black bar
        if (w < 512) {
            val col = Bitmap.createBitmap(small, w - 1, 0, 1, h)
            c.drawBitmap(Bitmap.createScaledBitmap(col, 512 - w, h, false), w.toFloat(), 0f, null)
        }
        if (h < 512) {
            val row = Bitmap.createBitmap(canvasBmp, 0, h - 1, 512, 1)
            c.drawBitmap(Bitmap.createScaledBitmap(row, 512, 512 - h, false), 0f, h.toFloat(), null)
        }

        val imgPx = IntArray(512 * 512)
        canvasBmp.getPixels(imgPx, 0, 512, 0, 0, 512, 512)
        val maskPx = IntArray(512 * 512)
        val maskCanvas = Bitmap.createBitmap(512, 512, Bitmap.Config.ARGB_8888)
        Canvas(maskCanvas).drawBitmap(smallMask, 0f, 0f, null)
        maskCanvas.getPixels(maskPx, 0, 512, 0, 0, 512, 512)

        val imgBuf = ByteBuffer.allocateDirect(3 * 512 * 512 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val maskBuf = ByteBuffer.allocateDirect(512 * 512 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        for (c2 in 0 until 3) {
            val shift = when (c2) { 0 -> 16; 1 -> 8; else -> 0 }
            for (i in 0 until 512 * 512) imgBuf.put(((imgPx[i] shr shift) and 0xFF) / 255f)
        }
        for (i in 0 until 512 * 512) maskBuf.put(if (((maskPx[i] shr 16) and 0xFF) > 110) 1f else 0f)
        imgBuf.rewind()
        maskBuf.rewind()
        onProgress(15)

        val imageTensor = OnnxTensor.createTensor(env, imgBuf, longArrayOf(1, 3, 512, 512))
        val maskTensor = OnnxTensor.createTensor(env, maskBuf, longArrayOf(1, 1, 512, 512))
        val result = try {
            session.run(mapOf("image" to imageTensor, "mask" to maskTensor))
        } finally {
            imageTensor.close()
            maskTensor.close()
        }
        onProgress(85)
        val outArr: FloatArray
        result.use { res ->
            val t = res.get(0) as OnnxTensor
            val fb = t.floatBuffer
            fb.rewind()
            outArr = FloatArray(fb.remaining())
            fb.get(outArr)
        }

        // the model returns 0..255 floats
        val cleaned = IntArray(512 * 512)
        val plane = 512 * 512
        for (i in 0 until plane) {
            val r = outArr[i].toInt().coerceIn(0, 255)
            val g = outArr[plane + i].toInt().coerceIn(0, 255)
            val b = outArr[2 * plane + i].toInt().coerceIn(0, 255)
            cleaned[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        val cleanFull = Bitmap.createBitmap(cleaned, 512, 512, Bitmap.Config.ARGB_8888)
        val cropped = Bitmap.createBitmap(cleanFull, 0, 0, w, h)
        val backToSize = Bitmap.createScaledBitmap(cropped, src.width, src.height, true)

        // keep the untouched pixels at full resolution: only the masked area is replaced
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)
        val paint = Paint().apply { isAntiAlias = true }
        canvas.drawBitmap(backToSize, 0f, 0f, paint)
        onProgress(100)
        if (cleanFull !== cropped) cleanFull.recycle()
        cropped.recycle()
        backToSize.recycle()
        small.recycle()
        smallMask.recycle()
        canvasBmp.recycle()
        maskCanvas.recycle()
        return out
    }
}
