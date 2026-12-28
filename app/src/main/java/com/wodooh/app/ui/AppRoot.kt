package com.wodooh.app.ui

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.wodooh.app.BuildConfig
import com.wodooh.app.engine.ImageIo
import com.wodooh.app.engine.SessionStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

private enum class Screen { HOME, EDITOR, MODELS }

@Composable
fun AppRoot() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var screen by remember { mutableStateOf(Screen.HOME) }
    var source by remember { mutableStateOf<Bitmap?>(null) }
    var loading by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf<String?>(null) }
    var captureFile by remember { mutableStateOf<File?>(null) }

    fun open(bitmap: Bitmap) {
        source = bitmap
        SessionStore.clear(context)
        SessionStore.saveSource(context, bitmap)
        screen = Screen.EDITOR
    }

    fun loadUri(uri: Uri) {
        loading = true
        error = null
        scope.launch {
            val bmp = withContext(Dispatchers.IO) { runCatching { ImageIo.decode(context, uri, 4096) } }
            loading = false
            bmp.onSuccess { open(it) }.onFailure { error = it.message ?: "مش قادر أفتح الصورة" }
        }
    }

    // restore whatever he was doing before the app was closed or killed
    LaunchedEffect(Unit) {
        val restored = withContext(Dispatchers.IO) { SessionStore.loadSource(context) }
        if (restored != null) {
            source = restored
            screen = Screen.EDITOR
        } else if (BuildConfig.DEBUG) {
            runCatching {
                val sample = File(context.cacheDir, "captures/sample.jpg")
                if (!sample.exists() || sample.length() == 0L) {
                    sample.parentFile?.mkdirs()
                    context.assets.open("sample.jpg").use { input ->
                        sample.outputStream().use { output -> input.copyTo(output) }
                    }
                }
                loadUri(FileProvider.getUriForFile(context, context.packageName + ".fileprovider", sample))
            }
        }
    }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val file = captureFile
        if (ok && file != null && file.length() > 0) {
            loadUri(FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file))
        }
    }
    val pickLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) loadUri(uri)
    }

    val share: (Uri) -> Unit = { uri ->
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { context.startActivity(Intent.createChooser(intent, "مشاركة")) }
    }

    when (screen) {
        Screen.HOME -> HomeScreen(
            busy = loading,
            error = error,
            onCamera = {
                val file = ImageIo.newCaptureFile(context)
                captureFile = file
                cameraLauncher.launch(FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file))
            },
            onGallery = {
                pickLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            onShare = share,
            onModels = { screen = Screen.MODELS }
        )

        Screen.MODELS -> {
            BackHandler { screen = if (source != null) Screen.EDITOR else Screen.HOME }
            ModelsScreen(onBack = { screen = if (source != null) Screen.EDITOR else Screen.HOME })
        }

        Screen.EDITOR -> {
            val current = source
            if (current == null) {
                screen = Screen.HOME
            } else {
                BackHandler { screen = Screen.HOME }
                EditorScreen(
                    source = current,
                    onBack = { screen = Screen.HOME },
                    onNewPhoto = {
                        SessionStore.clear(context)
                        source = null
                        screen = Screen.HOME
                    },
                    onModels = { screen = Screen.MODELS },
                    onShare = share
                )
            }
        }
    }
}
