package com.wodooh.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import java.io.File
import java.io.FileOutputStream

data class SessionState(
    val toolId: String = "enhance",
    val modelId: String? = null,
    val strength: Float = 1f,
    val split: Float = 0.5f,
    val savedUri: String? = null,
    val hasResult: Boolean = false,
    val elapsedMs: Long = 0L
)

/** Everything the editor needs survives the app being closed or killed. */
object SessionStore {
    private const val PREF = "wodooh-session"

    private fun dir(c: Context) = File(c.filesDir, "session").apply { if (!exists()) mkdirs() }
    fun sourceFile(c: Context) = File(dir(c), "source.jpg")
    fun resultFile(c: Context) = File(dir(c), "result.png")
    fun maskFile(c: Context) = File(dir(c), "mask.png")

    fun hasSession(c: Context): Boolean = sourceFile(c).exists() && sourceFile(c).length() > 0

    fun saveSource(c: Context, bmp: Bitmap) {
        FileOutputStream(sourceFile(c)).use { bmp.compress(Bitmap.CompressFormat.JPEG, 95, it) }
    }

    fun loadSource(c: Context): Bitmap? =
        if (hasSession(c)) runCatching { BitmapFactory.decodeFile(sourceFile(c).absolutePath) }.getOrNull() else null

    fun saveResult(c: Context, bmp: Bitmap?) {
        val f = resultFile(c)
        if (bmp == null) { f.delete(); return }
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    fun loadResult(c: Context): Bitmap? =
        if (resultFile(c).exists()) runCatching { BitmapFactory.decodeFile(resultFile(c).absolutePath) }.getOrNull() else null

    fun saveMask(c: Context, bmp: Bitmap?) {
        val f = maskFile(c)
        if (bmp == null) { f.delete(); return }
        FileOutputStream(f).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    fun loadMask(c: Context): Bitmap? =
        if (maskFile(c).exists()) runCatching { BitmapFactory.decodeFile(maskFile(c).absolutePath) }.getOrNull() else null

    fun saveState(c: Context, s: SessionState) {
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit()
            .putString("tool", s.toolId)
            .putString("model", s.modelId)
            .putFloat("strength", s.strength)
            .putFloat("split", s.split)
            .putString("saved", s.savedUri)
            .putBoolean("hasResult", s.hasResult)
            .putLong("elapsed", s.elapsedMs)
            .apply()
    }

    fun loadState(c: Context): SessionState {
        val p = c.getSharedPreferences(PREF, Context.MODE_PRIVATE)
        return SessionState(
            toolId = p.getString("tool", "enhance") ?: "enhance",
            modelId = p.getString("model", null),
            strength = p.getFloat("strength", 1f),
            split = p.getFloat("split", 0.5f),
            savedUri = p.getString("saved", null),
            hasResult = p.getBoolean("hasResult", false),
            elapsedMs = p.getLong("elapsed", 0L)
        )
    }

    fun clear(c: Context) {
        dir(c).listFiles()?.forEach { it.delete() }
        c.getSharedPreferences(PREF, Context.MODE_PRIVATE).edit().clear().apply()
    }
}
