package com.tiggy.qwenimage.ui

import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.Undo
import androidx.compose.material.icons.outlined.Brush
import androidx.compose.material.icons.outlined.ContentCut
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Hd
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tiggy.qwenimage.ImageEnhanceViewModel
import com.tiggy.qwenimage.R
import com.tiggy.qwenimage.data.MaskStroke
import com.tiggy.qwenimage.engine.ImageEnhanceResult
import java.io.File

/**
 * Compact Image Enhancement & Editing sheet inside ImageWorkspace:
 * - 4x Real-ESRGAN Super-Resolution (gallery photo or latest generated image)
 * - BiRefNet-lite Offline Smart Background Removal (transparent PNG cutout)
 * - Finger-Paint Inpaint Mask Editor (attaches `--mask` for Custom SD local inpainting)
 */
@Composable
fun ImageEnhanceSheet(
    enhanceViewModel: ImageEnhanceViewModel,
    currentImageUri: Uri?,
    onApplyInpaintMask: (File) -> Unit,
    onEnhancedSaved: (ImageEnhanceResult) -> Unit,
    onModels: () -> Unit,
    onDismiss: () -> Unit
) {
    val state by enhanceViewModel.state.collectAsStateWithLifecycle()
    var showMaskEditor by remember { mutableStateOf(false) }

    val upscalePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            enhanceViewModel.upscaleImageUri(uri) { res ->
                onEnhancedSaved(res)
                onDismiss()
            }
        }
    }
    val cutoutPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            enhanceViewModel.removeBackgroundUri(uri) { res ->
                onEnhancedSaved(res)
                onDismiss()
            }
        }
    }

    OmniSheet(tr(R.string.image_enhance_title), onDismiss = onDismiss) {
        Column(
            modifier = Modifier.fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            state.error?.let { err ->
                Text(err, style = MaterialTheme.typography.bodySmall, color = OmniColors.Danger)
            }

            if (state.processing) {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(state.stage.ifBlank { "处理中…" }, style = MaterialTheme.typography.bodySmall, color = OmniColors.Ink, modifier = Modifier.weight(1f))
                        TextButton(onClick = enhanceViewModel::cancelActive) {
                            Text(tr(R.string.common_cancel), color = OmniColors.Danger)
                        }
                    }
                    LinearProgressIndicator(
                        progress = { state.progress.coerceIn(0.05f, 1f) },
                        modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                        color = OmniColors.Accent,
                        trackColor = OmniColors.Line
                    )
                }
            }

            // 1. Real-ESRGAN 4x Upscaler
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = OmniColors.Field,
                border = BorderStroke(0.5.dp, OmniColors.Line)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Outlined.Hd, null, tint = OmniColors.Accent, modifier = Modifier.size(24.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(tr(R.string.image_enhance_upscale_title), style = MaterialTheme.typography.titleSmall, color = OmniColors.Ink)
                        Text(
                            if (state.upscalerReady) tr(R.string.image_enhance_upscale_desc) else "需下载 Real-ESRGAN 4×（17 MB）",
                            style = MaterialTheme.typography.labelSmall,
                            color = OmniColors.Muted
                        )
                    }
                    if (state.upscalerReady) {
                        Button(
                            onClick = { upscalePicker.launch(arrayOf("image/*")) },
                            enabled = !state.processing,
                            colors = ButtonDefaults.buttonColors(containerColor = OmniColors.Accent, contentColor = OmniColors.OnAccent),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) { Text(tr(R.string.image_enhance_pick_photo)) }
                    } else if (state.downloadingUpscaler) {
                        Text("${(state.upscalerDownloadProgress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = OmniColors.Accent)
                    } else {
                        OutlinedButton(
                            onClick = enhanceViewModel::downloadUpscaler,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) { Text(tr(R.string.common_download)) }
                    }
                }
            }

            // 2. BiRefNet-lite Background Removal / Smart Cutout
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = OmniColors.Field,
                border = BorderStroke(0.5.dp, OmniColors.Line)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Outlined.ContentCut, null, tint = OmniColors.Accent, modifier = Modifier.size(24.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(tr(R.string.image_enhance_cutout_title), style = MaterialTheme.typography.titleSmall, color = OmniColors.Ink)
                        Text(
                            if (state.mattingReady) tr(R.string.image_enhance_cutout_desc) else "需下载 BiRefNet-lite（109 MB · MIT）",
                            style = MaterialTheme.typography.labelSmall,
                            color = OmniColors.Muted
                        )
                    }
                    if (state.mattingReady) {
                        Button(
                            onClick = { cutoutPicker.launch(arrayOf("image/*")) },
                            enabled = !state.processing,
                            colors = ButtonDefaults.buttonColors(containerColor = OmniColors.Accent, contentColor = OmniColors.OnAccent),
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) { Text(tr(R.string.image_enhance_pick_photo)) }
                    } else if (state.downloadingMatting) {
                        Text("${(state.mattingDownloadProgress * 100).toInt()}%", style = MaterialTheme.typography.labelSmall, color = OmniColors.Accent)
                    } else {
                        OutlinedButton(
                            onClick = enhanceViewModel::downloadMatting,
                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                        ) { Text(tr(R.string.common_download)) }
                    }
                }
            }

            // 3. Finger-Paint Inpaint Mask Editor (when a reference/input image is attached in Custom SD)
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(14.dp),
                color = OmniColors.Field,
                border = BorderStroke(0.5.dp, OmniColors.Line)
            ) {
                Row(
                    modifier = Modifier.padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Icon(Icons.Outlined.Brush, null, tint = OmniColors.Accent, modifier = Modifier.size(24.dp))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(tr(R.string.image_enhance_inpaint_title), style = MaterialTheme.typography.titleSmall, color = OmniColors.Ink)
                        Text(
                            if (currentImageUri != null) tr(R.string.image_enhance_inpaint_desc) else tr(R.string.image_enhance_inpaint_need_img),
                            style = MaterialTheme.typography.labelSmall,
                            color = OmniColors.Muted
                        )
                    }
                    OutlinedButton(
                        onClick = { showMaskEditor = true },
                        enabled = currentImageUri != null && !state.processing,
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)
                    ) { Text(tr(R.string.image_enhance_paint_mask)) }
                }
            }

            TextButton(
                onClick = {
                    onDismiss()
                    onModels()
                },
                modifier = Modifier.align(Alignment.End)
            ) {
                Icon(Icons.Outlined.Tune, null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(4.dp))
                Text(tr(R.string.common_manage_models))
            }
        }
    }

    if (showMaskEditor && currentImageUri != null) {
        InpaintMaskEditorDialog(
            imageUri = currentImageUri,
            onConfirm = { strokes, invert, w, h ->
                val maskFile = enhanceViewModel.renderInpaintMask(w, h, strokes, invert)
                onApplyInpaintMask(maskFile)
                showMaskEditor = false
                onDismiss()
            },
            onDismiss = { showMaskEditor = false }
        )
    }
}

