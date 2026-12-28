package com.wodooh.app.ui

import android.graphics.Bitmap
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Paint as AndroidPaint
import android.content.ClipData
import android.content.Context
import android.content.ClipboardManager
import android.net.Uri
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import com.wodooh.app.engine.CloudError
import com.wodooh.app.engine.History
import com.wodooh.app.engine.ImageIo
import com.wodooh.app.engine.ModelSpec
import com.wodooh.app.engine.ModelStore
import com.wodooh.app.engine.Models
import com.wodooh.app.engine.Online
import com.wodooh.app.engine.Secrets
import com.wodooh.app.engine.SessionStore
import com.wodooh.app.engine.Tool
import com.wodooh.app.engine.ToolKind
import com.wodooh.app.engine.Tools
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun EditorScreen(
    source: Bitmap,
    onBack: () -> Unit,
    onNewPhoto: () -> Unit,
    onModels: () -> Unit,
    onShare: (Uri) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var tool by remember { mutableStateOf(Tools.enhance) }
    var modelOverride by remember { mutableStateOf<ModelSpec?>(null) }
    var strength by remember { mutableFloatStateOf(1f) }
    var result by remember { mutableStateOf<Bitmap?>(null) }
    var split by remember { mutableFloatStateOf(0.5f) }
    var busy by remember { mutableStateOf(false) }
    var progress by remember { mutableIntStateOf(-1) }
    var error by remember { mutableStateOf<String?>(null) }
    var cloudError by remember { mutableStateOf<CloudError?>(null) }
    var notice by remember { mutableStateOf<String?>(null) }
    var savedUri by remember { mutableStateOf<Uri?>(null) }
    var elapsed by remember { mutableLongStateOf(0L) }
    var downloading by remember { mutableStateOf(false) }
    var downloadProgress by remember { mutableIntStateOf(0) }
    var installedTick by remember { mutableIntStateOf(0) }
    var job by remember { mutableStateOf<Job?>(null) }
    var maskVersion by remember { mutableIntStateOf(0) }

    val maskBmp = remember(source) { Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888) }
    val activeModel: ModelSpec? = modelOverride ?: tool.model

    LaunchedEffect(Unit) {
        val st = SessionStore.loadState(context)
        tool = Tools.byId(st.toolId)
        modelOverride = st.modelId?.let { Models.byId(it) }
        strength = st.strength
        split = st.split
        elapsed = st.elapsedMs
        savedUri = st.savedUri?.let { Uri.parse(it) }
        if (st.hasResult) result = withContext(Dispatchers.IO) { SessionStore.loadResult(context) }
        val m = withContext(Dispatchers.IO) { SessionStore.loadMask(context) }
        if (m != null) {
            AndroidCanvas(maskBmp).drawBitmap(m, 0f, 0f, null)
            maskVersion++
        }
    }

    fun persist(hasResult: Boolean) {
        SessionStore.saveState(
            context,
            com.wodooh.app.engine.SessionState(
                toolId = tool.id,
                modelId = activeModel?.id,
                strength = strength,
                split = split,
                savedUri = savedUri?.toString(),
                hasResult = hasResult,
                elapsedMs = elapsed
            )
        )
    }

    fun apply() {
        val spec = activeModel
        if (tool.kind != ToolKind.PIPELINE && spec != null && !ModelStore.installed(context, spec)) return
        job?.cancel()
        busy = true
        error = null
        cloudError = null
        notice = null
        savedUri = null
        progress = if (tool.kind == ToolKind.PIPELINE) -1 else 0
        val started = System.currentTimeMillis()
        val useMask = if (tool.needsMask) maskBmp else null
        job = scope.launch {
            try {
                val out = withContext(Dispatchers.Default) {
                    Tools.run(context, tool, spec, source, useMask, strength, { isActive }) { p -> progress = p }
                }
                result = out
                elapsed = System.currentTimeMillis() - started
                split = 0.5f
                withContext(Dispatchers.IO) { SessionStore.saveResult(context, out) }
                persist(true)
                if (tool.id == "hf-online") {
                    notice = "الخلفية اتشالت. الحفظ بيطلع PNG بخلفية شفافة."
                }
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                if (t is CloudError) cloudError = t else error = t.message ?: t.toString()
            } finally {
                busy = false
                progress = -1
            }
        }
    }

    fun download(spec: ModelSpec) {
        downloading = true
        downloadProgress = 0
        error = null
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    ModelStore.download(context, spec, { done, total ->
                        downloadProgress = ((done * 100) / total.coerceAtLeast(1)).toInt()
                    }, { true })
                }
                installedTick++
                notice = "الموديل اتحمّل. جاهز يشتغل offline."
            } catch (t: Throwable) {
                error = t.message ?: "فشل التحميل"
            } finally {
                downloading = false
            }
        }
    }

    fun save() {
        val bmp = result ?: return
        scope.launch {
            try {
                val saved = withContext(Dispatchers.IO) { ImageIo.saveToGallery(context, bmp) }
                savedUri = saved
                History.add(context, saved)
                persist(true)
                notice = "اتحفظت في المعرض · Pictures/Wodooh"
            } catch (t: Throwable) {
                error = t.message ?: "فشل الحفظ"
            }
        }
    }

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
            Text("وضوح", style = MaterialTheme.typography.titleLarge, color = Palette.ink)
            Spacer(Modifier.weight(1f))
            Text(
                "الموديلات",
                style = MaterialTheme.typography.labelSmall,
                color = Palette.accent,
                modifier = Modifier.padding(8.dp).background(Palette.paper)
            )
            IconButton(onClick = onModels) {
                Text("›", style = MaterialTheme.typography.titleLarge, color = Palette.accent)
            }
        }

        Box(Modifier.fillMaxWidth().weight(1f).background(Palette.dark)) {
            BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                val aspect = source.width.toFloat() / source.height.toFloat()
                var boxW = maxWidth
                var boxH = maxWidth / aspect
                if (boxH > maxHeight) {
                    boxH = maxHeight
                    boxW = maxHeight * aspect
                }
                Box(Modifier.size(boxW, boxH)) {
                    val res = result
                    if (res == null) {
                        Canvas(Modifier.fillMaxSize()) {
                            val img = source.asImageBitmap()
                            drawImage(img, dstSize = IntSize(size.width.toInt(), size.height.toInt()), filterQuality = FilterQuality.Medium)
                        }
                    } else {
                        CompareStage(before = source, after = res, split = split, onSplit = { split = it; persist(true) })
                        StageLabel("قبل", Modifier.align(Alignment.BottomEnd).padding(12.dp))
                        StageLabel("بعد", Modifier.align(Alignment.BottomStart).padding(12.dp))
                    }
                    if (tool.needsMask) {
                        MaskOverlay(
                            mask = maskBmp,
                            version = maskVersion,
                            source = source,
                            onPaint = { maskVersion++ },
                            modifier = Modifier.fillMaxSize()
                        )
                    }
                }
            }

            if (busy) {
                Box(Modifier.fillMaxSize().background(Color(0x66000000)), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        if (progress >= 0) {
                            Text("$progress%", style = MaterialTheme.typography.displaySmall, color = Color.White)
                            Spacer(Modifier.height(10.dp))
                            LinearProgressIndicator(
                                progress = { progress / 100f },
                                modifier = Modifier.width(180.dp),
                                color = Palette.accent,
                                trackColor = Color(0x44FFFFFF)
                            )
                        } else {
                            CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
                        }
                        Spacer(Modifier.height(10.dp))
                        Text("شغال على الجهاز", style = MaterialTheme.typography.bodyMedium, color = Color(0xFFEDE8DC))
                    }
                }
            }
        }

        Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp)) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(Tools.all) { t ->
                    ToolChip(
                        tool = t,
                        selected = t.id == tool.id,
                        installed = t.model == null || ModelStore.installed(context, t.model!!),
                        onClick = {
                            tool = t
                            modelOverride = null
                            error = null
                            notice = null
                            persist(result != null)
                        }
                    )
                }
            }

            Spacer(Modifier.height(10.dp))

            val spec = activeModel
            if (tool.kind == ToolKind.ONLINE) {
                val provider = tool.provider
                val connected = provider != null && Online.hasToken(context, provider)
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            if (provider == Online.HF_TOKEN) "Hugging Face" else "Replicate",
                            style = MaterialTheme.typography.bodyMedium,
                            color = Palette.ink
                        )
                        Text(
                            if (connected) "متوصّل · " + (Secrets.masked(context, provider!!) ?: "") else "مش متوصّل",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (connected) Palette.muted else Palette.accent
                        )
                    }
                    OutlinedButton(
                        onClick = onModels,
                        shape = RoundedCornerShape(3.dp),
                        border = BorderStroke(1.dp, Palette.ink)
                    ) { Text("التوكن", style = MaterialTheme.typography.labelSmall, color = Palette.ink) }
                }
                Spacer(Modifier.height(8.dp))
            }
            if (spec != null && tool.kind != ToolKind.PIPELINE) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            spec.arabicName + " · " + spec.sizeLabel,
                            style = MaterialTheme.typography.bodyMedium,
                            color = Palette.ink
                        )
                        Text(
                            if (ModelStore.installed(context, spec)) "جاهز على الجهاز" else "مش متحمّل",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (ModelStore.installed(context, spec)) Palette.muted else Palette.accent
                        )
                    }
                    if (tool.alternativeModel != null) {
                        OutlinedButton(
                            onClick = {
                                modelOverride = if (activeModel?.id == tool.alternativeModel?.id) tool.model else tool.alternativeModel
                                persist(result != null)
                            },
                            shape = RoundedCornerShape(3.dp),
                            border = BorderStroke(1.dp, Palette.ink)
                        ) {
                            Text(
                                if (activeModel?.id == tool.alternativeModel?.id) "CodeFormer" else "GFPGAN",
                                style = MaterialTheme.typography.labelSmall,
                                color = Palette.ink
                            )
                        }
                        Spacer(Modifier.width(8.dp))
                    }
                    if (!ModelStore.installed(context, spec)) {
                        Button(
                            onClick = { download(spec) },
                            enabled = !downloading,
                            shape = RoundedCornerShape(3.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = Palette.accent, contentColor = Color(0xFFFFFBF6))
                        ) {
                            Text(if (downloading) "$downloadProgress%" else "تحميل", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                }
                if (downloading) {
                    Spacer(Modifier.height(6.dp))
                    LinearProgressIndicator(
                        progress = { downloadProgress / 100f },
                        modifier = Modifier.fillMaxWidth(),
                        color = Palette.accent,
                        trackColor = Palette.line
                    )
                }
                Spacer(Modifier.height(8.dp))
            }

            if (tool.kind == ToolKind.PIPELINE) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("خفيف", strength == 0.6f) { strength = 0.6f; persist(result != null) }
                    Chip("طبيعي", strength == 1f) { strength = 1f; persist(result != null) }
                    Chip("قوي", strength == 1.4f) { strength = 1.4f; persist(result != null) }
                }
                Spacer(Modifier.height(8.dp))
            }

            if (tool.needsMask) {
                Text(
                    "ارسم بإصبعك على الجزء اللي عايز يتمسح، وبعدين اضغط امسح.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = Palette.muted
                )
                Spacer(Modifier.height(6.dp))
            }

            val needsDownload = spec != null && tool.kind != ToolKind.PIPELINE && !ModelStore.installed(context, spec)
            val needsToken = tool.kind == ToolKind.ONLINE &&
                (tool.provider == null || !Online.hasToken(context, tool.provider!!))
            if (result == null) {
                Button(
                    onClick = { apply() },
                    modifier = Modifier.fillMaxWidth().height(52.dp).semantics { contentDescription = "apply" },
                    enabled = !busy && !needsDownload && !downloading && !needsToken,
                    shape = RoundedCornerShape(4.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Palette.accent,
                        contentColor = Color(0xFFFFFBF6),
                        disabledContainerColor = Palette.line,
                        disabledContentColor = Palette.muted
                    )
                ) {
                    Text(
                        when {
                            busy -> "شغال…"
                            needsToken -> "محتاج توكن الأول"
                            needsDownload -> "حمّل الموديل الأول"
                            tool.needsMask -> "امسح"
                            else -> "طبّق"
                        },
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { save() },
                        modifier = Modifier.weight(1f).height(50.dp),
                        shape = RoundedCornerShape(4.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = Palette.accent, contentColor = Color(0xFFFFFBF6))
                    ) { Text("حفظ", style = MaterialTheme.typography.labelLarge) }

                    OutlinedButton(
                        onClick = {
                            val target = savedUri
                            if (target != null) onShare(target) else {
                                val bmp = result
                                if (bmp != null) scope.launch {
                                    runCatching {
                                        val saved = withContext(Dispatchers.IO) { ImageIo.saveToGallery(context, bmp) }
                                        savedUri = saved
                                        History.add(context, saved)
                                        onShare(saved)
                                    }.onFailure { error = it.message }
                                }
                            }
                        },
                        modifier = Modifier.weight(1f).height(50.dp),
                        shape = RoundedCornerShape(4.dp),
                        border = BorderStroke(1.dp, Palette.ink)
                    ) { Text("مشاركة", style = MaterialTheme.typography.labelLarge, color = Palette.ink) }
                }
                Spacer(Modifier.height(6.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        "${result!!.width}×${result!!.height} · ${elapsed / 1000.0} ث",
                        style = MaterialTheme.typography.labelSmall,
                        color = Palette.muted
                    )
                    Spacer(Modifier.weight(1f))
                    Chip("أداة تانية", false) { result = null; SessionStore.saveResult(context, null); persist(false) }
                    Spacer(Modifier.width(6.dp))
                    Chip("صورة جديدة", false) { onNewPhoto() }
                }
            }

            error?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.accent)
            }
            cloudError?.let {
                Spacer(Modifier.height(6.dp))
                CloudErrorCard(it)
            }
            notice?.let {
                Spacer(Modifier.height(6.dp))
                Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
            }
        }
    }
}

