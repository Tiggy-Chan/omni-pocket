package com.tiggy.qwenimage.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.BookmarkAdd
import androidx.compose.material.icons.outlined.ChatBubbleOutline
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.PhotoCamera
import androidx.compose.material.icons.outlined.PhotoLibrary
import androidx.compose.material.icons.outlined.PictureAsPdf
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.FileProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tiggy.qwenimage.OcrViewModel
import com.tiggy.qwenimage.R
import com.tiggy.qwenimage.data.OcrRecord
import com.tiggy.qwenimage.data.OcrTaskMode
import java.io.File
import java.util.Locale

@Composable
fun OcrWorkspace(
    viewModel: OcrViewModel,
    onMenu: (() -> Unit)?,
    onModels: () -> Unit,
    onAskInChat: (String) -> Unit,
    onImportToKnowledgeBase: (Uri) -> Unit,
    onSwitchMode: (() -> Unit)? = null
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val copiedMsg = tr(R.string.common_copied)
    val savedToKbMsg = tr(R.string.ocr_saved_to_kb)
    var showModelSheet by remember { mutableStateOf(false) }
    var pendingCameraFile by remember { mutableStateOf<File?>(null) }

    val activeModel = state.activeModel
    val ready = activeModel?.ready == true
    val modelLabel = activeModel?.name ?: "PaddleOCR-VL 1.5"

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.scanImageUri(uri)
    }
    val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.scanPdfUri(uri, pageIndex = 0)
    }
    val cameraLauncher = rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { ok ->
        val file = pendingCameraFile
        pendingCameraFile = null
        if (ok && file != null && file.isFile && file.length() > 100L) {
            viewModel.scanImageFile(file, title = "拍照扫描")
        }
    }

    fun launchCameraScan() {
        runCatching {
            val dest = viewModel.newCameraImageFile()
            pendingCameraFile = dest
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", dest)
            cameraLauncher.launch(uri)
        }.onFailure { err ->
            Toast.makeText(context, err.message ?: "无法打开相机", Toast.LENGTH_SHORT).show()
        }
    }

    WorkspaceScaffold(
        title = tr(R.string.nav_ocr),
        subtitle = if (ready) tr(R.string.common_on_device_tag, modelLabel) else tr(R.string.common_model_not_ready_tag, modelLabel),
        onMenu = onMenu,
        onTitleClick = onSwitchMode,
        titleDropdownCue = onSwitchMode != null,
        composer = { haze ->
            OverlayGlass(
                haze,
                Modifier.fillMaxWidth().spotlightAnchor(SpotlightAnchor.OcrControls),
                radius = 22.dp
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                state.error?.let { err ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(10.dp))
                            .background(OmniColors.Danger.copy(alpha = 0.12f))
                            .padding(horizontal = 12.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(err, color = OmniColors.Danger, style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
                        IconButton(onClick = viewModel::clearError, modifier = Modifier.size(28.dp)) {
                            Icon(Icons.Outlined.Close, null, tint = OmniColors.Danger, modifier = Modifier.size(16.dp))
                        }
                    }
                }

                // Task mode strip
                Row(
                    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    OcrTaskMode.entries.forEach { mode ->
                        val selected = state.mode == mode
                        Surface(
                            shape = RoundedCornerShape(10.dp),
                            color = if (selected) OmniColors.AccentSoft else OmniColors.Field,
                            border = BorderStroke(0.6.dp, if (selected) OmniColors.Accent else OmniColors.Line),
                            modifier = Modifier.clickable { viewModel.setMode(mode) }
                        ) {
                            Text(
                                ocrModeLabel(mode),
                                style = MaterialTheme.typography.labelSmall,
                                color = if (selected) OmniColors.Accent else OmniColors.Ink,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Button(
                        onClick = { launchCameraScan() },
                        enabled = ready && state.activeJob == null,
                        modifier = Modifier.weight(1f).height(44.dp),
                        shape = RoundedCornerShape(13.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = OmniColors.Accent, contentColor = OmniColors.OnAccent),
                        contentPadding = PaddingValues(horizontal = 10.dp)
                    ) {
                        Icon(Icons.Outlined.PhotoCamera, null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(tr(R.string.ocr_camera_scan), maxLines = 1)
                    }
                    OutlinedButton(
                        onClick = { imagePicker.launch(arrayOf("image/*")) },
                        enabled = ready && state.activeJob == null,
                        modifier = Modifier.height(44.dp),
                        shape = RoundedCornerShape(13.dp),
                        border = BorderStroke(0.8.dp, OmniColors.Line),
                        contentPadding = PaddingValues(horizontal = 12.dp)
                    ) {
                        Icon(Icons.Outlined.PhotoLibrary, null, tint = OmniColors.Ink, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(5.dp))
                        Text(tr(R.string.ocr_pick_image), color = OmniColors.Ink)
                    }
                    OutlinedButton(
                        onClick = { pdfPicker.launch(arrayOf("application/pdf")) },
                        enabled = ready && state.activeJob == null,
                        modifier = Modifier.height(44.dp),
                        shape = RoundedCornerShape(13.dp),
                        border = BorderStroke(0.8.dp, OmniColors.Line),
                        contentPadding = PaddingValues(horizontal = 12.dp)
                    ) {
                        Icon(Icons.Outlined.PictureAsPdf, null, tint = OmniColors.Ink, modifier = Modifier.size(17.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("PDF", color = OmniColors.Ink)
                    }
                }

                Text(
                    modelLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = OmniColors.Muted,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .clickable { showModelSheet = true }
                        .padding(horizontal = 6.dp, vertical = 2.dp)
                )
                }
            }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(
                start = 16.dp,
                end = 16.dp,
                top = padding.calculateTopPadding() + 12.dp,
                bottom = padding.calculateBottomPadding() + 16.dp
            ),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (!ready) {
                item("ocr-not-ready") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = OmniColors.Surface,
                        border = BorderStroke(0.5.dp, OmniColors.Line)
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(tr(R.string.ocr_model_missing_title), style = MaterialTheme.typography.titleSmall, color = OmniColors.Ink)
                            Text(tr(R.string.ocr_model_missing_body), style = MaterialTheme.typography.bodySmall, color = OmniColors.Muted)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                                if (state.downloading) {
                                    LinearProgressIndicator(progress = { state.downloadProgress.coerceIn(0f, 1f) }, modifier = Modifier.weight(1f))
                                    Text(state.downloadMessage, style = MaterialTheme.typography.labelSmall, color = OmniColors.Muted)
                                } else {
                                    Button(
                                        onClick = viewModel::downloadBuiltInOcr,
                                        colors = ButtonDefaults.buttonColors(containerColor = OmniColors.Accent, contentColor = OmniColors.OnAccent)
                                    ) {
                                        Text(tr(R.string.ocr_download_paddle))
                                    }
                                    TextButton(onClick = onModels) {
                                        Text(tr(R.string.common_open_models))
                                    }
                                }
                            }
                        }
                    }
                }
            }

            state.activeJob?.let { job ->
                item("ocr-job-${job.id}") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = OmniColors.Surface,
                        border = BorderStroke(0.5.dp, OmniColors.Line)
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(job.label, style = MaterialTheme.typography.titleSmall, color = OmniColors.Ink, modifier = Modifier.weight(1f))
                                TextButton(onClick = viewModel::cancelActive) {
                                    Text(tr(R.string.common_cancel), color = OmniColors.Danger)
                                }
                            }
                            LinearProgressIndicator(
                                progress = { job.progress.coerceIn(0.05f, 1f) },
                                modifier = Modifier.fillMaxWidth().height(4.dp).clip(RoundedCornerShape(2.dp)),
                                color = OmniColors.Accent,
                                trackColor = OmniColors.Line
                            )
                            Text(job.stage, style = MaterialTheme.typography.bodySmall, color = OmniColors.Muted)
                            if (state.streamingPreview.isNotBlank()) {
                                Text(
                                    state.streamingPreview.takeLast(800),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = OmniColors.Ink,
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(OmniColors.Field)
                                        .padding(10.dp)
                                )
                            }
                        }
                    }
                }
            }

            if (state.records.isEmpty() && state.activeJob == null) {
                item("ocr-empty") {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 84.dp, horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(tr(R.string.ocr_empty_title), style = MaterialTheme.typography.titleMedium, color = OmniColors.Ink)
                        Text(tr(R.string.ocr_empty_subtitle), style = MaterialTheme.typography.bodySmall, color = OmniColors.Muted)
                    }
                }
            }

            items(state.records, key = { it.id }) { record ->
                OcrRecordCard(
                    record = record,
                    onCopy = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("OCR", record.content))
                        Toast.makeText(context, copiedMsg, Toast.LENGTH_SHORT).show()
                    },
                    onShareMd = {
                        runCatching {
                            val mdFile = viewModel.exportMarkdownFile(record)
                            shareMediaFile(context, mdFile, "text/markdown", record.title)
                        }.onFailure { err ->
                            Toast.makeText(context, err.message ?: "导出失败", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onAskInChat = {
                        onAskInChat("以下是刚离线扫描解析的文档内容，请帮我总结要点并回答后续问题：\n\n${record.content}")
                    },
                    onSaveToKb = {
                        runCatching {
                            val mdFile = viewModel.exportMarkdownFile(record)
                            val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", mdFile)
                            onImportToKnowledgeBase(uri)
                            Toast.makeText(context, savedToKbMsg, Toast.LENGTH_SHORT).show()
                        }.onFailure { err ->
                            Toast.makeText(context, err.message ?: "写入知识库失败", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onDelete = { viewModel.deleteRecord(record) }
                )
            }
        }
    }

    if (showModelSheet) {
        OmniSheet(tr(R.string.ocr_select_model), onDismiss = { showModelSheet = false }) {
            Column(
                Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                state.availableModels.forEach { opt ->
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .clickable(enabled = opt.ready) {
                                viewModel.selectModel(opt.id)
                                showModelSheet = false
                            }
                            .padding(horizontal = 12.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(opt.name, style = MaterialTheme.typography.bodyMedium, color = if (opt.ready) OmniColors.Ink else OmniColors.Muted)
                            Text(
                                if (opt.ready) "本机就绪" else "未下载",
                                style = MaterialTheme.typography.labelSmall,
                                color = OmniColors.Muted
                            )
                        }
                        if (opt.id == activeModel?.id) {
                            Icon(Icons.Outlined.Check, null, tint = OmniColors.Accent, modifier = Modifier.size(18.dp))
                        }
                    }
                }
                HorizontalDivider(color = OmniColors.Line, modifier = Modifier.padding(vertical = 8.dp))
                TextButton(
                    onClick = {
                        showModelSheet = false
                        onModels()
                    },
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(tr(R.string.common_manage_models))
                }
            }
        }
    }
}

