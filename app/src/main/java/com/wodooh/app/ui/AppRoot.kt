package com.wodooh.app.ui

import android.content.Intent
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.FileProvider
import com.wodooh.app.BuildConfig
import com.wodooh.app.engine.ImageIo
import java.io.File

@Composable
fun AppRoot() {
    val context = LocalContext.current
    var sourceUri by remember { mutableStateOf<Uri?>(null) }
    var captureFile by remember { mutableStateOf<File?>(null) }

    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val file = captureFile
        if (ok && file != null && file.length() > 0) {
            sourceUri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        }
    }
    val pickLauncher = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null) sourceUri = uri
    }

    val openCamera: () -> Unit = {
        val file = ImageIo.newCaptureFile(context)
        captureFile = file
        val uri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", file)
        cameraLauncher.launch(uri)
    }
    val openGallery: () -> Unit = {
        pickLauncher.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
    }
    val share: (Uri) -> Unit = { uri ->
        val intent = Intent(Intent.ACTION_SEND).apply {
            type = "image/jpeg"
            putExtra(Intent.EXTRA_STREAM, uri)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
        runCatching { context.startActivity(Intent.createChooser(intent, "مشاركة")) }
    }

    // Debug builds only: the debug APK bundles a sample photo, copies it into the cache and
    // opens it through the same FileProvider URI path a picked photo takes, so the emulator
    // run exercises the real decode code instead of a shortcut.
    LaunchedEffect(Unit) {
        if (BuildConfig.DEBUG && sourceUri == null) {
            runCatching {
                val sample = File(context.cacheDir, "captures/sample.jpg")
                if (!sample.exists() || sample.length() == 0L) {
                    sample.parentFile?.mkdirs()
                    context.assets.open("sample.jpg").use { input ->
                        sample.outputStream().use { output -> input.copyTo(output) }
                    }
                }
                sourceUri = FileProvider.getUriForFile(context, context.packageName + ".fileprovider", sample)
            }
        }
    }

    val current = sourceUri
    if (current == null) {
        HomeScreen(onCamera = openCamera, onGallery = openGallery, onShare = share)
    } else {
        BackHandler { sourceUri = null }
        EditorScreen(uri = current, onBack = { sourceUri = null }, onShare = share)
    }
}
