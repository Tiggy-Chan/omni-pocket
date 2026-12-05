package com.tiggy.qwenimage.ui

import android.Manifest
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.pm.PackageManager
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ContentCopy
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Description
import androidx.compose.material.icons.outlined.Mic
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Stop
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tiggy.qwenimage.R
import com.tiggy.qwenimage.TranscribeViewModel
import com.tiggy.qwenimage.data.AsrLanguage
import com.tiggy.qwenimage.data.AsrRecord
import com.tiggy.qwenimage.data.SpeechComputeBackend
import java.io.File
import java.util.Locale

private enum class TranscribeSheet { Model, Params }

@Composable
fun TranscribeWorkspace(
    viewModel: TranscribeViewModel,
    onMenu: (() -> Unit)?,
    onModels: () -> Unit,
    onSummarizeInChat: (String) -> Unit,
    onSwitchMode: (() -> Unit)? = null
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val context = LocalContext.current
    var sheet by remember { mutableStateOf<TranscribeSheet?>(null) }

    val activeModel = state.activeModel
    val ready = activeModel?.ready == true
    val modelLabel = activeModel?.name ?: "SenseVoice-Small"

    val audioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importAndTranscribe(uri)
    }

    val micDeniedMsg = tr(R.string.asr_mic_permission_denied)
    val copiedMsg = tr(R.string.common_copied)
    val micPermissionLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        if (granted) {
            viewModel.startRecording()
        } else {
            Toast.makeText(context, micDeniedMsg, Toast.LENGTH_SHORT).show()
        }
    }

    fun requestOrStartRecording() {
        val hasPerm = ContextCompat.checkSelfPermission(context, Manifest.permission.RECORD_AUDIO) ==
            PackageManager.PERMISSION_GRANTED
        if (hasPerm) viewModel.startRecording()
        else micPermissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
    }

    WorkspaceScaffold(
        title = tr(R.string.nav_transcribe),
        subtitle = if (ready) tr(R.string.common_on_device_tag, modelLabel) else tr(R.string.common_model_not_ready_tag, modelLabel),
        onMenu = onMenu,
        onTitleClick = onSwitchMode,
        titleDropdownCue = onSwitchMode != null,
        actions = {
            IconButton(onClick = { sheet = TranscribeSheet.Params }) {
                Icon(Icons.Outlined.Tune, tr(R.string.common_params), tint = OmniColors.Muted)
            }
        },
        composer = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(OmniColors.Surface.copy(alpha = 0.94f))
                    .border(0.5.dp, OmniColors.Line)
                    .navigationBarsPadding()
                    .padding(horizontal = 16.dp, vertical = 12.dp),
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

                if (state.isRecording) {
                    // Real-time live microphone RMS meter & timer (zero fake wave).
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(OmniColors.Field)
                            .border(0.5.dp, OmniColors.Danger.copy(alpha = 0.45f), RoundedCornerShape(14.dp))
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Box(
                            Modifier
                                .size(10.dp)
                                .clip(CircleShape)
                                .background(OmniColors.Danger)
                        )
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            val sec = state.recordingSec
                            Text(
                                String.format(Locale.US, "%s · %02d:%02d", tr(R.string.asr_recording_now), sec / 60, sec % 60),
                                style = MaterialTheme.typography.labelMedium,
                                color = OmniColors.Ink
                            )
                            LinearProgressIndicator(
                                progress = { state.micAmplitude.coerceIn(0.03f, 1f) },
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(4.dp)
                                    .clip(RoundedCornerShape(2.dp)),
                                color = OmniColors.Danger,
                                trackColor = OmniColors.Line
                            )
                        }
                        TextButton(onClick = viewModel::cancelRecording) {
                            Text(tr(R.string.common_cancel), color = OmniColors.Muted)
                        }
                        Button(
                            onClick = viewModel::stopRecordingAndTranscribe,
                            colors = ButtonDefaults.buttonColors(containerColor = OmniColors.Danger, contentColor = OmniColors.OnAccent),
                            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)
                        ) {
                            Icon(Icons.Outlined.Stop, null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text(tr(R.string.asr_stop_and_transcribe))
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Button(
                            onClick = { requestOrStartRecording() },
                            enabled = ready && state.activeJob == null,
                            modifier = Modifier.weight(1f).height(46.dp),
                            shape = RoundedCornerShape(14.dp),
                            colors = ButtonDefaults.buttonColors(containerColor = OmniColors.Accent, contentColor = OmniColors.OnAccent)
                        ) {
                            Icon(Icons.Outlined.Mic, null, modifier = Modifier.size(20.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr(R.string.asr_start_recording), maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        OutlinedButton(
                            onClick = { audioPicker.launch(arrayOf("audio/*", "video/*")) },
                            enabled = ready && state.activeJob == null,
                            modifier = Modifier.height(46.dp),
                            shape = RoundedCornerShape(14.dp),
                            border = BorderStroke(0.8.dp, OmniColors.Line)
                        ) {
                            Icon(Icons.Outlined.AudioFile, null, tint = OmniColors.Ink, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(6.dp))
                            Text(tr(R.string.asr_import_audio), color = OmniColors.Ink)
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            modelLabel,
                            style = MaterialTheme.typography.labelSmall,
                            color = OmniColors.Muted,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { sheet = TranscribeSheet.Model }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                        Text(
                            state.settings.language.labelZh,
                            style = MaterialTheme.typography.labelSmall,
                            color = OmniColors.Muted,
                            modifier = Modifier
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { sheet = TranscribeSheet.Params }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                    }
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
                item("asr-not-ready") {
                    Surface(
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(16.dp),
                        color = OmniColors.Surface,
                        border = BorderStroke(0.5.dp, OmniColors.Line)
                    ) {
                        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            Text(tr(R.string.asr_model_missing_title), style = MaterialTheme.typography.titleSmall, color = OmniColors.Ink)
                            Text(tr(R.string.asr_model_missing_body), style = MaterialTheme.typography.bodySmall, color = OmniColors.Muted)
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                if (state.downloadingAsr) {
                                    LinearProgressIndicator(
                                        progress = { state.asrDownloadProgress.coerceIn(0f, 1f) },
                                        modifier = Modifier.weight(1f).align(Alignment.CenterVertically)
                                    )
                                    Text(state.asrDownloadMessage, style = MaterialTheme.typography.labelSmall, color = OmniColors.Muted)
                                } else {
                                    Button(
                                        onClick = viewModel::downloadBuiltInAsr,
                                        colors = ButtonDefaults.buttonColors(containerColor = OmniColors.Accent, contentColor = OmniColors.OnAccent)
                                    ) {
                                        Text(tr(R.string.asr_download_sensevoice))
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
                item("asr-job-${job.id}") {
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
                        }
                    }
                }
            }

            if (state.records.isEmpty() && state.activeJob == null) {
                item("asr-empty") {
                    Column(
                        modifier = Modifier.fillMaxWidth().padding(vertical = 84.dp, horizontal = 24.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        Text(tr(R.string.asr_empty_title), style = MaterialTheme.typography.titleMedium, color = OmniColors.Ink)
                        Text(tr(R.string.asr_empty_subtitle), style = MaterialTheme.typography.bodySmall, color = OmniColors.Muted)
                    }
                }
            }

            items(state.records, key = { it.id }) { record ->
                AsrRecordCard(
                    record = record,
                    onCopy = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("Transcript", record.text))
                        Toast.makeText(context, copiedMsg, Toast.LENGTH_SHORT).show()
                    },
                    onExport = { ext ->
                        runCatching {
                            val dir = File(context.cacheDir, "omni_asr_export").apply { mkdirs() }
                            val file = File(dir, "transcript_${record.id.take(8)}.$ext")
                            val content = when (ext) {
                                "srt" -> record.toSrt()
                                "md" -> record.toMarkdown()
                                else -> record.text
                            }
                            file.writeText(content)
                            val mime = if (ext == "md") "text/markdown" else "text/plain"
                            shareMediaFile(context, file, mime, record.title)
                        }.onFailure { err ->
                            Toast.makeText(context, err.message ?: "导出失败", Toast.LENGTH_SHORT).show()
                        }
                    },
                    onSummarize = {
                        val prompt = buildString {
                            append("请将以下离线语音转写内容整理为清晰的会议纪要，包含：1）核心结论摘要；2）关键讨论要点；3）待办行动项（含负责人与时间节点，如有）。\n\n")
                            append(if (record.segments.isNotEmpty()) record.toMarkdown() else record.text)
                        }
                        onSummarizeInChat(prompt)
                    },
                    onDelete = { viewModel.deleteRecord(record) }
                )
            }
        }
    }

    when (sheet) {
        TranscribeSheet.Model -> {
            OmniSheet(tr(R.string.asr_select_model), onDismiss = { sheet = null }) {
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
                                    sheet = null
                                }
                                .padding(horizontal = 12.dp, vertical = 12.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Column(Modifier.weight(1f)) {
                                Text(opt.name, style = MaterialTheme.typography.bodyMedium, color = if (opt.ready) OmniColors.Ink else OmniColors.Muted)
                                Text(
                                    buildString {
                                        append(opt.family.displayName)
                                        if (opt.family.supportsDiarization) append(" · 说话人分离")
                                        if (!opt.ready) append(" · 未下载")
                                    },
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
                            sheet = null
                            onModels()
                        },
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(tr(R.string.common_manage_models))
                    }
                }
            }
        }
        TranscribeSheet.Params -> {
            val s = state.settings
            OmniSheet(tr(R.string.asr_params_title), onDismiss = { sheet = null }) {
                Column(
                    Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Text(tr(R.string.asr_language_label), style = MaterialTheme.typography.labelMedium, color = OmniColors.Muted)
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                    ) {
                        listOf(AsrLanguage.Auto, AsrLanguage.Chinese, AsrLanguage.English, AsrLanguage.Cantonese, AsrLanguage.Japanese).forEach { lang ->
                            val selected = s.language == lang
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) OmniColors.AccentSoft else OmniColors.Field,
                                border = BorderStroke(0.6.dp, if (selected) OmniColors.Accent else OmniColors.Line),
                                modifier = Modifier.clickable { viewModel.setLanguage(lang) }
                            ) {
                                Text(
                                    lang.labelZh,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) OmniColors.Accent else OmniColors.Ink,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }

                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Column(Modifier.weight(1f)) {
                            Text(tr(R.string.asr_itn_label), style = MaterialTheme.typography.bodyMedium, color = OmniColors.Ink)
                            Text(tr(R.string.asr_itn_desc), style = MaterialTheme.typography.labelSmall, color = OmniColors.Muted)
                        }
                        Switch(checked = s.enableItn, onCheckedChange = viewModel::setEnableItn)
                    }

                    Text("${tr(R.string.common_threads)}: ${s.threads}", style = MaterialTheme.typography.labelMedium, color = OmniColors.Muted)
                    Slider(
                        value = s.threads.toFloat(),
                        onValueChange = { viewModel.setThreads(it.toInt()) },
                        valueRange = 2f..8f,
                        steps = 5
                    )

                    Text(tr(R.string.asr_backend_label), style = MaterialTheme.typography.labelMedium, color = OmniColors.Muted)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SpeechComputeBackend.entries.forEach { b ->
                            val selected = s.backend == b
                            Surface(
                                shape = RoundedCornerShape(10.dp),
                                color = if (selected) OmniColors.AccentSoft else OmniColors.Field,
                                border = BorderStroke(0.6.dp, if (selected) OmniColors.Accent else OmniColors.Line),
                                modifier = Modifier.clickable { viewModel.setBackend(b) }
                            ) {
                                Text(
                                    when (b) {
                                        SpeechComputeBackend.Auto -> "自动"
                                        SpeechComputeBackend.Vulkan -> "Vulkan GPU"
                                        SpeechComputeBackend.Cpu -> "CPU"
                                    },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) OmniColors.Accent else OmniColors.Ink,
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
        null -> Unit
    }
}

@Composable
private fun AsrRecordCard(
    record: AsrRecord,
    onCopy: () -> Unit,
    onExport: (String) -> Unit,
    onSummarize: () -> Unit,
    onDelete: () -> Unit
) {
    var showExportMenu by remember { mutableStateOf(false) }
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(16.dp),
        color = OmniColors.Surface,
        border = BorderStroke(0.5.dp, OmniColors.Line)
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(record.title, style = MaterialTheme.typography.titleSmall, color = OmniColors.Ink, maxLines = 1, overflow = TextOverflow.Ellipsis)
                val meta = buildList {
                    add(record.modelName)
                    if (record.durationSec > 0f) add(formatMediaDuration(record.durationSec))
                    if (record.elapsedSec > 0f) add(String.format(Locale.US, "%.1fs", record.elapsedSec))
                }.joinToString(" · ")
                Text(meta, style = MaterialTheme.typography.labelSmall, color = OmniColors.Muted)
            }

            SelectionContainer {
                if (record.segments.isNotEmpty()) {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        record.segments.take(40).forEach { seg ->
                            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                val sec = seg.startSec.toInt()
                                val tag = buildString {
                                    append(String.format(Locale.US, "%02d:%02d", sec / 60, sec % 60))
                                    if (!seg.speaker.isNullOrBlank()) append(" ").append(seg.speaker)
                                }
                                Text(tag, style = MaterialTheme.typography.labelSmall, fontWeight = FontWeight.Medium, color = OmniColors.Accent)
                                Text(seg.text, style = MaterialTheme.typography.bodyMedium, color = OmniColors.Ink, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                } else {
                    Text(record.text, style = MaterialTheme.typography.bodyMedium, color = OmniColors.Ink)
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                TextButton(onClick = onSummarize, contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)) {
                    Icon(Icons.Outlined.Description, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text(tr(R.string.asr_summarize_notes), style = MaterialTheme.typography.labelMedium)
                }
                IconButton(onClick = onCopy, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Outlined.ContentCopy, tr(R.string.common_copy), tint = OmniColors.Muted, modifier = Modifier.size(18.dp))
                }
                Box {
                    IconButton(onClick = { showExportMenu = true }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Outlined.Share, tr(R.string.common_share), tint = OmniColors.Muted, modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(expanded = showExportMenu, onDismissRequest = { showExportMenu = false }) {
                        DropdownMenuItem(text = { Text(tr(R.string.asr_export_txt)) }, onClick = { showExportMenu = false; onExport("txt") })
                        DropdownMenuItem(text = { Text(tr(R.string.asr_export_srt)) }, onClick = { showExportMenu = false; onExport("srt") })
                        DropdownMenuItem(text = { Text(tr(R.string.asr_export_md)) }, onClick = { showExportMenu = false; onExport("md") })
                    }
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Outlined.DeleteOutline, tr(R.string.common_delete), tint = OmniColors.Dim, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}
