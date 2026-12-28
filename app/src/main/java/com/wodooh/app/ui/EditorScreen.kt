package com.wodooh.app.ui

import android.graphics.Bitmap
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
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.wodooh.app.engine.Enhance
import com.wodooh.app.engine.EnhanceMode
import com.wodooh.app.engine.History
import com.wodooh.app.engine.ImageIo
import com.wodooh.app.engine.Strength
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlin.math.min
import kotlin.math.roundToInt

@Composable
fun EditorScreen(uri: Uri?, initial: Bitmap? = null, onBack: () -> Unit, onShare: (Uri) -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var original by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var result by remember(uri) { mutableStateOf<Bitmap?>(null) }
    var busy by remember(uri) { mutableStateOf(false) }
    var progress by remember(uri) { mutableIntStateOf(-1) }
    var mode by remember(uri) { mutableStateOf(EnhanceMode.AI) }
    var strength by remember(uri) { mutableStateOf(Strength.NORMAL) }
    var error by remember(uri) { mutableStateOf<String?>(null) }
    var notice by remember(uri) { mutableStateOf<String?>(null) }
    var savedUri by remember(uri) { mutableStateOf<Uri?>(null) }
    var split by remember(uri) { mutableFloatStateOf(0.5f) }
    var elapsedMs by remember(uri) { mutableLongStateOf(0L) }
    var job by remember(uri) { mutableStateOf<Job?>(null) }

    LaunchedEffect(uri, initial) {
        if (initial != null) {
            original = initial
            return@LaunchedEffect
        }
        val target = uri ?: return@LaunchedEffect
        withContext(Dispatchers.IO) {
            runCatching { ImageIo.decode(context, target, 4096) }
                .onSuccess { original = it }
                .onFailure { error = it.message ?: "مش قادر أفتح الصورة" }
        }
    }

    fun startEnhance() {
        val src = original ?: return
        job?.cancel()
        busy = true
        error = null
        notice = null
        savedUri = null
        result = null
        progress = if (mode == EnhanceMode.AI) 0 else -1
        val started = System.currentTimeMillis()
        job = scope.launch {
            try {
                val out = withContext(Dispatchers.Default) {
                    Enhance.run(context, src, mode, strength, { isActive }) { p -> progress = p }
                }
                result = out
                elapsedMs = System.currentTimeMillis() - started
                split = 0.5f
            } catch (t: Throwable) {
                if (t is kotlinx.coroutines.CancellationException) throw t
                error = t.message ?: t.toString()
            } finally {
                busy = false
                progress = -1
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
                notice = "اتحفظت في المعرض · Pictures/Wodooh"
            } catch (t: Throwable) {
                error = t.message ?: "فشل الحفظ"
            }
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(Palette.paper)
            .safeDrawingPadding()
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(start = 8.dp, end = 18.dp, top = 6.dp, bottom = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "رجوع", tint = Palette.ink)
            }
            Text("وضوح", style = MaterialTheme.typography.titleLarge, color = Palette.ink)
            Spacer(Modifier.weight(1f))
            Text(
                if (mode == EnhanceMode.AI) "AI" else "فوري",
                style = MaterialTheme.typography.labelSmall,
                color = Palette.muted
            )
        }

        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(Palette.dark)
        ) {
            val src = original
            if (src == null) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    if (error == null) {
                        CircularProgressIndicator(color = Palette.accent, strokeWidth = 2.dp)
                    }
                }
            } else {
                BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    val aspect = src.width.toFloat() / src.height.toFloat()
                    var boxW = maxWidth
                    var boxH = maxWidth / aspect
                    if (boxH > maxHeight) {
                        boxH = maxHeight
                        boxW = maxHeight * aspect
                    }
                    Box(Modifier.size(boxW, boxH)) {
                        CompareStage(
                            before = src,
                            after = result,
                            split = split,
                            onSplit = { split = it },
                            modifier = Modifier.fillMaxSize()
                        )
                        if (result != null) {
                            StageLabel("قبل", Modifier.align(Alignment.BottomEnd).padding(12.dp))
                            StageLabel("بعد", Modifier.align(Alignment.BottomStart).padding(12.dp))
                        }
                    }
                }
                if (busy) {
                    Box(
                        Modifier.fillMaxSize().background(Color(0x66000000)),
                        contentAlignment = Alignment.Center
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            if (progress >= 0) {
                                Text(
                                    "$progress%",
                                    style = MaterialTheme.typography.displaySmall,
                                    color = Color.White
                                )
                                Spacer(Modifier.height(10.dp))
                                LinearProgressIndicator(
                                    progress = { progress / 100f },
                                    modifier = Modifier.width(180.dp),
                                    color = Palette.accent,
                                    trackColor = Color(0x44FFFFFF)
                                )
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    "الموديل شغال على الجهاز",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color(0xFFEDE8DC)
                                )
                            } else {
                                CircularProgressIndicator(color = Color.White, strokeWidth = 2.dp)
                                Spacer(Modifier.height(12.dp))
                                Text(
                                    "بظبط اللون والتفاصيل",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = Color(0xFFEDE8DC)
                                )
                            }
                        }
                    }
                }
            }
        }

        Column(modifier = Modifier.fillMaxWidth().padding(horizontal = 18.dp, vertical = 14.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("ذكي · AI", mode == EnhanceMode.AI) { mode = EnhanceMode.AI }
                Chip("فوري", mode == EnhanceMode.FAST) { mode = EnhanceMode.FAST }
            }
            Spacer(Modifier.height(8.dp))
            if (mode == EnhanceMode.FAST) {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("خفيف", strength == Strength.LIGHT) { strength = Strength.LIGHT }
                    Chip("طبيعي", strength == Strength.NORMAL) { strength = Strength.NORMAL }
                    Chip("قوي", strength == Strength.STRONG) { strength = Strength.STRONG }
                }
                Spacer(Modifier.height(8.dp))
            }
            Text(
                if (mode == EnhanceMode.AI)
                    "الموديل بيعالج ${Enhance.AI_WORK_SIDE}px ويطلّع الصورة ×4."
                else
                    "بدون موديل: لون وتفاصيل على الحجم الكامل، في ثانية.",
                style = MaterialTheme.typography.bodyMedium,
                color = Palette.muted
            )

            Spacer(Modifier.height(12.dp))
            if (result == null) {
                Button(
                    onClick = { startEnhance() },
                    enabled = original != null && !busy,
                    modifier = Modifier.fillMaxWidth().height(54.dp),
                    shape = RoundedCornerShape(4.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = Palette.accent,
                        contentColor = Color(0xFFFFFBF6),
                        disabledContainerColor = Palette.line,
                        disabledContentColor = Palette.muted
                    )
                ) {
                    Text(
                        if (busy) "بيشتغل…" else "حسّن الصورة",
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            } else {
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = { save() },
                        modifier = Modifier.weight(1f).height(52.dp),
                        shape = RoundedCornerShape(4.dp),
                        colors = ButtonDefaults.buttonColors(
                            containerColor = Palette.accent,
                            contentColor = Color(0xFFFFFBF6)
                        )
                    ) {
                        Text("حفظ", style = MaterialTheme.typography.labelLarge)
                    }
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
                        modifier = Modifier.weight(1f).height(52.dp),
                        shape = RoundedCornerShape(4.dp),
                        border = BorderStroke(1.dp, Palette.ink)
                    ) {
                        Text("مشاركة", style = MaterialTheme.typography.labelLarge, color = Palette.ink)
                    }
                }
                Spacer(Modifier.height(8.dp))
                Text(
                    "${result!!.width}×${result!!.height} · ${(elapsedMs / 1000.0)} ث",
                    style = MaterialTheme.typography.labelSmall,
                    color = Palette.muted
                )
                Spacer(Modifier.height(6.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Chip("إعادة", false) { startEnhance() }
                    Chip("نوع تاني", false) {
                        mode = if (mode == EnhanceMode.AI) EnhanceMode.FAST else EnhanceMode.AI
                        startEnhance()
                    }
                }
            }

            error?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.accent)
            }
            notice?.let {
                Spacer(Modifier.height(8.dp))
                Text(it, style = MaterialTheme.typography.bodyMedium, color = Palette.muted)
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
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp)
        )
    }
}