@Composable
fun InpaintMaskEditorDialog(
    imageUri: Uri,
    onConfirm: (strokes: List<MaskStroke>, invert: Boolean, width: Int, height: Int) -> Unit,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val bitmap = remember(imageUri) {
        runCatching {
            context.contentResolver.openInputStream(imageUri)?.use { BitmapFactory.decodeStream(it) }
        }.getOrNull()
    }
    val strokes = remember { mutableStateListOf<MaskStroke>() }
    var activePoints by remember { mutableStateOf<List<Pair<Float, Float>>>(emptyList()) }
    var brushFraction by remember { mutableFloatStateOf(0.08f) }
    var invertMask by remember { mutableStateOf(false) }

    Dialog(
        onDismissRequest = onDismiss,
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(
            modifier = Modifier.fillMaxSize(),
            color = OmniColors.Background
        ) {
            Column(
                modifier = Modifier.fillMaxSize().padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    TextButton(onClick = onDismiss) { Text(tr(R.string.common_cancel), color = OmniColors.Muted) }
                    Text(
                        tr(R.string.image_enhance_paint_mask),
                        style = MaterialTheme.typography.titleMedium,
                        color = OmniColors.Ink,
                        modifier = Modifier.weight(1f)
                    )
                    IconButton(onClick = { if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex) }) {
                        Icon(Icons.AutoMirrored.Outlined.Undo, null, tint = OmniColors.Muted)
                    }
                    IconButton(onClick = { strokes.clear() }) {
                        Icon(Icons.Outlined.DeleteOutline, null, tint = OmniColors.Muted)
                    }
                    Button(
                        onClick = {
                            val w = bitmap?.width ?: 512
                            val h = bitmap?.height ?: 512
                            onConfirm(strokes.toList(), invertMask, w, h)
                        },
                        enabled = strokes.isNotEmpty(),
                        colors = ButtonDefaults.buttonColors(containerColor = OmniColors.Accent, contentColor = OmniColors.OnAccent)
                    ) { Text(tr(R.string.common_done)) }
                }

                Box(
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxWidth(),
                    contentAlignment = Alignment.Center
                ) {
                    if (bitmap != null) {
                        val ratio = (bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1).toFloat()).coerceIn(0.35f, 2.5f)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .aspectRatio(ratio)
                                .clip(RoundedCornerShape(14.dp))
                                .border(0.8.dp, OmniColors.Line, RoundedCornerShape(14.dp))
                        ) {
                            Image(
                                bitmap = bitmap.asImageBitmap(),
                                contentDescription = null,
                                contentScale = ContentScale.FillBounds,
                                modifier = Modifier.fillMaxSize()
                            )
                            Canvas(
                                modifier = Modifier
                                    .fillMaxSize()
                                    .pointerInput(brushFraction) {
                                        detectTapGestures { pos ->
                                            val nx = (pos.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                            val ny = (pos.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                            strokes += MaskStroke(listOf(nx to ny), brushFraction)
                                        }
                                    }
                                    .pointerInput(brushFraction) {
                                        detectDragGestures(
                                            onDragStart = { pos ->
                                                val nx = (pos.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                val ny = (pos.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                activePoints = listOf(nx to ny)
                                            },
                                            onDrag = { change, _ ->
                                                val pos = change.position
                                                val nx = (pos.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                val ny = (pos.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                                activePoints = activePoints + (nx to ny)
                                            },
                                            onDragEnd = {
                                                if (activePoints.isNotEmpty()) {
                                                    strokes += MaskStroke(activePoints, brushFraction)
                                                    activePoints = emptyList()
                                                }
                                            },
                                            onDragCancel = { activePoints = emptyList() }
                                        )
                                    }
                            ) {
                                val minDim = minOf(size.width, size.height)
                                val maskColor = Color(0x993A6FE0)
                                fun drawStroke(pts: List<Pair<Float, Float>>, frac: Float) {
                                    val strokePx = (frac * minDim).coerceAtLeast(10f)
                                    if (pts.size == 1) {
                                        drawCircle(maskColor, strokePx / 2f, Offset(pts[0].first * size.width, pts[0].second * size.height))
                                    } else if (pts.size > 1) {
                                        val p = Path().apply {
                                            moveTo(pts[0].first * size.width, pts[0].second * size.height)
                                            for (i in 1 until pts.size) {
                                                lineTo(pts[i].first * size.width, pts[i].second * size.height)
                                            }
                                        }
                                        drawPath(p, maskColor, style = Stroke(width = strokePx, cap = StrokeCap.Round, join = StrokeJoin.Round))
                                    }
                                }
                                strokes.forEach { drawStroke(it.points, it.brushFraction) }
                                if (activePoints.isNotEmpty()) drawStroke(activePoints, brushFraction)
                            }
                        }
                    } else {
                        Text("无法加载图片预览", color = OmniColors.Muted)
                    }
                }

                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr(R.string.image_enhance_brush_size), style = MaterialTheme.typography.labelMedium, color = OmniColors.Muted)
                        Spacer(Modifier.width(12.dp))
                        Slider(
                            value = brushFraction,
                            onValueChange = { brushFraction = it },
                            valueRange = 0.03f..0.22f,
                            modifier = Modifier.weight(1f)
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(tr(R.string.image_enhance_invert_mask), style = MaterialTheme.typography.bodySmall, color = OmniColors.Ink, modifier = Modifier.weight(1f))
                        Switch(checked = invertMask, onCheckedChange = { invertMask = it })
                    }
                }
            }
        }
    }
}
