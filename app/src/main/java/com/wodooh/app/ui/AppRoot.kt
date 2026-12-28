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

    // Debug builds only: the debug APK bundles a sample photo and opens it straight away,
    // so an emulator run can exercise the whole pipeline without any file plumbing.
    var sample by remember { mutableStateOf<android.graphics.Bitmap?>(null) }
    LaunchedEffect(Unit) {
        if (BuildConfig.DEBUG && sourceUri == null && sample == null) {
            runCatching {
                context.assets.open("sample.jpg").use { android.graphics.BitmapFactory.decodeStream(it) }
            }.onSuccess { if (it != null) sample = it }
        }
    }

    val current = sourceUri
    val sampleBitmap = sample
    if (current == null && sampleBitmap == null) {
        HomeScreen(onCamera = openCamera, onGallery = openGallery, onShare = share)
    } else {
        BackHandler { sourceUri = null; sample = null }
        EditorScreen(
            uri = current,
            initial = sampleBitmap,
            onBack = { sourceUri = null; sample = null },
            onShare = share
        )
    }
}
