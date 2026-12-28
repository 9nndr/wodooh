package com.wodooh.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * The two hosted providers. They are extras: every offline tool keeps working with no
 * network and no token, and a failure here always comes back as a readable message.
 */
object Online {

    const val HF_TOKEN = "huggingface"
    const val REPLICATE_TOKEN = "replicate"

    private const val HF_MODEL = "caidas/swin2SR-classical-sr-x2-64"
    private const val REPLICATE_MODEL = "nightmareai/real-esrgan"

    fun hasToken(context: Context, provider: String): Boolean = Secrets.load(context, provider) != null

    private fun jpeg(bitmap: Bitmap, quality: Int = 92): ByteArray =
        ByteArrayOutputStream().use { out ->
            bitmap.compress(Bitmap.CompressFormat.JPEG, quality, out)
            out.toByteArray()
        }

    private fun readAll(conn: HttpURLConnection): ByteArray {
        val stream = if (conn.responseCode in 200..299) conn.inputStream else conn.errorStream
        return stream?.use { it.readBytes() } ?: ByteArray(0)
    }

    /** Hugging Face Inference API: a Swin2SR transformer upscale the phone is too slow for. */
    suspend fun huggingFace(context: Context, bitmap: Bitmap, onProgress: (Int) -> Unit): Bitmap =
        withContext(Dispatchers.IO) {
            val token = Secrets.load(context, HF_TOKEN)
                ?: throw IllegalStateException("محتاج توكن Hugging Face. تقدر تجيبه مجانًا من huggingface.co/settings/tokens")
            onProgress(10)
            val body = jpeg(bitmap)
            val conn = URL("https://api-inference.huggingface.co/models/$HF_MODEL").openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 20_000
            conn.readTimeout = 180_000
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Content-Type", "image/jpeg")
            conn.setRequestProperty("Accept", "image/png, image/jpeg")
            conn.setFixedLengthStreamingMode(body.size)
            conn.outputStream.use { it.write(body) }
            onProgress(45)
            val code = conn.responseCode
            val bytes = readAll(conn)
            conn.disconnect()
            if (code !in 200..299) {
                val message = runCatching { JSONObject(String(bytes, Charsets.UTF_8)).optString("error") }.getOrNull()
                throw IllegalStateException("Hugging Face رجّع $code: " + (message?.take(180) ?: "من غير تفاصيل"))
            }
            onProgress(80)
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
                ?: throw IllegalStateException("Hugging Face رجّع رد مش صورة")
        }

    /** Replicate: real-esrgan with face enhancement, the same class of model LensAI runs on their server. */
    suspend fun replicate(context: Context, bitmap: Bitmap, onProgress: (Int) -> Unit): Bitmap =
        withContext(Dispatchers.IO) {
            val token = Secrets.load(context, REPLICATE_TOKEN)
                ?: throw IllegalStateException("محتاج توكن Replicate. ريبليكيت محتاج كارت للاستخدام الحقيقي.")
            onProgress(10)
            val dataUri = "data:image/jpeg;base64," + Base64.encodeToString(jpeg(bitmap, 90), Base64.NO_WRAP)
            val payload = JSONObject()
                .put("input", JSONObject().put("image", dataUri).put("scale", 2).put("face_enhance", true))
            val conn = URL("https://api.replicate.com/v1/models/$REPLICATE_MODEL/predictions").openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 20_000
            conn.readTimeout = 240_000
            conn.setRequestProperty("Authorization", "Token $token")
            conn.setRequestProperty("Content-Type", "application/json")
            conn.setRequestProperty("Prefer", "wait")
            val body = payload.toString().toByteArray(Charsets.UTF_8)
            conn.setFixedLengthStreamingMode(body.size)
            conn.outputStream.use { it.write(body) }
            onProgress(35)
            val code = conn.responseCode
            val bytes = readAll(conn)
            conn.disconnect()
            val json = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull()
            if (code !in 200..299) {
                val detail = json?.optString("detail")?.take(180) ?: "من غير تفاصيل"
                throw IllegalStateException("Replicate رجّع $code: $detail")
            }
            val output = json?.opt("output")
            val url = when (output) {
                is String -> output
                is org.json.JSONArray -> if (output.length() > 0) output.optString(0) else null
                else -> null
            } ?: throw IllegalStateException("Replicate مارجّعش صورة")
            onProgress(75)
            val imageConn = URL(url).openConnection() as HttpURLConnection
            imageConn.connectTimeout = 20_000
            imageConn.readTimeout = 120_000
            val imageBytes = readAll(imageConn)
            imageConn.disconnect()
            BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
                ?: throw IllegalStateException("رد Replicate مش صورة")
        }
}
