package com.wodooh.app.engine

import android.content.Context
import android.graphics.Bitmap

enum class EnhanceMode { AI, FAST }

enum class Strength(val factor: Float) {
    LIGHT(0.6f),
    NORMAL(1f),
    STRONG(1.45f)
}

object Enhance {
    /** Long side the model works at. Output is 4x that, capped to keep a phone's memory sane. */
    const val AI_WORK_SIDE = 896

    fun run(
        context: Context,
        source: Bitmap,
        mode: EnhanceMode,
        strength: Strength,
        isActive: () -> Boolean = { true },
        onProgress: (Int) -> Unit = {}
    ): Bitmap {
        return when (mode) {
            EnhanceMode.AI -> {
                val raw = AiUpscaler.upscale(context, source, AI_WORK_SIDE, isActive, onProgress)
                val balanced = FastPass.colourBalance(raw, strength.factor)
                if (balanced !== raw) raw.recycle()
                balanced
            }
            EnhanceMode.FAST -> FastPass.enhance(source, strength.factor)
        }
    }
}
