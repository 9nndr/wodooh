package com.wodooh.app.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import android.graphics.PorterDuff
import android.graphics.PorterDuffXfermode
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import javax.net.ssl.SSLException

/**
 * A cloud failure the editor can show: a plain Arabic reason, the provider's own code, and the
 * raw text so it can be copied out. Nothing here ever reaches the screen as a bare stack string.
 */
class CloudError(
    val arabic: String,
    val provider: String,
    val code: String?,
    val raw: String,
    val step: String? = null
) : Exception("$provider ${code ?: "-"} ${step ?: "-"} $arabic")

/**
 * The two hosted providers. They are extras: every offline tool keeps working with no network
 * and no token, and a failure here always comes back as a readable message.
 */
object Online {

    const val HF_TOKEN = "huggingface"
    const val REPLICATE_TOKEN = "replicate"

    // hf-inference no longer serves image-to-image upscaling, so the free Hugging Face tool is the
    // task it does still serve for photos: segmentation, used here to cut the subject out.
    private const val HF_MODEL = "mattmdjaga/segformer_b2_clothes"
    private const val HF_URL = "https://router.huggingface.co/hf-inference/models/$HF_MODEL"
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

    private fun reason(code: Int): String = when (code) {
        400 -> "المزوّد رفض الطلب نفسه."
        401, 403 -> "التوكن مرفوض. اتأكد إنه Personal Access Token ومعه صلاحية Inference Providers."
        402 -> "رصيد حسابك على المزوّد خلص."
        404 -> "الموديل مش متاح على المزوّد دلوقتي."
        413 -> "الصورة كبيرة على المزوّد."
        422 -> "المزوّد مش فاهم الطلب."
        429 -> "وصلت لحد الاستدعاءات المسموح بيها دلوقتي. استنى شوية وجرب تاني."
        in 500..599 -> "المزوّد عنده مشكلة دلوقتي، مش من عندك. جرب بعد شوية."
        else -> "المزوّد رفض الطلب."
    }

    private fun failure(provider: String, code: Int, body: ByteArray, detail: String?, step: String?): CloudError {
        val text = (detail ?: String(body, Charsets.UTF_8)).trim()
        return CloudError(
            arabic = "$provider رجّع $code: " + reason(code),
            provider = provider,
            code = code.toString(),
            raw = text.take(1200).ifBlank { "HTTP $code" },
            step = step
        )
    }

    private fun network(provider: String, t: Throwable, step: String): CloudError = when (t) {
        is UnknownHostException -> CloudError(
            "مفيش نت، أو سيرفر $provider مش متاح دلوقتي. الصورة عندك زي ما هي، جرب تاني لما النت يرجع.",
            provider, null, "UnknownHostException: " + (t.message ?: ""), step
        )
        is SocketTimeoutException -> CloudError(
            "$provider اتأخر في الرد. جرب تاني.",
            provider, null, "SocketTimeoutException: " + (t.message ?: ""), step
        )
        is SSLException -> CloudError(
            "الاتصال بـ $provider اتقطع. جرب تاني.",
            provider, null, "SSLException: " + (t.message ?: ""), step
        )
        is IOException -> CloudError(
            "الاتصال بـ $provider اتقطع قبل ما الرد يوصل.",
            provider, null, t.toString(), step
        )
        else -> CloudError("حصلت مشكلة مع $provider.", provider, null, t.toString(), step)
    }

    /** One POST to the HF router; network failures come back as a CloudError naming the step. */
    private fun hfPost(token: String, body: ByteArray, contentType: String): Pair<Int, ByteArray> {
        try {
            val conn = URL(HF_URL).openConnection() as HttpURLConnection
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 20_000
            conn.readTimeout = 120_000
            conn.setRequestProperty("Authorization", "Bearer $token")
            conn.setRequestProperty("Content-Type", contentType)
            conn.setRequestProperty("Accept", "application/json")
            conn.setFixedLengthStreamingMode(body.size)
            conn.outputStream.use { it.write(body) }
            val code = conn.responseCode
            val bytes = readAll(conn)
            conn.disconnect()
            return code to bytes
        } catch (t: Throwable) {
            throw network("Hugging Face", t, "الاتصال")
        }
    }

    /**
     * Hugging Face, free tier: segment the photo and return it with everything that is not the
     * subject made transparent. Each failure names the step it happened at, so a screenshot of the
     * error says whether the token, the connection, the request, or the answer was the problem.
     */
    suspend fun cutout(context: Context, bitmap: Bitmap, onProgress: (Int) -> Unit): Bitmap =
        withContext(Dispatchers.IO) {
            val token = Secrets.load(context, HF_TOKEN)
                ?: throw CloudError(
                    "محتاج توكن Hugging Face الأول. تقدر تجيبه مجانًا من huggingface.co/settings/tokens",
                    "Hugging Face", null, "no token saved", "التوكن"
                )
            onProgress(10)
            val image = jpeg(bitmap)
            val payload = JSONObject()
                .put("inputs", Base64.encodeToString(image, Base64.NO_WRAP))
                .toString()
                .toByteArray(Charsets.UTF_8)
            onProgress(25)
            var result = hfPost(token, payload, "application/json")
            // some deployments only accept the photo as raw bytes; one retry, same picture
            if (result.first == 400 || result.first == 415 || result.first == 422) {
                onProgress(35)
                result = hfPost(token, image, "image/jpeg")
            }
            onProgress(55)
            val code = result.first
            val bytes = result.second
            if (code !in 200..299) {
                val detail = runCatching {
                    JSONObject(String(bytes, Charsets.UTF_8)).optString("error")
                }.getOrNull()
                throw failure("Hugging Face", code, bytes, detail, "الرد")
            }
            onProgress(75)
            val body = String(bytes, Charsets.UTF_8)
            val segments = runCatching { JSONArray(body) }.getOrNull()
                ?: throw CloudError(
                    "رد Hugging Face مش مفهوم. ممكن الموديل اتغير أو الحساب مش مفعّل للاستدعاءات.",
                    "Hugging Face", code.toString(), body.take(600), "الرد"
                )
            val alpha = unionAlpha(segments, bitmap.width, bitmap.height)
                ?: throw CloudError(
                    "Hugging Face مالقاش جسم في الصورة. جرب صورة فيها شخص أو حاجة واضحة.",
                    "Hugging Face", code.toString(), body.take(600), "الرد"
                )
            onProgress(90)
            val out = bitmap.copy(Bitmap.Config.ARGB_8888, true)
            Canvas(out).drawBitmap(
                alpha, 0f, 0f,
                Paint().apply { xfermode = PorterDuffXfermode(PorterDuff.Mode.DST_IN) }
            )
            alpha.recycle()
            onProgress(100)
            out
        }

