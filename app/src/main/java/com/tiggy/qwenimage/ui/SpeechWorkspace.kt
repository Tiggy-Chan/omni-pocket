package com.tiggy.qwenimage.ui

import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.AudioFile
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Pause
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.RecordVoiceOver
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Replay
import androidx.compose.material.icons.outlined.Share
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tiggy.qwenimage.R
import com.tiggy.qwenimage.SpeechUiState
import com.tiggy.qwenimage.SpeechViewModel
import com.tiggy.qwenimage.data.SpeechClip
import com.tiggy.qwenimage.data.SpeechFamily
import com.tiggy.qwenimage.data.SpeechJob
import com.tiggy.qwenimage.data.SpeechSettings
import com.tiggy.qwenimage.data.SpeechTaskMode
import com.tiggy.qwenimage.data.formatBytesCompact
import com.tiggy.qwenimage.engine.MediaExportBridge
import kotlinx.coroutines.launch
import java.io.File
import java.util.Locale
import kotlin.math.roundToInt
import kotlin.random.Random

private enum class SpeechSheet { Model, Voice, Params }

private sealed interface SpeechBlock {
    val key: String
    val createdAt: Long

    data class Done(val clip: SpeechClip) : SpeechBlock {
        override val key: String = "clip-${clip.id}"
        override val createdAt: Long = clip.createdAt
    }

    data class Pending(val job: SpeechJob) : SpeechBlock {
        override val key: String = "job-${job.id}"
        override val createdAt: Long = job.createdAt
    }
}

