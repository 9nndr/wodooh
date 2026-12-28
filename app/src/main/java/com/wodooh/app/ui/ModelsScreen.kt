package com.wodooh.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.TextButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.wodooh.app.engine.ModelFileKind
import com.wodooh.app.engine.Online
import com.wodooh.app.engine.Secrets
import com.wodooh.app.engine.ModelSpec
import com.wodooh.app.engine.ModelStore
import com.wodooh.app.engine.Models
import com.wodooh.app.engine.Ort
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
fun ModelsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var tick by remember { mutableIntStateOf(0) }
    var activeId by remember { mutableStateOf<String?>(null) }
    var progress by remember { mutableIntStateOf(0) }
    var error by remember { mutableStateOf<String?>(null) }

    Column(
        modifier = Modifier.fillMaxSize().background(Palette.paper).safeDrawingPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 6.dp, end = 16.dp, top = 4.dp, bottom = 6.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع", tint = Palette.ink)
            }
            Text("الموديلات", style = MaterialTheme.typography.titleLarge, color = Palette.ink)
        }

        Column(Modifier.padding(horizontal = 18.dp)) {
            Text(
                "الموديلات الصغيرة جوه التطبيق. التقيلة بتتحمّل مرة واحدة وبعدها بتشتغل من غير إنترنت.",
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.muted
            )
            Spacer(Modifier.height(8.dp))
            Text(
                "المحمّل: ${ModelStore.installedBytes(context) / (1024 * 1024)} ميجا على الجهاز",
                style = MaterialTheme.typography.labelSmall,
                color = Palette.muted
            )
            Spacer(Modifier.height(12.dp))
            Box(Modifier.fillMaxWidth().height(1.dp).background(Palette.line))
        }

        LazyColumn(Modifier.fillMaxWidth().weight(1f).padding(horizontal = 18.dp)) {
            item {
                Text(
                    "سحابي (اختياري)",
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.muted,
                    modifier = Modifier.padding(top = 12.dp, bottom = 8.dp)
                )
            }
            item {
                ProviderCard(
                    name = Online.HF_TOKEN,
                    title = "Hugging Face",
                    hint = "توكن مجاني من huggingface.co/settings/tokens. الحساب المجاني بيديك رصيد استدعاءات شهري، ومفيش كارت مطلوب. الأداة المجانية: قص الخلفية.",
                    tick = tick,
                    onChanged = { tick++ }
                )
                Spacer(Modifier.height(10.dp))
                ProviderCard(
                    name = Online.REPLICATE_TOKEN,
                    title = "Replicate",
                    hint = "التوكن من replicate.com/account/api-tokens. ريبليكيت محتاج كارت للاستخدام الحقيقي، فمن غير كارت الاستدعاءات مش هتشتغل.",
                    tick = tick,
                    onChanged = { tick++ }
                )
                Spacer(Modifier.height(16.dp))
                Text(
                    "موديلات على الجهاز",
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.muted,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
            }
            items(Models.all) { spec ->
                    ModelRow(
                        spec = spec,
                        installed = ModelStore.installed(context, spec),
                        downloading = activeId == spec.id,
                        progress = progress,
                        onDownload = {
                            activeId = spec.id
                            progress = 0
                            error = null
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) {
                                        ModelStore.download(context, spec, { done, total ->
                                            progress = ((done * 100) / total.coerceAtLeast(1)).toInt()
                                        }, { true })
                                    }
                                    tick++
                                } catch (t: Throwable) {
                                    error = t.message ?: "فشل التحميل"
                                } finally {
                                    activeId = null
                                }
                            }
                        },
                        onDelete = {
                            ModelStore.delete(context, spec)
                            Ort.close(spec.id)
                            tick++
                        }
                    )
                    Spacer(Modifier.height(10.dp))
            }
            item {
                error?.let {
                    Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.accent)
                    Spacer(Modifier.height(10.dp))
                }
                Text(
                    "كل موديل شغال على الجهاز. التحميل بيستخدم الإنترنت مرة واحدة بس.",
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.muted
                )
                Spacer(Modifier.height(20.dp))
            }
        }
    }
}