    /**
     * Hugging Face returns one black-and-white mask per label. Everything that is not the
     * background becomes opaque, so the masks are merged into one alpha channel.
     */
    private fun unionAlpha(segments: JSONArray, width: Int, height: Int): Bitmap? {
        val alpha = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(alpha)
        // white stays white, and brightness becomes alpha, so a mask paints only where it is set
        val matrix = ColorMatrix(
            floatArrayOf(
                0f, 0f, 0f, 0f, 255f,
                0f, 0f, 0f, 0f, 255f,
                0f, 0f, 0f, 0f, 255f,
                0.299f, 0.587f, 0.114f, 0f, 0f
            )
        )
        val paint = Paint().apply { colorFilter = ColorMatrixColorFilter(matrix) }
        var painted = 0
        for (i in 0 until segments.length()) {
            val item = segments.optJSONObject(i) ?: continue
            val label = item.optString("label")
            if (label.isBlank() || label.equals("Background", ignoreCase = true)) continue
            val encoded = item.optString("mask").substringAfterLast(',')
            if (encoded.isBlank()) continue
            val raw = runCatching { Base64.decode(encoded, Base64.DEFAULT) }.getOrNull() ?: continue
            val mask = BitmapFactory.decodeByteArray(raw, 0, raw.size) ?: continue
            val scaled = if (mask.width == width && mask.height == height) mask
            else Bitmap.createScaledBitmap(mask, width, height, true)
            canvas.drawBitmap(scaled, 0f, 0f, paint)
            if (scaled !== mask) mask.recycle()
            scaled.recycle()
            painted++
        }
        if (painted == 0) {
            alpha.recycle()
            return null
        }
        return alpha
    }

    /** Replicate: real-esrgan with face enhancement, the same class of model LensAI runs on their server. */
    suspend fun replicate(context: Context, bitmap: Bitmap, onProgress: (Int) -> Unit): Bitmap =
        withContext(Dispatchers.IO) {
            val token = Secrets.load(context, REPLICATE_TOKEN)
                ?: throw CloudError(
                    "محتاج توكن Replicate. ريبليكيت محتاج كارت للاستخدام الحقيقي.",
                    "Replicate", null, "no token saved", "التوكن"
                )
            onProgress(10)
            val dataUri = "data:image/jpeg;base64," + Base64.encodeToString(jpeg(bitmap, 90), Base64.NO_WRAP)
            val payload = JSONObject()
                .put("input", JSONObject().put("image", dataUri).put("scale", 2).put("face_enhance", true))
                .toString()
                .toByteArray(Charsets.UTF_8)
            val code: Int
            val bytes: ByteArray
            try {
                val conn = URL("https://api.replicate.com/v1/models/$REPLICATE_MODEL/predictions").openConnection() as HttpURLConnection
                conn.requestMethod = "POST"
                conn.doOutput = true
                conn.connectTimeout = 20_000
                conn.readTimeout = 240_000
                conn.setRequestProperty("Authorization", "Token $token")
                conn.setRequestProperty("Content-Type", "application/json")
                conn.setRequestProperty("Prefer", "wait")
                conn.setFixedLengthStreamingMode(payload.size)
                conn.outputStream.use { it.write(payload) }
                onProgress(35)
                code = conn.responseCode
                bytes = readAll(conn)
                conn.disconnect()
            } catch (t: Throwable) {
                if (t is CloudError) throw t
                throw network("Replicate", t, "الاتصال")
            }
            val json = runCatching { JSONObject(String(bytes, Charsets.UTF_8)) }.getOrNull()
            if (code !in 200..299) {
                val detail = json?.optString("detail")?.takeIf { it.isNotBlank() }
                throw failure("Replicate", code, bytes, detail, "الرد")
            }
            val output = json?.opt("output")
            val url = when (output) {
                is String -> output
                is JSONArray -> if (output.length() > 0) output.optString(0) else null
                else -> null
            } ?: throw CloudError(
                "Replicate مارجّعش صورة.", "Replicate", code.toString(),
                String(bytes, Charsets.UTF_8).take(600), "الرد"
            )
            onProgress(75)
            val imageBytes = try {
                val imageConn = URL(url).openConnection() as HttpURLConnection
                imageConn.connectTimeout = 20_000
                imageConn.readTimeout = 120_000
                val b = readAll(imageConn)
                imageConn.disconnect()
                b
            } catch (t: Throwable) {
                throw network("Replicate", t, "تنزيل النتيجة")
            }
            BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
                ?: throw CloudError(
                    "رد Replicate مش صورة.", "Replicate", code.toString(), url, "تنزيل النتيجة"
                )
        }
}