@Composable
private fun ToolChip(tool: Tool, selected: Boolean, installed: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (selected) Palette.ink else Palette.surface,
        shape = RoundedCornerShape(4.dp),
        border = BorderStroke(1.dp, if (selected) Palette.ink else Palette.line),
        onClick = onClick
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
            Text(
                tool.title,
                style = MaterialTheme.typography.labelLarge,
                color = if (selected) Palette.paper else Palette.ink
            )
            Text(
                tool.subtitle,
                style = MaterialTheme.typography.labelSmall,
                color = if (selected) Palette.line else Palette.muted
            )
            if (tool.kind == ToolKind.ONLINE) {
                Text("سحابي", style = MaterialTheme.typography.labelSmall, color = Palette.accent)
            } else if (tool.model != null && !installed) {
                Text("تحميل", style = MaterialTheme.typography.labelSmall, color = Palette.accent)
            }
        }
    }
}

@Composable
private fun StageLabel(text: String, modifier: Modifier = Modifier) {
    Surface(color = Color(0x88000000), shape = RoundedCornerShape(3.dp), modifier = modifier) {
        Text(
            text,
            style = MaterialTheme.typography.labelSmall,
            color = Color.White,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp)
        )
    }
}

@Composable
private fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        color = if (selected) Palette.ink else Palette.surface,
        shape = RoundedCornerShape(3.dp),
        border = BorderStroke(1.dp, if (selected) Palette.ink else Palette.line),
        onClick = onClick
    ) {
        Text(
            label,
            style = MaterialTheme.typography.bodyMedium,
            color = if (selected) Palette.paper else Palette.ink,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp)
        )
    }
}

