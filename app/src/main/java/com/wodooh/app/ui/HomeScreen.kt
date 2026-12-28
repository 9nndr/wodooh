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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.LaunchedEffect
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
fun HomeScreen(onCamera: () -> Unit, onGallery: () -> Unit, onShare: (Uri) -> Unit) {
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
        Spacer(Modifier.height(24.dp))

        Text(
            "التفاصيل اللي شفتها بعينك، ترجع للصورة.",
            style = MaterialTheme.typography.headlineSmall,
            color = Palette.ink
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "موديل AI بيشتغل جوه التطبيق: بيشيل التشويش، يرجّع التفاصيل، ويظبط اللون. من غير رفع ولا حساب.",
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.muted
        )

        Spacer(Modifier.height(26.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            ActionTile(
                icon = Icons.Rounded.PhotoCamera,
                label = "كاميرا",
                hint = "صورة جديدة",
                modifier = Modifier.weight(1f),
                onClick = onCamera
            )
            ActionTile(
                icon = Icons.Rounded.PhotoLibrary,
                label = "المعرض",
                hint = "اختار صورة",
                modifier = Modifier.weight(1f),
                onClick = onGallery
            )
        }

        Spacer(Modifier.height(30.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("آخر النتائج", style = MaterialTheme.typography.labelSmall, color = Palette.muted)
            Spacer(Modifier.weight(1f))
            if (recents.isNotEmpty()) {
                Text("${recents.size}", style = MaterialTheme.typography.labelSmall, color = Palette.muted)
            }
        }
        Spacer(Modifier.height(12.dp))
        if (recents.isEmpty()) {
            Text("لسه مفيش صور اتحسنت.", style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
        } else {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                items(recents) { uri ->
                    RecentThumb(uri = uri, onClick = { onShare(uri) })
                }
            }
        }

        Spacer(Modifier.weight(1f))
        Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.line))
        Spacer(Modifier.height(12.dp))
        Text(
            "المعالجة كلها على جهازك. مفيش إنترنت، مفيش حساب، مفيش حد استخدام.",
            style = MaterialTheme.typography.bodyMedium,
            color = Palette.muted
        )
        Spacer(Modifier.height(4.dp))
        Text(
            "الموديل: Real-ESRGAN x4 · 4.9 ميجا جوه التطبيق",
            style = MaterialTheme.typography.labelSmall,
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
        modifier = modifier.height(146.dp),
        color = Palette.surface,
        shape = RoundedCornerShape(6.dp),
        border = androidx.compose.foundation.BorderStroke(1.dp, Palette.line),
        onClick = onClick
    ) {
        Column(
            modifier = Modifier.fillMaxSize().padding(16.dp),
            verticalArrangement = Arrangement.SpaceBetween
        ) {
            Icon(icon, contentDescription = null, tint = Palette.accent, modifier = Modifier.size(26.dp))
            Column {
                Text(label, style = MaterialTheme.typography.titleLarge, color = Palette.ink)
                Spacer(Modifier.height(2.dp))
                Text(hint, style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
            }
        }
    }
}

@Composable
private fun RecentThumb(uri: Uri, onClick: () -> Unit) {
    val context = LocalContext.current
    val bitmap by produceState<Bitmap?>(initialValue = null, uri) {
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