@Composable
private fun OcrRecordCard(
    record: OcrRecord,
    onCopy: () -> Unit,
    onShareMd: () -> Unit,
    onAskInChat: () -> Unit,
    onSaveToKb: () -> Unit,
    onDelete: () -> Unit
) {
    val thumb = remember(record.sourceImagePath) {
        runCatching {
            val f = File(record.sourceImagePath)
            if (f.isFile) {
                val opts = BitmapFactory.Options().apply { inSampleSize = 4 }
                BitmapFactory.decodeFile(f.absolutePath, opts)?.asImageBitmap()
            } else null
        }.getOrNull()
    }

    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = OmniColors.Surface,
        border = BorderStroke(0.5.dp, OmniColors.Line)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                thumb?.let { bmp ->
                    Image(
                        bitmap = bmp,
                        contentDescription = record.title,
                        contentScale = ContentScale.Crop,
                        modifier = Modifier
                            .size(54.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .border(0.5.dp, OmniColors.Line, RoundedCornerShape(10.dp))
                    )
                }
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(record.title, style = MaterialTheme.typography.titleSmall, color = OmniColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    val meta = buildList {
                        add(record.modelName)
                        add(ocrModeLabel(record.mode))
                        if (record.elapsedSec > 0f) add(String.format(Locale.US, "%.1fs", record.elapsedSec))
                    }.joinToString(" · ")
                    Text(meta, style = MaterialTheme.typography.labelSmall, color = OmniColors.Muted)
                }
            }

            SelectionContainer {
                Text(
                    record.content,
                    style = MaterialTheme.typography.bodyMedium,
                    color = OmniColors.Ink,
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .background(OmniColors.Field)
                        .padding(12.dp)
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onSaveToKb, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Icon(Icons.Outlined.BookmarkAdd, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(tr(R.string.ocr_save_to_kb), style = MaterialTheme.typography.labelMedium)
                }
                TextButton(onClick = onAskInChat, contentPadding = PaddingValues(horizontal = 8.dp)) {
                    Icon(Icons.Outlined.ChatBubbleOutline, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(tr(R.string.ocr_ask_chat), style = MaterialTheme.typography.labelMedium)
                }
                IconButton(onClick = onCopy, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.ContentCopy, tr(R.string.common_copy), tint = OmniColors.Muted, modifier = Modifier.size(17.dp))
                }
                IconButton(onClick = onShareMd, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.Share, tr(R.string.common_share), tint = OmniColors.Muted, modifier = Modifier.size(17.dp))
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
                    Icon(Icons.Outlined.DeleteOutline, tr(R.string.common_delete), tint = OmniColors.Dim, modifier = Modifier.size(17.dp))
                }
            }
        }
    }
}

@Composable
private fun ocrModeLabel(mode: OcrTaskMode): String = when (mode) {
    OcrTaskMode.DocumentMarkdown -> tr(R.string.ocr_mode_markdown)
    OcrTaskMode.TableExtract -> tr(R.string.ocr_mode_table)
    OcrTaskMode.FormulaLatex -> tr(R.string.ocr_mode_formula)
    OcrTaskMode.ChartParse -> tr(R.string.ocr_mode_chart)
    OcrTaskMode.PlainText -> tr(R.string.ocr_mode_plain)
}
