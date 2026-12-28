package com.wodooh.app.ui

import android.graphics.Bitmap
import android.net.Uri
import android.util.Size
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.wodooh.app.engine.History
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@Composable
fun HomeScreen(
    busy: Boolean,
    error: String?,
    onCamera: () -> Unit,
    onGallery: () -> Unit,
    onShare: (Uri) -> Unit,
    onModels: () -> Unit
) {
    val context = LocalContext.current
    var recents by remember { mutableStateOf(History.load(context)) }
    LaunchedEffect(Unit) { recents = History.load(context) }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.paper)
            .safeDrawingPadding()
            .padding(horizontal = 22.dp)
    ) {
        Spacer(Modifier.height(16.dp))
        Row(verticalAlignment = Alignment.Bottom) {
            Text("وضوح", style = MaterialTheme.typography.displaySmall, color = Palette.ink)
            Spacer(Modifier.weight(1f))
            Text("WODOOH", style = MaterialTheme.typography.labelSmall, color = Palette.muted)
        }
        Spacer(Modifier.height(16.dp))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.line))
        Spacer(Modifier.height(22.dp))

        Text(
            "أدوات حقيقية، موديلات حقيقية، والمعالجة على جهازك.",
            style = MaterialTheme.typography.headlineSmall,
            color = Palette.ink
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "تحسين، تكبير، ترميم وجوه، إزالة تشويش، مسح أشياء، تلوين، ضباب، ألوان وتباين. تختار الأداة بنفسك. وفي أدوات أونلاين اختيارية بتوكن مجاني.",
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.muted
        )

        Spacer(Modifier.height(22.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionTile(Icons.Rounded.PhotoCamera, "كاميرا", "صورة جديدة", Modifier.weight(1f), onCamera)
            ActionTile(Icons.Rounded.PhotoLibrary, "المعرض", "اختار صورة", Modifier.weight(1f), onGallery)
        }

        if (busy) {
            Spacer(Modifier.height(16.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                CircularProgressIndicator(modifier = Modifier.size(16.dp), color = Palette.accent, strokeWidth = 2.dp)
                Spacer(Modifier.size(10.dp))
                Text("بفتح الصورة…", style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
            }
        }
        error?.let {
            Spacer(Modifier.height(12.dp))
            Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.accent)
        }

        Spacer(Modifier.height(22.dp))
        Surface(
            modifier = Modifier.fillMaxWidth(),
            color = Palette.surface,
            shape = RoundedCornerShape(6.dp),
            border = androidx.compose.foundation.BorderStroke(1.dp, Palette.line),
            onClick = onModels
        ) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("الموديلات", style = MaterialTheme.typography.titleLarge, color = Palette.ink)
                    Text(
                        "نزّل الموديلات التقيلة مرة واحدة، وبعدها كلها offline",
                        style = MaterialTheme.typography.bodyMedium,
                        color = Palette.muted
                    )
                }
                Text("›", style = MaterialTheme.typography.headlineSmall, color = Palette.accent)
            }
        }

        Spacer(Modifier.height(24.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("آخر النتائج", style = MaterialTheme.typography.labelSmall, color = Palette.muted)
            Spacer(Modifier.weight(1f))
            if (recents.isNotEmpty()) Text("${recents.size}", style = MaterialTheme.typography.labelSmall, color = Palette.muted)
        }
        Spacer(Modifier.height(12.dp))
        if (recents.isEmpty()) {
            Text("لسه مفيش صور اتحسنت.", style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(recents) { uri -> RecentThumb(uri) { onShare(uri) } }
            }
        }

        Spacer(Modifier.weight(1f))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.line))
        Spacer(Modifier.height(12.dp))
        Text(
            "المعالجة على جهازك. الإنترنت لتحميل الموديلات مرة واحدة، وأونلاين بس لو اخترت أداة أونلاين.",
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.muted
        )
        Spacer(Modifier.height(18.dp))
    }
}

@Composable
private fun ActionTile(
    icon: ImageVector,
    label: String,
    hint: String,
    modifier: Modifier = Modifier,
    onClick: () -> Unit
) {
    Surface(
        modifier = modifier.height(132.dp),
        color = Palette.surface,
        shape = RoundedCornerShape(6.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Palette.line),
        onClick = onClick
    ) {
        Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.SpaceBetween) {
            Icon(icon, contentDescription = null, tint = Palette.accent, modifier = Modifier.size(24.dp))
            Column {
                Text(label, style = MaterialTheme.typography.titleLarge, color = Palette.ink)
                Text(hint, style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
            }
        }
    }
}

@Composable
private fun RecentThumb(uri: Uri, onClick: () -> Unit) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(null, uri) {
        value = withContext(Dispatchers.IO) {
            runCatching { context.contentResolver.loadThumbnail(uri, Size(320, 320), null) }.getOrNull()
        }
    }
    Box(
        modifier = Modifier
            .size(94.dp)
            .clip(RoundedCornerShape(4.dp))
            .background(Palette.line)
            .clickable(onClick = onClick)
    ) {
        bitmap?.let {
            Image(
                bitmap = it.asImageBitmap(),
                contentDescription = null,
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize()
            )
        }
    }
}
