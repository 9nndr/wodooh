package com.wodooh.app.engine

import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context

object Ort {
    private val env: OrtEnvironment by lazy { OrtEnvironment.getEnvironment() }
    private val sessions = HashMap<String, OrtSession>()

    fun environment(): OrtEnvironment = env

    @Synchronized
    fun session(context: Context, spec: ModelSpec): OrtSession {
        sessions[spec.id]?.let { return it }
        val opts = OrtSession.SessionOptions()
        opts.setIntraOpNumThreads(Runtime.getRuntime().availableProcessors().coerceIn(2, 4))
        opts.setOptimizationLevel(
            if (spec.disableGraphOptimisations) OrtSession.SessionOptions.OptLevel.NO_OPT
            else OrtSession.SessionOptions.OptLevel.ALL_OPT
        )
        try {
            opts.addXnnpack(mapOf("intra_op_num_threads" to "4"))
        } catch (t: Throwable) {
            // runtime without XNNPACK: the default CPU kernels still work
        }
        val session = when (spec.kind) {
            ModelFileKind.ASSET -> env.createSession(
                context.applicationContext.assets.open("model.onnx").use { it.readBytes() },
                opts
            )
            ModelFileKind.DOWNLOAD -> env.createSession(
                ModelStore.fileFor(context, spec, spec.files[0].name).absolutePath,
                opts
            )
        }
        sessions[spec.id] = session
        return session
    }

    @Synchronized
    fun close(id: String) {
        sessions.remove(id)?.close()
    }

    @Synchronized
    fun closeAll() {
        sessions.values.forEach { runCatching { it.close() } }
        sessions.clear()
    }
}
