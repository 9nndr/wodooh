package com.wodooh.app.engine

import android.content.Context
import java.io.File
import java.net.HttpURLConnection
import java.net.URL

/**
 * Every model the app can use. Small ones ship inside the APK; the heavy ones are
 * downloaded once into the app's own storage and then run fully offline.
 */
enum class ModelFileKind { ASSET, DOWNLOAD }

data class ModelFile(val name: String, val url: String, val sizeBytes: Long)

data class ModelSpec(
    val id: String,
    val arabicName: String,
    val purpose: String,
    val files: List<ModelFile>,
    val kind: ModelFileKind,
    val disableGraphOptimisations: Boolean = false,
    val approximateRamMb: Int = 0
) {
    val totalBytes: Long get() = files.sumOf { it.sizeBytes }
    val sizeLabel: String
        get() {
            val mb = totalBytes / (1024.0 * 1024.0)
            return if (mb >= 100) "${mb.toInt()} ميجا" else String.format("%.0f ميجا", mb)
        }
}

object Models {

    val realEsrGeneral = ModelSpec(
        id = "realesr-general",
        arabicName = "Real-ESRGAN x4",
        purpose = "التفاصيل والتكبير",
        files = listOf(ModelFile("model.onnx", "", 4_866_420)),
        kind = ModelFileKind.ASSET,
        approximateRamMb = 320
    )

    val realEsrX4Plus = ModelSpec(
        id = "realesr-x4plus",
        arabicName = "Real-ESRGAN x4plus",
        purpose = "تفاصيل أقوى للصور العادية",
        files = listOf(
            ModelFile(
                "RealESRGAN_x4.onnx",
                "https://huggingface.co/Meeperomi/RealESRGAN_x4-onnx/resolve/main/RealESRGAN_x4.onnx",
                69_464_831
            )
        ),
        kind = ModelFileKind.DOWNLOAD,
        approximateRamMb = 700
    )

    val codeFormer = ModelSpec(
        id = "codeformer",
        arabicName = "CodeFormer",
        purpose = "ترميم الوجوه القديمة والمشوهة",
        files = listOf(
            ModelFile(
                "CodeFormerFP16.onnx",
                "https://huggingface.co/Oil3/faster_codeformer_onnx/resolve/main/CodeFormerFP16.onnx",
                188_577_164
            )
        ),
        kind = ModelFileKind.DOWNLOAD,
        disableGraphOptimisations = true,
        approximateRamMb = 1200
    )

    val gfpgan = ModelSpec(
        id = "gfpgan",
        arabicName = "GFPGAN v1.4",
        purpose = "ترميم الوجوه بنعومة أكبر",
        files = listOf(
            ModelFile(
                "GFPGANv1.4.onnx",
                "https://huggingface.co/Meeperomi/GFPGANv1.4-onnx/resolve/main/GFPGANv1.4.onnx",
                340_200_000
            )
        ),
        kind = ModelFileKind.DOWNLOAD,
        approximateRamMb = 1600
    )

    val scunet = ModelSpec(
        id = "scunet",
        arabicName = "SCUNet",
        purpose = "إزالة تشويش الصور الحقيقية",
        files = listOf(
            ModelFile(
                "scunet_color_real_gan.onnx",
                "https://huggingface.co/Heliosoph/scunet-onnx/resolve/main/scunet_color_real_gan.onnx",
                3_798_249
            ),
            ModelFile(
                "scunet_color_real_gan.onnx.data",
                "https://huggingface.co/Heliosoph/scunet-onnx/resolve/main/scunet_color_real_gan.onnx.data",
                73_138_176
            )
        ),
        kind = ModelFileKind.DOWNLOAD,
        approximateRamMb = 900
    )