@Composable
fun SpeechWorkspace(
    viewModel: SpeechViewModel,
    onMenu: (() -> Unit)?,
    onModels: () -> Unit,
    onSwitchMode: (() -> Unit)? = null
) {
    val state by viewModel.state.collectAsStateWithLifecycle()
    val settings = state.settings
    val family = state.activeFamily
    val activeCustomModel = state.customModels.firstOrNull { it.id == settings.modelId }
    val modelLabel = activeCustomModel?.name ?: "Ming-3.0-tts 0.5B"
    val missing = remember(state.running, state.builtInModelStatus, settings.modelId, state.customModels) {
        viewModel.missingComponents()
    }
    val ready = missing.isEmpty()

    var sheet by remember { mutableStateOf<SpeechSheet?>(null) }
    var pendingDelete by remember { mutableStateOf<SpeechClip?>(null) }
    val listState = rememberLazyListState()

    val refAudioPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) viewModel.importReferenceAudio(uri)
    }

    val blocks = remember(state.clips, state.activeJob) {
        buildList<SpeechBlock> {
            addAll(state.clips.map { SpeechBlock.Done(it) })
            state.activeJob?.let { add(SpeechBlock.Pending(it)) }
        }.sortedBy { it.createdAt }
    }
    val lead = if (ready) 0 else 1
    LaunchedEffect(blocks.size) {
        if (blocks.isNotEmpty()) listState.scrollToItem(blocks.size - 1 + lead, 100_000)
    }

    val modeLabel = when (settings.mode) {
        SpeechTaskMode.Speak -> tr(R.string.voice_mode_speak)
        SpeechTaskMode.Clone -> tr(R.string.voice_mode_clone)
        SpeechTaskMode.Design -> tr(R.string.voice_mode_design)
    }
    val hasVoiceCustomization = settings.voiceId.isNotBlank() || settings.emotion.isNotBlank() ||
        settings.dialect.isNotBlank() || settings.speed.isNotBlank() || settings.pitch.isNotBlank() ||
        settings.instruct.isNotBlank() || settings.referenceAudioPath.isNotBlank()

    val cloneNeedsRef = settings.mode == SpeechTaskMode.Clone && settings.referenceAudioPath.isBlank()
    val designNeedsInstruct = settings.mode == SpeechTaskMode.Design && settings.instruct.isBlank()
    val sendEnabled = ready && !state.importingRef && settings.text.isNotBlank() && !cloneNeedsRef && !designNeedsInstruct

    WorkspaceScaffold(
        title = tr(R.string.nav_voice),
        subtitle = if (ready) tr(R.string.common_on_device_tag, modelLabel) else tr(R.string.common_model_not_ready_tag, modelLabel),
        onMenu = onMenu,
        onTitleClick = onSwitchMode,
        titleDropdownCue = onSwitchMode != null,
        composer = { haze ->
            val showContextStrip = settings.mode == SpeechTaskMode.Clone ||
                settings.mode == SpeechTaskMode.Design ||
                state.importingRef ||
                state.error != null
            val status: (@Composable () -> Unit)? = if (showContextStrip) ({
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (settings.mode == SpeechTaskMode.Clone) {
                        SpeechCloneStrip(
                            label = settings.referenceAudioLabel,
                            hasAudio = settings.referenceAudioPath.isNotBlank(),
                            importing = state.importingRef,
                            referenceText = settings.referenceText,
                            onPick = { refAudioPicker.launch(arrayOf("audio/*")) },
                            onClear = viewModel::clearReferenceAudio,
                            onReferenceTextChange = viewModel::setReferenceText,
                            transcriptRequired = family == SpeechFamily.BreezeTts
                        )
                    } else if (settings.mode == SpeechTaskMode.Design) {
                        OmniTextField(
                            value = settings.instruct,
                            onValueChange = viewModel::setInstruct,
                            label = tr(R.string.voice_design_desc_label),
                            placeholder = tr(R.string.voice_design_desc_hint),
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    state.error?.let { err ->
                        Text(err, color = OmniColors.Danger, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }) else null

            OmniComposer(
                hazeState = haze,
                value = settings.text,
                onValueChange = viewModel::setText,
                placeholder = tr(R.string.voice_input_placeholder),
                onSend = viewModel::startSynthesis,
                sendEnabled = sendEnabled,
                running = state.running,
                onStop = viewModel::cancelSynthesis,
                status = status,
                tools = {
                    ComposerChip(modelLabel.take(12), onClick = { sheet = SpeechSheet.Model })
                    ComposerChip(
                        label = modeLabel,
                        onClick = { sheet = SpeechSheet.Voice },
                        icon = Icons.Outlined.RecordVoiceOver,
                        selected = hasVoiceCustomization
                    )
                    if (settings.mode == SpeechTaskMode.Clone) {
                        ComposerChip(
                            label = if (settings.referenceAudioPath.isNotBlank()) settings.referenceAudioLabel.take(10) else tr(R.string.voice_pick_ref),
                            onClick = { refAudioPicker.launch(arrayOf("audio/*")) },
                            icon = Icons.Outlined.AudioFile,
                            selected = settings.referenceAudioPath.isNotBlank()
                        )
                    }
                    ComposerChip(
                        label = "",
                        onClick = { sheet = SpeechSheet.Params },
                        icon = Icons.Outlined.Tune,
                        contentDescription = tr(R.string.common_parameters)
                    )
                }
            )
        }
    ) { inner ->
        if (blocks.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(inner), contentAlignment = Alignment.Center) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    modifier = Modifier.padding(horizontal = 24.dp)
                ) {
                    Text(tr(R.string.voice_empty_title), color = OmniColors.Ink, style = MaterialTheme.typography.titleMedium)
                    Text(tr(R.string.voice_empty_subtitle), color = OmniColors.Muted, style = MaterialTheme.typography.bodySmall)
                    if (!ready) {
                        SpeechModelNote(
                            modelLabel = modelLabel,
                            isBuiltInSelected = settings.modelId.isBlank(),
                            missing = missing,
                            onDownloadBuiltIn = viewModel::downloadBuiltInModel,
                            onModels = onModels
                        )
                    }
                }
            }
        } else {
            LazyColumn(
                state = listState,
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp,
                    top = inner.calculateTopPadding() + 12.dp,
                    bottom = inner.calculateBottomPadding() + 12.dp
                ),
                verticalArrangement = Arrangement.spacedBy(18.dp)
            ) {
                if (!ready) {
                    item(key = "speech-model-note") {
                        ReadingColumn {
                            SpeechModelNote(
                                modelLabel = modelLabel,
                                isBuiltInSelected = settings.modelId.isBlank(),
                                missing = missing,
                                onDownloadBuiltIn = viewModel::downloadBuiltInModel,
                                onModels = onModels
                            )
                        }
                    }
                }
                items(blocks, key = { it.key }) { block ->
                    ReadingColumn {
                        when (block) {
                            is SpeechBlock.Done -> {
                                val clip = block.clip
                                val loaded = state.nowPlayingClip?.id == clip.id
                                SpeechClipCard(
                                    clip = clip,
                                    loaded = loaded,
                                    playing = loaded && state.isPlaying,
                                    positionMs = if (loaded) state.positionMs else 0,
                                    durationMs = if (loaded && state.durationMs > 0) state.durationMs else (clip.durationSec * 1000f).toInt(),
                                    onPlay = { viewModel.playClip(clip) },
                                    onSeek = viewModel::seekTo,
                                    onReuse = { viewModel.reuseClip(clip) },
                                    onDelete = { pendingDelete = clip }
                                )
                            }
                            is SpeechBlock.Pending -> {
                                SpeechJobCard(
                                    job = block.job,
                                    onCancel = viewModel::cancelSynthesis
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    when (sheet) {
        SpeechSheet.Model -> SpeechModelSheet(
            state = state,
            onSelect = { id ->
                viewModel.selectModel(id)
                sheet = null
            },
            onModels = {
                sheet = null
                onModels()
            },
            onDismiss = { sheet = null }
        )
        SpeechSheet.Voice -> SpeechVoiceSheet(
            state = state,
            viewModel = viewModel,
            onPickRef = { refAudioPicker.launch(arrayOf("audio/*")) },
            onDismiss = { sheet = null }
        )
        SpeechSheet.Params -> SpeechParamsSheet(
            state = state,
            viewModel = viewModel,
            onDismiss = { sheet = null }
        )
        null -> Unit
    }

    pendingDelete?.let { clip ->
        AlertDialog(
            onDismissRequest = { pendingDelete = null },
            containerColor = OmniColors.Raised,
            title = { Text(tr(R.string.voice_delete_title), color = OmniColors.Ink) },
            text = { Text(clip.text.take(80), color = OmniColors.Muted, maxLines = 2, overflow = TextOverflow.Ellipsis) },
            confirmButton = {
                TextButton(onClick = { viewModel.deleteClip(clip); pendingDelete = null }) {
                    Text(tr(R.string.common_delete), color = OmniColors.Danger)
                }
            },
            dismissButton = {
                TextButton(onClick = { pendingDelete = null }) { Text(tr(R.string.common_cancel)) }
            }
        )
    }
}

@Composable
private fun SpeechModelNote(
    modelLabel: String,
    isBuiltInSelected: Boolean,
    missing: List<String>,
    onDownloadBuiltIn: () -> Unit,
    onModels: () -> Unit
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(top = 6.dp)) {
        Text(
            tr(R.string.voice_missing_model_fmt, modelLabel, missing.joinToString(", ")),
            color = OmniColors.Muted,
            style = MaterialTheme.typography.bodySmall
        )
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            if (isBuiltInSelected) {
                TextButton(onClick = onDownloadBuiltIn) { Text(tr(R.string.voice_download_ming_cta)) }
            }
            TextButton(onClick = onModels) { Text(tr(R.string.common_open_models)) }
        }
    }
}

@Composable
private fun SpeechCloneStrip(
    label: String,
    hasAudio: Boolean,
    importing: Boolean,
    referenceText: String,
    transcriptRequired: Boolean,
    onPick: () -> Unit,
    onClear: () -> Unit,
    onReferenceTextChange: (String) -> Unit
) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Surface(
            onClick = onPick,
            shape = RoundedCornerShape(10.dp),
            color = OmniColors.Field,
            border = BorderStroke(0.5.dp, OmniColors.Line),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (importing) {
                    CircularProgressIndicator(Modifier.size(16.dp), color = OmniColors.Accent, strokeWidth = 2.dp)
                } else {
                    Icon(Icons.Outlined.AudioFile, null, tint = if (hasAudio) OmniColors.Accent else OmniColors.Muted, modifier = Modifier.size(18.dp))
                }
                Text(
                    text = when {
                        importing -> tr(R.string.voice_ref_decoding)
                        hasAudio -> tr(R.string.voice_ref_selected_fmt, label.ifBlank { "reference.wav" })
                        else -> tr(R.string.voice_ref_pick_hint)
                    },
                    color = if (hasAudio) OmniColors.Ink else OmniColors.Muted,
                    style = MaterialTheme.typography.bodySmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f)
                )
                if (hasAudio && !importing) {
                    IconButton(onClick = onClear, modifier = Modifier.size(28.dp)) {
                        Icon(Icons.Outlined.Close, tr(R.string.common_clear), tint = OmniColors.Dim, modifier = Modifier.size(16.dp))
                    }
                }
            }
        }
        if (hasAudio) {
            OmniTextField(
                value = referenceText,
                onValueChange = onReferenceTextChange,
                label = if (transcriptRequired) tr(R.string.voice_ref_text_required) else tr(R.string.voice_ref_text_optional),
                placeholder = tr(R.string.voice_ref_text_hint),
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

@Composable
private fun SpeechJobCard(job: SpeechJob, onCancel: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(14.dp),
        color = OmniColors.Raised,
        border = BorderStroke(0.5.dp, OmniColors.Line),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(job.text, color = OmniColors.Ink, style = MaterialTheme.typography.bodyMedium, maxLines = 3, overflow = TextOverflow.Ellipsis)
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(
                    job.stageDescription.ifBlank { tr(R.string.voice_synthesizing) },
                    color = OmniColors.Muted,
                    style = MaterialTheme.typography.labelMedium,
                    modifier = Modifier.weight(1f)
                )
                TextButton(onClick = onCancel) {
                    Text(tr(R.string.common_cancel), color = OmniColors.Danger)
                }
            }
            if (job.progress != null) {
                LinearProgressIndicator(
                    progress = { job.progress.coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth(),
                    color = OmniColors.Accent,
                    trackColor = OmniColors.Field
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth(),
                    color = OmniColors.Accent,
                    trackColor = OmniColors.Field
                )
            }
        }
    }
}

@Composable
private fun SpeechClipCard(
    clip: SpeechClip,
    loaded: Boolean,
    playing: Boolean,
    positionMs: Int,
    durationMs: Int,
    onPlay: () -> Unit,
    onSeek: (Int) -> Unit,
    onReuse: () -> Unit,
    onDelete: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showShareMenu by remember { mutableStateOf(false) }
    val shareTitle = tr(R.string.voice_share_title)
    val convertingToast = tr(R.string.export_converting_m4a)
    val exportFailedFmt = tr(R.string.export_failed_fmt, "%s")

    val meta = buildList {
        add(clip.modelLabel)
        if (clip.voiceSummary.isNotBlank()) add(clip.voiceSummary)
        if (clip.durationSec > 0f) add(formatMediaDuration(clip.durationSec))
        if (clip.sampleRate > 0) add(String.format(Locale.US, "%.1f kHz", clip.sampleRate / 1000f))
    }.joinToString(" · ")

    Surface(
        shape = RoundedCornerShape(14.dp),
        color = OmniColors.Raised,
        border = BorderStroke(0.5.dp, OmniColors.Line),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(clip.text, color = OmniColors.Ink, style = MaterialTheme.typography.bodyMedium, maxLines = 4, overflow = TextOverflow.Ellipsis)
            Text(meta, color = OmniColors.Dim, style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)

            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Surface(
                    onClick = onPlay,
                    shape = CircleShape,
                    color = OmniColors.Accent,
                    modifier = Modifier.size(38.dp)
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            if (playing) Icons.Outlined.Pause else Icons.Outlined.PlayArrow,
                            contentDescription = if (playing) tr(R.string.common_pause) else tr(R.string.common_play),
                            tint = OmniColors.OnAccent,
                            modifier = Modifier.size(20.dp)
                        )
                    }
                }
                val safeMax = durationMs.coerceAtLeast(1).toFloat()
                val sliderVal = positionMs.coerceIn(0, durationMs.coerceAtLeast(1)).toFloat()
                Slider(
                    value = sliderVal,
                    onValueChange = { if (loaded) onSeek(it.roundToInt()) },
                    valueRange = 0f..safeMax,
                    enabled = loaded && durationMs > 0,
                    colors = SliderDefaults.colors(
                        thumbColor = OmniColors.Accent,
                        activeTrackColor = OmniColors.Accent,
                        inactiveTrackColor = OmniColors.Field
                    ),
                    modifier = Modifier.weight(1f)
                )
                Text(
                    "${formatSpeechTime(positionMs)} / ${formatSpeechTime(durationMs)}",
                    color = OmniColors.Muted,
                    style = MaterialTheme.typography.labelSmall
                )
            }

            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
                verticalAlignment = Alignment.CenterVertically
            ) {
                IconButton(onClick = onReuse, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Outlined.Replay, tr(R.string.video_reuse_prompt), tint = OmniColors.Muted, modifier = Modifier.size(18.dp))
                }
                Box {
                    IconButton(onClick = { showShareMenu = true }, modifier = Modifier.size(36.dp)) {
                        Icon(Icons.Outlined.Share, tr(R.string.common_share), tint = OmniColors.Muted, modifier = Modifier.size(18.dp))
                    }
                    DropdownMenu(expanded = showShareMenu, onDismissRequest = { showShareMenu = false }) {
                        DropdownMenuItem(
                            text = { Text(tr(R.string.export_share_wav)) },
                            onClick = {
                                showShareMenu = false
                                runCatching { shareMediaFile(context, File(clip.audioPath), "audio/wav", shareTitle) }
                            }
                        )
                        DropdownMenuItem(
                            text = { Text(tr(R.string.export_share_m4a)) },
                            onClick = {
                                showShareMenu = false
                                scope.launch {
                                    Toast.makeText(context, convertingToast, Toast.LENGTH_SHORT).show()
                                    runCatching {
                                        val src = File(clip.audioPath)
                                        val cached = File(MediaExportBridge.exportDir(context), "${src.nameWithoutExtension}_${src.lastModified()}.m4a")
                                        val m4a = if (cached.isFile && cached.length() > 0L) cached else MediaExportBridge.exportWavToM4a(src, cached)
                                        shareMediaFile(context, m4a, "audio/mp4", shareTitle)
                                    }.onFailure { err ->
                                        Toast.makeText(context, String.format(exportFailedFmt, err.message ?: ""), Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        )
                    }
                }
                IconButton(onClick = onDelete, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Outlined.DeleteOutline, tr(R.string.common_delete), tint = OmniColors.Dim, modifier = Modifier.size(18.dp))
                }
            }
        }
    }
}

