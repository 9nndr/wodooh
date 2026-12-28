package com.wodooh.app.engine

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

object ImageIo {

    fun decode(context: Context, uri: Uri, maxLongSide: Int = 4096): Bitmap {
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        // decodeStream returns null in bounds-only mode, so the stream is what we check here,
        // never the return value of the lambda.
        val boundsStream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("مش قادر أفتح الصورة")
        boundsStream.use { BitmapFactory.decodeStream(it, null, bounds) }
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) throw IllegalStateException("الملف ده مش صورة")

        var sample = 1
        while (maxOf(bounds.outWidth, bounds.outHeight) / (sample * 2) >= maxLongSide) sample *= 2
        val opts = BitmapFactory.Options().apply {
            inSampleSize = sample
            inPreferredConfig = Bitmap.Config.ARGB_8888
        }
        val imageStream = context.contentResolver.openInputStream(uri)
            ?: throw IllegalStateException("مش قادر أقرا الصورة")
        var bmp: Bitmap = imageStream.use { BitmapFactory.decodeStream(it, null, opts) }
            ?: throw IllegalStateException("مش قادر أقرا الصورة")

        val orientation = try {
            context.contentResolver.openInputStream(uri)?.use {
                ExifInterface(it).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)
            } ?: ExifInterface.ORIENTATION_NORMAL
        } catch (t: Throwable) {
            ExifInterface.ORIENTATION_NORMAL
        }
        bmp = applyOrientation(bmp, orientation)

        val longSide = maxOf(bmp.width, bmp.height)
        if (longSide > maxLongSide) {
            val s = maxLongSide.toFloat() / longSide
            val w = (bmp.width * s).toInt().coerceAtLeast(1)
            val h = (bmp.height * s).toInt().coerceAtLeast(1)
            bmp = Bitmap.createScaledBitmap(bmp, w, h, true)
        }
        return bmp
    }

    private fun applyOrientation(src: Bitmap, orientation: Int): Bitmap {
        val m = Matrix()
        when (orientation) {
            ExifInterface.ORIENTATION_ROTATE_90 -> m.postRotate(90f)
            ExifInterface.ORIENTATION_ROTATE_180 -> m.postRotate(180f)
            ExifInterface.ORIENTATION_ROTATE_270 -> m.postRotate(270f)
            ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> m.postScale(-1f, 1f)
            ExifInterface.ORIENTATION_FLIP_VERTICAL -> m.postScale(1f, -1f)
            else -> return src
        }
        val out = Bitmap.createBitmap(src, 0, 0, src.width, src.height, m, true)
        if (out != src) src.recycle()
        return out
    }

    fun newCaptureFile(context: Context): File {
        val dir = File(context.cacheDir, "captures")
        if (!dir.exists()) dir.mkdirs()
        return File(dir, "capture-" + System.currentTimeMillis() + ".jpg")
    }

    fun saveToGallery(context: Context, bitmap: Bitmap, quality: Int = 96): Uri {
        // a cutout keeps its transparency, so it has to leave as PNG, not JPEG
        val keepAlpha = bitmap.hasAlpha()
        val ext = if (keepAlpha) "png" else "jpg"
        val name = "wodooh-" + SimpleDateFormat("yyyyMMdd-HHmmss", Locale.US).format(Date()) + "." + ext
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, name)
            put(MediaStore.Images.Media.MIME_TYPE, if (keepAlpha) "image/png" else "image/jpeg")
            put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/Wodooh")
            put(MediaStore.Images.Media.IS_PENDING, 1)
        }
        val resolver = context.contentResolver
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
            ?: throw IllegalStateException("مش قادر أحفظ في المعرض")
        val format = if (keepAlpha) Bitmap.CompressFormat.PNG else Bitmap.CompressFormat.JPEG
        resolver.openOutputStream(uri)?.use { out ->
            if (!bitmap.compress(format, quality, out)) throw IllegalStateException("فشل الحفظ")
        } ?: throw IllegalStateException("فشل الحفظ")
        val done = ContentValues().apply { put(MediaStore.Images.Media.IS_PENDING, 0) }
        resolver.update(uri, done, null, null)
        return uri
    }

    fun deleteFromGallery(context: Context, uri: Uri): Boolean = try {
        context.contentResolver.delete(uri, null, null) > 0
    } catch (t: Throwable) {
        false
    }
}
