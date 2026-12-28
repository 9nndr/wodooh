package com.wodooh.app.engine

import ai.onnxruntime.OnnxTensor
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.graphics.RectF
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.face.FaceDetection
import com.google.mlkit.vision.face.FaceDetectorOptions
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import kotlin.math.max
import kotlin.math.min

/**
 * Face restoration: ML Kit finds the faces, each one is cut out, run through GFPGAN or
 * CodeFormer at 512x512, and blended back with a soft edge so the rest of the photo is untouched.
 */
object FaceEngine {

    fun restore(
        context: Context,
        spec: ModelSpec,
        src: Bitmap,
        isActive: () -> Boolean = { true },
        onProgress: (Int) -> Unit = {}
    ): Bitmap {
        val detector = FaceDetection.getClient(
            FaceDetectorOptions.Builder()
                .setPerformanceMode(FaceDetectorOptions.PERFORMANCE_MODE_ACCURATE)
                .setMinFaceSize(0.03f)
                .build()
        )
        val faces = try {
            Tasks.await(detector.process(InputImage.fromBitmap(src, 0)))
        } finally {
            detector.close()
        }
        if (faces.isEmpty()) throw IllegalStateException("مفيش وجوه واضحة في الصورة")

        val session = Ort.session(context, spec)
        val env = Ort.environment()
        val out = src.copy(Bitmap.Config.ARGB_8888, true)
        val canvas = Canvas(out)

        faces.sortedByDescending { it.boundingBox.width() }.forEachIndexed { index, face ->
            if (!isActive()) return out
            val box = face.boundingBox
            val side = (max(box.width(), box.height()) * 1.7f).toInt().coerceAtLeast(64)
            var left = box.centerX() - side / 2
            var top = box.centerY() - side / 2
            left = left.coerceIn(0, max(0, src.width - side))
            top = top.coerceIn(0, max(0, src.height - side))
            val size = min(side, min(src.width - left, src.height - top))
            if (size < 32) return@forEachIndexed

            val crop = Bitmap.createBitmap(src, left, top, size, size)
            val input = Bitmap.createScaledBitmap(crop, 512, 512, true)
            val restored = runFace(env, session, spec, input)
            val back = Bitmap.createScaledBitmap(restored, size, size, true)

            val layer = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
            val c2 = Canvas(layer)
            c2.drawBitmap(back, 0f, 0f, null)
            val maskPaint = Paint().apply {
                xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN)
                isAntiAlias = true
                style = Paint.Style.FILL
            }
            // soft oval so the seam never shows
            c2.drawOval(RectF(size * 0.08f, size * 0.08f, size * 0.92f, size * 0.92f), maskPaint)

            canvas.drawBitmap(layer, left.toFloat(), top.toFloat(), null)
            layer.recycle()
            if (input !== crop) input.recycle()
            if (back !== restored) back.recycle()
            restored.recycle()
            crop.recycle()
            onProgress(((index + 1) * 100) / faces.size)
        }
        return out
    }

    private fun runFace(
        env: ai.onnxruntime.OrtEnvironment,
        session: ai.onnxruntime.OrtSession,
        spec: ModelSpec,
        face: Bitmap
    ): Bitmap {
        val buf: FloatBuffer = ByteBuffer.allocateDirect(3 * 512 * 512 * 4).order(ByteOrder.nativeOrder()).asFloatBuffer()
        val px = IntArray(512 * 512)
        face.getPixels(px, 0, 512, 0, 0, 512, 512)
        for (c in 0 until 3) {
            val shift = when (c) { 0 -> 16; 1 -> 8; else -> 0 }
            for (i in 0 until 512 * 512) {
                val v = ((px[i] shr shift) and 0xFF) / 255f
                buf.put(v * 2f - 1f)
            }
        }
        buf.rewind()

        val tensor = OnnxTensor.createTensor(env, buf, longArrayOf(1, 3, 512, 512))
        val feed = HashMap<String, OnnxTensor>()
        var w: OnnxTensor? = null
        if (spec.id == "codeformer") {
            // CodeFormer takes the face as "x" plus a fidelity scalar "w" (0 = max restoration)
            val wt = OnnxTensor.createTensor(env, java.nio.DoubleBuffer.wrap(doubleArrayOf(0.7)), longArrayOf())
            w = wt
            feed["x"] = tensor
            feed["w"] = wt
        } else {
            feed["input"] = tensor
        }
        val result = try {
            session.run(feed)
        } finally {
            tensor.close()
            w?.close()
        }
        val outArr: FloatArray
        result.use { res ->
            val t = res.get(0) as OnnxTensor
            val fb = t.floatBuffer
            fb.rewind()
            outArr = FloatArray(fb.remaining())
            fb.get(outArr)
        }

        val outPx = IntArray(512 * 512)
        val plane = 512 * 512
        for (i in 0 until plane) {
            val r = (((outArr[i] + 1f) / 2f) * 255f).toInt().coerceIn(0, 255)
            val g = (((outArr[plane + i] + 1f) / 2f) * 255f).toInt().coerceIn(0, 255)
            val b = (((outArr[2 * plane + i] + 1f) / 2f) * 255f).toInt().coerceIn(0, 255)
            outPx[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
        return Bitmap.createBitmap(outPx, 512, 512, Bitmap.Config.ARGB_8888)
    }
}