    val lama = ModelSpec(
        id = "lama",
        arabicName = "LaMa",
        purpose = "مسح شيء من الصورة",
        files = listOf(
            ModelFile(
                "lama_fp32.onnx",
                "https://huggingface.co/Carve/LaMa-ONNX/resolve/main/lama_fp32.onnx",
                208_044_816
            )
        ),
        kind = ModelFileKind.DOWNLOAD,
        approximateRamMb = 1500
    )

    val colorizer = ModelSpec(
        id = "colorizer",
        arabicName = "Colorizer",
        purpose = "تلوين الصور الأبيض والأسود",
        files = listOf(
            ModelFile(
                "colorizer_siggraph17.onnx",
                "https://github.com/9nndr/wodooh/releases/download/models-v1/colorizer_siggraph17.onnx",
                136_408_490
            )
        ),
        kind = ModelFileKind.DOWNLOAD,
        approximateRamMb = 900
    )

    val all = listOf(realEsrGeneral, realEsrX4Plus, codeFormer, gfpgan, scunet, lama, colorizer)
    fun byId(id: String): ModelSpec? = all.firstOrNull { it.id == id }
}

object ModelStore {

    fun dir(context: Context): File {
        val d = File(context.filesDir, "models")
        if (!d.exists()) d.mkdirs()
        return d
    }

    /** Each model gets its own folder so ONNX external-weights files keep the names the graph expects. */
    fun dirFor(context: Context, spec: ModelSpec): File =
        File(dir(context), spec.id).apply { if (!exists()) mkdirs() }

    fun fileFor(context: Context, spec: ModelSpec, name: String): File = File(dirFor(context, spec), name)

    fun installed(context: Context, spec: ModelSpec): Boolean = when (spec.kind) {
        ModelFileKind.ASSET -> true
        ModelFileKind.DOWNLOAD -> spec.files.all { f ->
            val file = fileFor(context, spec, f.name)
            file.exists() && file.length() > f.sizeBytes * 9 / 10
        }
    }

    fun delete(context: Context, spec: ModelSpec) {
        Ort.close(spec.id)
        dirFor(context, spec).listFiles()?.forEach { it.delete() }
        dirFor(context, spec).delete()
    }

    fun installedBytes(context: Context): Long =
        Models.all.filter { it.kind == ModelFileKind.DOWNLOAD }
            .flatMap { spec -> spec.files.map { fileFor(context, spec, it.name) } }
            .sumOf { if (it.exists()) it.length() else 0L }

    /** Download every file of a model, reporting bytes so far out of the model's total. */
    fun download(context: Context, spec: ModelSpec, onProgress: (Long, Long) -> Unit, isActive: () -> Boolean = { true }) {
        val total = spec.totalBytes
        var done = 0L
        for (f in spec.files) {
            val target = fileFor(context, spec, f.name)
            val existing = if (target.exists()) target.length() else 0L
            if (existing >= f.sizeBytes * 9 / 10) {
                done += existing
                onProgress(done, total)
                continue
            }
            val part = File(target.absolutePath + ".part")
            if (part.exists()) part.delete()
            val conn = URL(f.url).openConnection() as HttpURLConnection
            conn.connectTimeout = 20_000
            conn.readTimeout = 60_000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "Wodooh/2")
            conn.connect()
            if (conn.responseCode !in 200..299) throw IllegalStateException("السيرفر رجّع ${conn.responseCode}")
            var written = 0L
            conn.inputStream.use { input ->
                part.outputStream().use { output ->
                    val buffer = ByteArray(256 * 1024)
                    while (true) {
                        if (!isActive()) { conn.disconnect(); part.delete(); return }
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        written += read
                        onProgress(done + written, total)
                    }
                }
            }
            conn.disconnect()
            if (written < f.sizeBytes * 9 / 10) throw IllegalStateException("التحميل ناقص")
            if (target.exists()) target.delete()
            if (!part.renameTo(target)) throw IllegalStateException("مش قادر أحفظ الموديل")
            done += written
            onProgress(done, total)
        }
    }
}