@Composable
private fun SpeechModelSheet(
    state: SpeechUiState,
    onSelect: (String) -> Unit,
    onModels: () -> Unit,
    onDismiss: () -> Unit
) {
    OmniSheet(tr(R.string.voice_select_model), onDismiss) {
        Column(
            Modifier.heightIn(max = 460.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(4.dp)
        ) {
            val builtInReady = state.builtInModelStatus?.ready == true
            val builtInDetail = if (builtInReady) {
                tr(R.string.voice_ming_builtin_ready)
            } else {
                tr(R.string.voice_ming_builtin_hint)
            }
            SpeechModelOptionRow(
                title = "Ming-3.0-tts 0.5B (Q8_0)",
                detail = builtInDetail,
                selected = state.settings.modelId.isBlank(),
                onClick = { onSelect("") }
            )
            state.customModels.forEach { model ->
                HorizontalDivider(thickness = 0.5.dp, color = OmniColors.Line)
                SpeechModelOptionRow(
                    title = model.name,
                    detail = "${formatBytesCompact(model.totalBytes)} · ${model.repo}",
                    selected = state.settings.modelId == model.id,
                    onClick = { onSelect(model.id) }
                )
            }
            Spacer(Modifier.height(8.dp))
            TextButton(onClick = onModels, modifier = Modifier.align(Alignment.End)) {
                Text(tr(R.string.voice_discover_more_models))
            }
        }
    }
}

@Composable
private fun SpeechModelOptionRow(title: String, detail: String, selected: Boolean, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = RoundedCornerShape(10.dp),
        color = if (selected) OmniColors.AccentSoft else androidx.compose.ui.graphics.Color.Transparent,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            Modifier.padding(horizontal = 12.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(title, color = if (selected) OmniColors.Accent else OmniColors.Ink, style = MaterialTheme.typography.bodyLarge, fontWeight = if (selected) FontWeight.Medium else FontWeight.Normal)
                Text(detail, color = OmniColors.Muted, style = MaterialTheme.typography.labelSmall)
            }
            if (selected) {
                Icon(Icons.Outlined.Check, null, tint = OmniColors.Accent, modifier = Modifier.size(18.dp))
            }
        }
    }
}

