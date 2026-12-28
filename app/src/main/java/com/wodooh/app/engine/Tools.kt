package com.wodooh.app.engine

import android.content.Context
import android.graphics.Bitmap

enum class ToolKind { MODEL, FACE, INPAINT, PIPELINE, ONLINE }

data class Tool(
    val id: String,
    val title: String,
    val subtitle: String,
    val kind: ToolKind,
    val modelId: String?,
    val alternativeModelId: String? = null,
    val needsMask: Boolean = false,
    val provider: String? = null
) {
    val model: ModelSpec? get() = modelId?.let { Models.byId(it) }
    val alternativeModel: ModelSpec? get() = alternativeModelId?.let { Models.byId(it) }
}

object Tools {

    val enhance = Tool(
        id = "enhance",
        title = "تحسين",
        subtitle = "تشويش وتفاصيل ولون",
        kind = ToolKind.MODEL,
        modelId = Models.realEsrGeneral.id
    )
    val upscale = Tool(
        id = "upscale",
        title = "تكبير ×4",
        subtitle = "حجم أكبر بنفس اللون",
        kind = ToolKind.MODEL,
        modelId = Models.realEsrGeneral.id
    )
    val upscalePlus = Tool(
        id = "upscale-plus",
        title = "تكبير قوي",
        subtitle = "Real-ESRGAN x4plus",
        kind = ToolKind.MODEL,
        modelId = Models.realEsrX4Plus.id
    )
    val denoise = Tool(
        id = "denoise",
        title = "إزالة التشويش",
        subtitle = "SCUNet",
        kind = ToolKind.MODEL,
        modelId = Models.scunet.id
    )
    val face = Tool(
        id = "face",
        title = "ترميم الوجوه",
        subtitle = "CodeFormer",
        kind = ToolKind.FACE,
        modelId = Models.codeFormer.id,
        alternativeModelId = Models.gfpgan.id
    )
    val erase = Tool(
        id = "erase",
        title = "مسح شيء",
        subtitle = "LaMa",
        kind = ToolKind.INPAINT,
        modelId = Models.lama.id,
        needsMask = true
    )
    val colorize = Tool(
        id = "colorize",
        title = "تلوين",
        subtitle = "أبيض وأسود إلى ألوان",
        kind = ToolKind.MODEL,
        modelId = Models.colorizer.id
    )
    val colour = Tool(
        id = "colour",
        title = "تحسين الألوان",
        subtitle = "توازن ولون، بدون موديل",
        kind = ToolKind.PIPELINE,
        modelId = null
    )
    val contrast = Tool(
        id = "contrast",
        title = "تباين ووضوح",
        subtitle = "بدون موديل",
        kind = ToolKind.PIPELINE,
        modelId = null
    )
    val upscale16 = Tool(
        id = "upscale16",
        title = "تكبير خارق",
        subtitle = "×16 للصور الصغيرة",
        kind = ToolKind.MODEL,
        modelId = Models.realEsrGeneral.id
    )
    val cinematic = Tool(
        id = "cinematic",
        title = "سينمائي",
        subtitle = "لون وتباين قوي",
        kind = ToolKind.PIPELINE,
        modelId = null
    )
    val dehaze = Tool(
        id = "dehaze",
        title = "إزالة الضباب",
        subtitle = "بدون موديل",
        kind = ToolKind.PIPELINE,
        modelId = null
    )

    val hfOnline = Tool(
        id = "hf-online",
        title = "تحسين سحابي",
        subtitle = "Hugging Face · محتاج نت وتوكن",
        kind = ToolKind.ONLINE,
        modelId = null,
        provider = Online.HF_TOKEN
    )
    val replicateOnline = Tool(
        id = "replicate-online",
        title = "ترميم سحابي",
        subtitle = "Replicate · محتاج نت وتوكن",
        kind = ToolKind.ONLINE,
        modelId = null,
        provider = Online.REPLICATE_TOKEN
    )

    val all = listOf(
        enhance, upscale, upscale16, upscalePlus, denoise, face, erase, colorize,
        colour, cinematic, contrast, dehaze, hfOnline, replicateOnline
    )

    fun byId(id: String?): Tool = all.firstOrNull { it.id == id } ?: enhance

    suspend fun run(
        context: Context,
        tool: Tool,
        model: ModelSpec?,
        src: Bitmap,
        mask: Bitmap?,
        strength: Float,
        isActive: () -> Boolean,
        onProgress: (Int) -> Unit
    ): Bitmap {
        return when (tool.kind) {
            ToolKind.PIPELINE -> when (tool.id) {
                "colour" -> Pipelines.colour(src, strength)
                "contrast" -> Pipelines.contrast(src, strength)
                "dehaze" -> Pipelines.dehaze(src, strength)
                "cinematic" -> Pipelines.cinematic(src, strength)
                else -> src.copy(Bitmap.Config.ARGB_8888, false)
            }
            ToolKind.FACE -> {
                val spec = model ?: throw IllegalStateException("موديل الوجوه مش متحمّل")
                FaceEngine.restore(context, spec, src, isActive, onProgress)
            }
            ToolKind.INPAINT -> {
                val spec = model ?: throw IllegalStateException("موديل المسح مش متحمّل")
                val m = mask ?: throw IllegalStateException("ارسم على الجزء اللي عايز تمسحه")
                InpaintEngine.run(context, spec, src, m, isActive, onProgress)
            }
            ToolKind.ONLINE -> when (tool.provider) {
                Online.HF_TOKEN -> Online.huggingFace(context, src, onProgress)
                Online.REPLICATE_TOKEN -> Online.replicate(context, src, onProgress)
                else -> throw IllegalStateException("مزوّد غير معروف")
            }
            ToolKind.MODEL -> {
                val spec = model ?: throw IllegalStateException("الموديل مش متحمّل")
                when (tool.id) {
                    "denoise" -> {
                        val s = Ort.session(context, spec)
                        Tiled.run(s, "image", src, 1, 256, 16, 1024, isActive, onProgress)
                    }
                    "colorize" -> ColorizeEngine.run(context, spec, src, isActive, onProgress)
                    "upscale16" -> {
                        // two passes of the 4x model: for small photos only, and the second pass
                        // must not be downscaled back, so its work side is the whole first result
                        val side = maxOf(src.width, src.height)
                        if (side > 256) throw IllegalStateException("الأداة دي للصور الصغيرة (٢٥٦ بكسل أو أقل). استخدم تكبير ×4.")
                        val s = Ort.session(context, spec)
                        val first = Tiled.run(s, "input", src, 4, 256, 24, 896, isActive) { onProgress(it / 2) }
                        val second = Tiled.run(s, "input", first, 4, 256, 24, 4096, isActive) { onProgress(50 + it / 2) }
                        if (second !== first) first.recycle()
                        second
                    }
                    "enhance" -> {
                        val s = Ort.session(context, spec)
                        val raw = Tiled.run(s, "input", src, 4, 256, 24, 896, isActive, onProgress)
                        val balanced = FastPass.colourBalance(raw, strength)
                        if (balanced !== raw) raw.recycle()
                        balanced
                    }
                    else -> {
                        val s = Ort.session(context, spec)
                        Tiled.run(s, "input", src, 4, 256, 24, 896, isActive, onProgress)
                    }
                }
            }
        }
    }
}