@Composable
private fun MaskOverlay(
    mask: Bitmap,
    version: Int,
    source: Bitmap,
    onPaint: () -> Unit,
    modifier: Modifier = Modifier
) {
    val brush = remember {
        AndroidPaint().apply {
            color = android.graphics.Color.WHITE
            style = AndroidPaint.Style.FILL
            isAntiAlias = true
        }
    }
    Canvas(
        modifier = modifier.pointerInput(version, source) {
            fun paintAt(pos: Offset) {
                val scale = source.width / size.width.toFloat()
                AndroidCanvas(mask).drawCircle(pos.x * scale, pos.y * scale, 36f * scale, brush)
                onPaint()
            }
            detectDragGestures(
                onDragStart = { paintAt(it) },
                onDrag = { change, _ -> change.consume(); paintAt(change.position) }
            )
        }
    ) {
        val img = mask.asImageBitmap()
        drawImage(img, dstSize = IntSize(size.width.toInt(), size.height.toInt()), alpha = 0.55f)
    }
}

@Composable
private fun CompareStage(before: Bitmap, after: Bitmap, split: Float, onSplit: (Float) -> Unit) {
    val beforeImg = remember(before) { before.asImageBitmap() }
    val afterImg = remember(after) { after.asImageBitmap() }

    Canvas(
        modifier = Modifier.fillMaxSize().pointerInput(after) {
            detectDragGestures { change, _ ->
                change.consume()
                onSplit((change.position.x / size.width.toFloat()).coerceIn(0f, 1f))
            }
        }
    ) {
        val iw = beforeImg.width.toFloat()
        val ih = beforeImg.height.toFloat()
        val s = min(size.width / iw, size.height / ih)
        val dw = iw * s
        val dh = ih * s
        val left = (size.width - dw) / 2f
        val top = (size.height - dh) / 2f
        val sx = left + dw * split
        val dst = IntOffset(left.roundToInt(), top.roundToInt())
        val dstSize = IntSize(dw.roundToInt(), dh.roundToInt())
        clipRect(left, top, sx, top + dh) {
            drawImage(beforeImg, dstOffset = dst, dstSize = dstSize, filterQuality = FilterQuality.Medium)
        }
        clipRect(sx, top, left + dw, top + dh) {
            drawImage(afterImg, dstOffset = dst, dstSize = dstSize, filterQuality = FilterQuality.Medium)
        }
        drawLine(Color(0xFFF6F2E9), Offset(sx, top), Offset(sx, top + dh), strokeWidth = 2.5f)
        drawCircle(Color(0xFFF6F2E9), radius = 15f, center = Offset(sx, top + dh / 2f))
        drawCircle(Palette.dark, radius = 5f, center = Offset(sx, top + dh / 2f))
    }
}