@Composable
private fun ModelRow(
    spec: ModelSpec,
    installed: Boolean,
    downloading: Boolean,
    progress: Int,
    onDownload: () -> Unit,
    onDelete: () -> Unit
) {
    Surface(
        color = Palette.surface,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, Palette.line),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(spec.arabicName, style = MaterialTheme.typography.titleLarge, color = Palette.ink)
                    Text(spec.purpose, style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
                    Spacer(Modifier.height(2.dp))
                    Text(
                        if (spec.kind == ModelFileKind.ASSET) "جوه التطبيق · ${spec.sizeLabel}"
                        else "تحميل ${spec.sizeLabel} · بيشتغل offline بعد التحميل",
                        style = MaterialTheme.typography.labelSmall,
                        color = Palette.muted
                    )
                }
                Spacer(Modifier.width(10.dp))
                when {
                    spec.kind == ModelFileKind.ASSET -> Text("جاهز", style = MaterialTheme.typography.labelSmall, color = Palette.muted)
                    installed -> OutlinedButton(
                        onClick = onDelete,
                        shape = RoundedCornerShape(3.dp),
                        border = BorderStroke(1.dp, Palette.ink)
                    ) { Text("حذف", style = MaterialTheme.typography.labelSmall, color = Palette.ink) }
                    else -> Button(
                        onClick = onDownload,
                        enabled = !downloading,
                        shape = RoundedCornerShape(3.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Palette.accent, contentColor = Color(0xFFFFFBF6))
                    ) { Text(if (downloading) "$progress%" else "تحميل", style = MaterialTheme.typography.labelSmall) }
                }
            }
            if (downloading) {
                Spacer(Modifier.height(8.dp))
                LinearProgressIndicator(
                    progress = { progress / 100f },
                    modifier = Modifier.fillMaxWidth(),
                    color = Palette.accent,
                    trackColor = Palette.line
                )
            }
        }
    }
}

@Composable
private fun ProviderCard(
    name: String,
    title: String,
    hint: String,
    tick: Int,
    onChanged: () -> Unit
) {
    val context = LocalContext.current
    var draft by remember { mutableStateOf("") }
    val saved = remember(tick) { Secrets.masked(context, name) }
    Surface(
        color = Palette.surface,
        shape = RoundedCornerShape(6.dp),
        border = BorderStroke(1.dp, Palette.line),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.titleLarge, color = Palette.ink)
            Spacer(Modifier.height(4.dp))
            Text(hint, style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
            Spacer(Modifier.height(10.dp))
            if (saved != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("متوصّل · $saved", style = MaterialTheme.typography.bodyMedium, color = Palette.ink)
                    Spacer(Modifier.weight(1f))
                    TextButton(onClick = { Secrets.clear(context, name); onChanged() }) {
                        Text("مسح", style = MaterialTheme.typography.labelSmall, color = Palette.accent)
                    }
                }
            } else {
                OutlinedTextField(
                    value = draft,
                    onValueChange = { draft = it },
                    singleLine = true,
                    label = { Text("التوكن") },
                    visualTransformation = PasswordVisualTransformation(),
                    modifier = Modifier.fillMaxWidth()
                )
                Spacer(Modifier.height(8.dp))
                Button(
                    onClick = {
                        if (draft.isNotBlank()) {
                            Secrets.save(context, name, draft.trim())
                            draft = ""
                            onChanged()
                        }
                    },
                    enabled = draft.isNotBlank(),
                    shape = RoundedCornerShape(3.dp),
                    colors = ButtonDefaults.buttonColors(containerColor = Palette.accent, contentColor = Color(0xFFFFFBF6))
                ) { Text("احفظ", style = MaterialTheme.typography.labelSmall) }
            }
        }
    }
}