@Composable
private fun SpeechVoiceSheet(
    state: SpeechUiState,
    viewModel: SpeechViewModel,
    onPickRef: () -> Unit,
    onDismiss: () -> Unit
) {
    val settings = state.settings
    val family = state.activeFamily
    val allowedModes = remember(family, state.activeQwenVariant) {
        when {
            family == SpeechFamily.Qwen3Tts && state.activeQwenVariant == "base" -> listOf(SpeechTaskMode.Clone)
            family == SpeechFamily.Qwen3Tts && state.activeQwenVariant == "voicedesign" -> listOf(SpeechTaskMode.Design)
            family == SpeechFamily.Qwen3Tts && state.activeQwenVariant == "customvoice" -> listOf(SpeechTaskMode.Speak)
            else -> buildList {
                add(SpeechTaskMode.Speak)
                if (family.supportsClone) add(SpeechTaskMode.Clone)
                if (family.supportsDesign) add(SpeechTaskMode.Design)
            }
        }
    }
    val modeLabels = mapOf(
        SpeechTaskMode.Speak to tr(R.string.voice_mode_speak),
        SpeechTaskMode.Clone to tr(R.string.voice_mode_clone),
        SpeechTaskMode.Design to tr(R.string.voice_mode_design)
    )

    OmniSheet(tr(R.string.voice_style_sheet_title), onDismiss) {
        Column(
            Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (allowedModes.size > 1) {
                SectionLabel(tr(R.string.voice_mode_section))
                OmniTabs(
                    items = allowedModes,
                    selected = if (settings.mode in allowedModes) settings.mode else allowedModes.first(),
                    label = { modeLabels[it] ?: it.name },
                    onSelect = viewModel::setMode
                )
            }

            if (settings.mode == SpeechTaskMode.Clone) {
                SectionLabel(tr(R.string.voice_clone_section))
                SpeechCloneStrip(
                    label = settings.referenceAudioLabel,
                    hasAudio = settings.referenceAudioPath.isNotBlank(),
                    importing = state.importingRef,
                    referenceText = settings.referenceText,
                    transcriptRequired = family == SpeechFamily.BreezeTts,
                    onPick = onPickRef,
                    onClear = viewModel::clearReferenceAudio,
                    onReferenceTextChange = viewModel::setReferenceText
                )
            }

            if (settings.mode == SpeechTaskMode.Design || (family == SpeechFamily.BreezeTts && settings.mode == SpeechTaskMode.Speak)) {
                SectionLabel(tr(R.string.voice_design_desc_label))
                OmniTextField(
                    value = settings.instruct,
                    onValueChange = viewModel::setInstruct,
                    label = tr(R.string.voice_design_desc_label),
                    placeholder = tr(R.string.voice_design_desc_hint),
                    modifier = Modifier.fillMaxWidth()
                )
            }

            if (family.builtInVoices.isNotEmpty() && settings.mode == SpeechTaskMode.Speak) {
                SectionLabel(tr(R.string.voice_builtin_speakers))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        ComposerChip(
                            label = tr(R.string.voice_auto_default),
                            onClick = { viewModel.setVoiceId("") },
                            selected = settings.voiceId.isBlank()
                        )
                    }
                    items(family.builtInVoices) { vid ->
                        ComposerChip(
                            label = vid,
                            onClick = { viewModel.setVoiceId(vid) },
                            selected = settings.voiceId == vid
                        )
                    }
                }
            }

            if (family.supportsDialectControls && settings.mode != SpeechTaskMode.Design) {
                SectionLabel(tr(R.string.voice_dialect_section))
                val dialects = listOf(
                    "" to tr(R.string.voice_dialect_standard),
                    "cantonese" to tr(R.string.voice_dialect_cantonese),
                    "chuanyu dialect" to tr(R.string.voice_dialect_sichuan)
                )
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(dialects) { (wire, label) ->
                        ComposerChip(
                            label = label,
                            onClick = { viewModel.setDialect(wire) },
                            selected = settings.dialect == wire
                        )
                    }
                }
            }

            if (family.supportsEmotionControls && settings.mode != SpeechTaskMode.Design) {
                SectionLabel(tr(R.string.voice_emotion_section))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    item {
                        ComposerChip(
                            label = tr(R.string.voice_auto_default),
                            onClick = { viewModel.setEmotion("") },
                            selected = settings.emotion.isBlank()
                        )
                    }
                    items(SpeechSettings.MING_EMOTION_PRESETS) { emo ->
                        ComposerChip(
                            label = emo,
                            onClick = { viewModel.setEmotion(emo) },
                            selected = settings.emotion == emo
                        )
                    }
                }
            }

            if (family.supportsBasicControls && settings.mode != SpeechTaskMode.Design) {
                SectionLabel(tr(R.string.voice_speed_section))
                val speeds = listOf("" to tr(R.string.voice_auto_default), "慢速" to tr(R.string.voice_speed_slow), "中速" to tr(R.string.voice_speed_normal), "快速" to tr(R.string.voice_speed_fast))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(speeds) { (wire, label) ->
                        ComposerChip(
                            label = label,
                            onClick = { viewModel.setSpeed(wire) },
                            selected = settings.speed == wire
                        )
                    }
                }
            }

            if (family == SpeechFamily.Ming3Tts) {
                SectionLabel(tr(R.string.voice_paralinguistic_section))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(SpeechSettings.MING_PARALINGUISTIC_TAGS) { tag ->
                        ComposerChip(
                            label = tag,
                            onClick = { viewModel.appendTag(tag) }
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun SpeechParamsSheet(
    state: SpeechUiState,
    viewModel: SpeechViewModel,
    onDismiss: () -> Unit
) {
    val settings = state.settings
    val family = state.activeFamily
    OmniSheet(tr(R.string.common_parameters), onDismiss) {
        Column(
            Modifier.heightIn(max = 500.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            if (family.defaultLanguages.size > 1) {
                SectionLabel(tr(R.string.voice_language_section))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    items(family.defaultLanguages) { lang ->
                        val label = if (lang == "auto") tr(R.string.voice_auto_default) else lang.uppercase(Locale.ROOT)
                        ComposerChip(
                            label = label,
                            onClick = { viewModel.setLanguage(lang) },
                            selected = settings.language.equals(lang, ignoreCase = true)
                        )
                    }
                }
            }

            if (family == SpeechFamily.Ming3Tts || family == SpeechFamily.BreezeTts || family == SpeechFamily.VoxCpm2) {
                SettingRow(
                    title = tr(R.string.voice_guidance_scale),
                    detail = String.format(Locale.US, "%.1f", settings.guidanceScale)
                )
                Slider(
                    value = settings.guidanceScale,
                    onValueChange = { viewModel.setGuidanceScale((it * 10f).roundToInt() / 10f) },
                    valueRange = 0.5f..4.0f
                )
            }

            SettingRow(
                title = tr(R.string.settings_music_threads),
                detail = tr(R.string.settings_music_threads_detail, settings.threads)
            )
            Slider(
                value = settings.threads.toFloat(),
                onValueChange = { viewModel.setThreads(it.roundToInt()) },
                valueRange = 2f..8f,
                steps = 5
            )

            SettingRow(
                title = tr(R.string.voice_vulkan_title),
                detail = tr(R.string.voice_vulkan_desc),
                trailing = {
                    Switch(
                        checked = settings.useVulkan,
                        onCheckedChange = viewModel::setUseVulkan
                    )
                }
            )

            Row(verticalAlignment = Alignment.CenterVertically) {
                SettingRow(
                    title = tr(R.string.common_seed),
                    detail = settings.seed.toString(),
                    modifier = Modifier.weight(1f)
                )
                IconButton(
                    onClick = { viewModel.setSeed(Random.nextLong(1L, 999_999L)) },
                    modifier = Modifier.semantics { contentDescription = "Randomize seed" }
                ) {
                    Icon(Icons.Outlined.Refresh, null, tint = OmniColors.Muted)
                }
            }
        }
    }
}

private fun formatSpeechTime(timeMs: Int): String {
    val totalSeconds = (timeMs.coerceAtLeast(0) + 500) / 1000
    return String.format(Locale.getDefault(), "%02d:%02d", totalSeconds / 60, totalSeconds % 60)
}