@Composable
private fun CompareStage(
    before: Bitmap,
    after: Bitmap?,
    split: Float,
    onSplit: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    val beforeImg = remember(before) { before.asImageBitmap() }
    val afterImg = remember(after) { after?.asImageBitmap() }

    Canvas(
        modifier = modifier.pointerInput(after) {
            if (after == null) return@pointerInput
            detectDragGestures { change, _ ->
                change.consume()
                onSplit((change.position.x / size.width.toFloat()).coerceIn(0f, 1f))
            }
        }
    ) {
        fun fit(iw: Int, ih: Int): Rect {
            val s = min(size.width / iw, size.height / ih)
            val dw = iw * s
            val dh = ih * s
            return Rect(Offset((size.width - dw) / 2f, (size.height - dh) / 2f), Size(dw, dh))
        }

        val rb = fit(beforeImg.width, beforeImg.height)
        val dstB = IntOffset(rb.left.roundToInt(), rb.top.roundToInt())
        val sizeB = IntSize(rb.width.roundToInt(), rb.height.roundToInt())

        if (afterImg == null) {
            drawImage(beforeImg, dstOffset = dstB, dstSize = sizeB, filterQuality = FilterQuality.Medium)
            return@Canvas
        }

        val ra = fit(afterImg.width, afterImg.height)
        val dstA = IntOffset(ra.left.roundToInt(), ra.top.roundToInt())
        val sizeA = IntSize(ra.width.roundToInt(), ra.height.roundToInt())

        val sx = rb.left + rb.width * split
        clipRect(rb.left, rb.top, sx, rb.bottom) {
            drawImage(beforeImg, dstOffset = dstB, dstSize = sizeB, filterQuality = FilterQuality.Medium)
        }
        clipRect(sx, ra.top, ra.right, ra.bottom) {
            drawImage(afterImg, dstOffset = dstA, dstSize = sizeA, filterQuality = FilterQuality.Medium)
        }

        drawLine(Color(0xFFF6F2E9), Offset(sx, rb.top), Offset(sx, rb.bottom), strokeWidth = 2.5f)
        drawCircle(Color(0xFFF6F2E9), radius = 15f, center = Offset(sx, rb.center.y))
        drawCircle(Palette.dark, radius = 5f, center = Offset(sx, rb.center.y))
    }
}