/** A cloud failure: the reason in Arabic, the provider's own code, and the raw text to copy. */
@Composable
private fun CloudErrorCard(err: CloudError) {
    val context = LocalContext.current
    var expanded by remember { mutableStateOf(false) }
    Surface(
        color = Palette.surface,
        shape = RoundedCornerShape(4.dp),
        border = BorderStroke(1.dp, Palette.accent),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp)) {
            Text(err.arabic, style = MaterialTheme.typography.bodyMedium, color = Palette.accent)
            Spacer(Modifier.height(6.dp))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    listOfNotNull(
                        err.provider,
                        err.code?.let { "كود $it" },
                        err.step?.let { "خطوة: $it" }
                    ).joinToString(" · "),
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.muted
                )
                Spacer(Modifier.weight(1f))
                TextButton(onClick = { expanded = !expanded }) {
                    Text(
                        if (expanded) "اخفاء التفاصيل" else "التفاصيل",
                        style = MaterialTheme.typography.labelSmall,
                        color = Palette.ink
                    )
                }
                TextButton(onClick = {
                    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                    val text = err.code?.let { "${err.provider} $it\n${err.raw}" } ?: "${err.provider}\n${err.raw}"
                    cm.setPrimaryClip(ClipData.newPlainText("wodooh", text))
                }) {
                    Text("انسخ", style = MaterialTheme.typography.labelSmall, color = Palette.ink)
                }
            }
            if (expanded) {
                SelectionContainer {
                    Text(err.raw, style = MaterialTheme.typography.labelSmall, color = Palette.muted)
                }
            }
        }
    }
}
