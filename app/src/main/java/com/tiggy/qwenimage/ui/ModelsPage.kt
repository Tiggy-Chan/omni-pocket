package com.tiggy.qwenimage.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.OpenInNew
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.CloudDownload
import androidx.compose.material.icons.outlined.ExpandLess
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.material.icons.outlined.FileOpen
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Language
import androidx.compose.material.icons.outlined.Lock
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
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
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.tiggy.qwenimage.DecisionPhase
import com.tiggy.qwenimage.DecisionViewModel
import com.tiggy.qwenimage.LlmViewModel
import com.tiggy.qwenimage.ImageEnhanceViewModel
import com.tiggy.qwenimage.ModelHubUiState
import com.tiggy.qwenimage.ModelHubViewModel
import com.tiggy.qwenimage.OcrViewModel
import com.tiggy.qwenimage.QwenUiState
import com.tiggy.qwenimage.QwenViewModel
import com.tiggy.qwenimage.R
import com.tiggy.qwenimage.SpeechViewModel
import com.tiggy.qwenimage.TranscribeViewModel
import com.tiggy.qwenimage.data.ActiveDownloadState
import com.tiggy.qwenimage.data.BenchmarkModality
import com.tiggy.qwenimage.data.DeviceFitLevel
import com.tiggy.qwenimage.data.DeviceHardwareSnapshot
import com.tiggy.qwenimage.data.GenerationBackend
import com.tiggy.qwenimage.data.HfRepoOption
import com.tiggy.qwenimage.data.HfRepoSummary
import com.tiggy.qwenimage.data.HubMirrorMode
import com.tiggy.qwenimage.data.HubModelType
import com.tiggy.qwenimage.data.HubSearchCategory
import com.tiggy.qwenimage.data.HubSearchSort
import com.tiggy.qwenimage.data.HuggingFaceHubClient
import com.tiggy.qwenimage.data.InstalledHubModel
import com.tiggy.qwenimage.data.InstalledHubModelsRepository
import com.tiggy.qwenimage.data.LiveBoardSource
import com.tiggy.qwenimage.data.LiveChatTier
import com.tiggy.qwenimage.data.LiveImageTrack
import com.tiggy.qwenimage.data.LiveLeaderboardClient
import com.tiggy.qwenimage.data.LiveLeaderboardEntry
import com.tiggy.qwenimage.data.LiveLeaderboardSnapshot
import com.tiggy.qwenimage.data.LiveMusicTrack
import com.tiggy.qwenimage.data.LiveSpeechTrack
import com.tiggy.qwenimage.data.LlmModelStatus
import com.tiggy.qwenimage.data.LocalImportKind
import com.tiggy.qwenimage.data.LocalModelImporter
import com.tiggy.qwenimage.data.ModelBenchmarkCatalog
import com.tiggy.qwenimage.data.ModelBenchmarkEntry
import com.tiggy.qwenimage.data.ModelStorageConfig
import com.tiggy.qwenimage.data.ModelStorageMode
import com.tiggy.qwenimage.data.formatBytesCompact
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class ModelsPageTab(@StringRes val labelRes: Int) {
    Installed(R.string.models_tab_local),
    Discover(R.string.models_tab_discover),
    Reference(R.string.models_tab_benchmarks)
}

private enum class LocalModelFilter(@StringRes val labelRes: Int) {
    All(R.string.models_filter_all),
    Chat(R.string.nav_chat),
    Decision(R.string.nav_decision),
    Image(R.string.nav_image),
    Music(R.string.nav_music),
    Video(R.string.nav_video),
    Voice(R.string.nav_voice),
    Transcribe(R.string.nav_transcribe),
    Ocr(R.string.nav_ocr),
    Embedding(R.string.models_cat_embedding)
}

private enum class ReferenceSourceTab(@StringRes val labelRes: Int) {
    ArtificialAnalysis(R.string.ref_source_aa),
    JevDecisionIndex(R.string.ref_source_jev),
    HfOpenLlm(R.string.ref_source_hf_llm),
    OnDeviceGuide(R.string.ref_source_edge)
}

private enum class BuiltInDeleteTarget(val label: String) {
    Decision("Elephant-1 9B"),
    Qwen("Qwen-Image"),
    Moss("MOSS-Image"),
    Yue2("YuE2-3B"),
    Wan("Wan2.2"),
    MingTts("Ming-3.0-tts 0.5B"),
    SenseVoice("SenseVoice-Small"),
    Lfm3Audio("LFM3-Audio 2B"),
    PaddleOcr("PaddleOCR-VL 1.8"),
    Esrgan("Real-ESRGAN 4×"),
    BiRefNet("BiRefNet-lite")
}

private fun HubModelType.matchesFilter(filter: LocalModelFilter): Boolean = when (filter) {
    LocalModelFilter.All -> true
    LocalModelFilter.Chat -> this == HubModelType.GgufChat || this == HubModelType.MnnChat
    LocalModelFilter.Decision -> this == HubModelType.DecisionGguf
    LocalModelFilter.Image -> this == HubModelType.SdImage || this == HubModelType.ImageUpscaler || this == HubModelType.ImageMatting
    LocalModelFilter.Music -> this == HubModelType.MusicAudio
    LocalModelFilter.Video -> this == HubModelType.VideoWan
    LocalModelFilter.Voice -> this == HubModelType.SpeechTts || this == HubModelType.SpeechS2S
    LocalModelFilter.Transcribe -> this == HubModelType.SpeechAsr
    LocalModelFilter.Ocr -> this == HubModelType.DocumentOcr
    LocalModelFilter.Embedding -> this == HubModelType.Embedding
}

private fun availableReferenceSources(modality: BenchmarkModality): List<ReferenceSourceTab> = when (modality) {
    BenchmarkModality.Chat -> listOf(
        ReferenceSourceTab.ArtificialAnalysis,
        ReferenceSourceTab.HfOpenLlm,
        ReferenceSourceTab.OnDeviceGuide
    )
    BenchmarkModality.Decision -> listOf(
        ReferenceSourceTab.ArtificialAnalysis,
        ReferenceSourceTab.JevDecisionIndex,
        ReferenceSourceTab.OnDeviceGuide
    )
    BenchmarkModality.Image, BenchmarkModality.Music, BenchmarkModality.Video,
    BenchmarkModality.Speech, BenchmarkModality.Transcribe -> listOf(
        ReferenceSourceTab.ArtificialAnalysis,
        ReferenceSourceTab.OnDeviceGuide
    )
}

/** Unified model management, Hugging Face / hf-mirror discovery, and live leaderboards page. */
@Composable
fun ModelsPage(
    state: QwenUiState,
    viewModel: QwenViewModel,
    llmViewModel: LlmViewModel,
    decisionViewModel: DecisionViewModel,
    hubViewModel: ModelHubViewModel,
    speechViewModel: SpeechViewModel,
    transcribeViewModel: TranscribeViewModel,
    ocrViewModel: OcrViewModel,
    imageEnhanceViewModel: ImageEnhanceViewModel,
    onMenu: (() -> Unit)?,
    onUseHubModel: (InstalledHubModel) -> Unit
) {
    val context = LocalContext.current
    val localized = LocalLocalizedContext.current
    val focusManager = LocalFocusManager.current
    val keyboardController = LocalSoftwareKeyboardController.current
    val llmState by llmViewModel.state.collectAsStateWithLifecycle()
    val decisionState by decisionViewModel.state.collectAsStateWithLifecycle()
    val hubState by hubViewModel.state.collectAsStateWithLifecycle()
    val speechState by speechViewModel.state.collectAsStateWithLifecycle()
    val transcribeState by transcribeViewModel.state.collectAsStateWithLifecycle()
    val ocrState by ocrViewModel.state.collectAsStateWithLifecycle()
    val enhanceState by imageEnhanceViewModel.state.collectAsStateWithLifecycle()

    val notificationPermissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) {}
    val requestNotificationPermissionIfNeeded = {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }

    val openUrl: (String) -> Unit = { url ->
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    var tab by rememberSaveable { mutableStateOf(ModelsPageTab.Installed) }
    val modelsListState = rememberLazyListState()
    val spotlightAnchorNow = LocalSpotlightController.current?.currentStep?.anchor
    LaunchedEffect(spotlightAnchorNow) {
        if (spotlightAnchorNow == SpotlightAnchor.ModelsOverview) {
            tab = ModelsPageTab.Installed
            modelsListState.scrollToItem(0)
        }
    }
    var localFilter by rememberSaveable { mutableStateOf(LocalModelFilter.All) }
    var benchmarkModality by rememberSaveable { mutableStateOf(BenchmarkModality.Chat) }
    var refSource by rememberSaveable { mutableStateOf(ReferenceSourceTab.ArtificialAnalysis) }
    var chatTier by rememberSaveable { mutableStateOf(LiveChatTier.Tiny) }
    var imageTrack by rememberSaveable { mutableStateOf(LiveImageTrack.TextToImage) }
    var musicTrack by rememberSaveable { mutableStateOf(LiveMusicTrack.Vocals) }
    var speechTrack by rememberSaveable { mutableStateOf(LiveSpeechTrack.ControlledVoice) }
    var openWeightsOnly by rememberSaveable { mutableStateOf(false) }

    var deleteChat by remember { mutableStateOf<LlmModelStatus?>(null) }
    var deleteHubModel by remember { mutableStateOf<InstalledHubModel?>(null) }
    var deleteBuiltIn by remember { mutableStateOf<BuiltInDeleteTarget?>(null) }
    var showMirrorSheet by remember { mutableStateOf(false) }
    var showStorageSheet by remember { mutableStateOf(false) }
    var showLocalImportSheet by remember { mutableStateOf(false) }
    var bindMmprojTargetModel by remember { mutableStateOf<InstalledHubModel?>(null) }
    var sourceOpen by rememberSaveable { mutableStateOf(false) }
    var elephantManualOpen by rememberSaveable { mutableStateOf(false) }

    // Keep refSource valid when switching modalities.
    val validSources = remember(benchmarkModality) { availableReferenceSources(benchmarkModality) }
    val activeRefSource = if (refSource in validSources) refSource else validSources.first()

    val qwenFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.importModels(uri)
    }
    val mossFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) viewModel.importMossModels(uri)
    }
    val localFilePicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            showLocalImportSheet = true
            hubViewModel.inspectLocalFile(uri)
        }
    }
    val localFolderPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { uri ->
        if (uri != null) {
            showLocalImportSheet = true
            hubViewModel.inspectLocalFolder(uri)
        }
    }
    val pairedMmprojPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) hubViewModel.attachPairedMmprojToPreview(uri)
    }
    val bindMmprojPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        val target = bindMmprojTargetModel
        bindMmprojTargetModel = null
        if (uri != null && target != null) {
            requestNotificationPermissionIfNeeded()
            hubViewModel.bindMmprojToInstalledModel(target.id, uri) {
                llmViewModel.refreshModels()
            }
        }
    }

    LaunchedEffect(Unit) {
        viewModel.refreshAllModelStatuses()
        llmViewModel.refreshModels()
        decisionViewModel.refreshModel()
        speechViewModel.refreshBuiltInStatus()
        transcribeViewModel.refreshModels()
        ocrViewModel.refreshModels()
        imageEnhanceViewModel.refreshModels()
        hubViewModel.refreshStorage()
    }

    // Automatically load the active live leaderboard when Reference tab is visible.
    LaunchedEffect(tab, activeRefSource, benchmarkModality, chatTier, imageTrack, musicTrack, speechTrack) {
        if (tab == ModelsPageTab.Reference && activeRefSource != ReferenceSourceTab.OnDeviceGuide) {
            val liveSource = when (activeRefSource) {
                ReferenceSourceTab.ArtificialAnalysis -> LiveBoardSource.ArtificialAnalysis
                ReferenceSourceTab.JevDecisionIndex -> LiveBoardSource.JevDecisionIndex
                ReferenceSourceTab.HfOpenLlm -> LiveBoardSource.HfOpenLlm
                ReferenceSourceTab.OnDeviceGuide -> return@LaunchedEffect
            }
            hubViewModel.loadLiveLeaderboard(
                source = liveSource,
                modality = benchmarkModality,
                chatTier = chatTier,
                musicTrack = musicTrack,
                speechTrack = speechTrack,
                imageTrack = imageTrack
            )
        }
    }

    val downloads = hubState.downloads
    val modelTask = state.modelTask
    val modelBusy = modelTask.running
    val hubDeleteBusy = llmState.busy || decisionState.busy || speechState.running || state.activeTask != null
    val activeModelBackend = state.activeTask?.takeIf { it.domain == com.tiggy.qwenimage.data.TaskDomain.Model }?.backend
    val mossTaskActive = activeModelBackend == GenerationBackend.LocalMoss
    val yue2TaskActive = activeModelBackend == GenerationBackend.LocalYue2
    val wanTaskActive = activeModelBackend == GenerationBackend.LocalWan
    val qwenTaskActive = activeModelBackend == null || activeModelBackend == GenerationBackend.LocalQwen
    val showModelTask = modelTask.running || modelTask.error != null
    val qwenStatus = state.modelStatus
    val mossStatus = state.mossModelStatus
    val wanStatus = state.wanModelStatus
    val yue2Status = state.yue2ModelStatus
    val sourceDisplayName = hubState.hubSettings.localizedDisplayName()

    WorkspaceScaffold(
        title = tr(R.string.nav_models),
        subtitle = tr(R.string.models_source_subtitle, sourceDisplayName),
        onMenu = onMenu,
        actionsAnchor = SpotlightAnchor.ModelsMirrorAction,
        actions = {
            TextButton(onClick = { showMirrorSheet = true }, modifier = Modifier.heightIn(min = 48.dp)) {
                Icon(Icons.Outlined.Language, null, tint = OmniColors.Accent, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text(tr(R.string.models_switch_source), color = OmniColors.Accent)
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
            LazyColumn(
                state = modelsListState,
                modifier = Modifier.widthIn(max = ContentMaxWidth).fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp,
                    end = 16.dp,
                    top = padding.calculateTopPadding() + 8.dp,
                    bottom = padding.calculateBottomPadding() + 24.dp
                )
            ) {
                item(key = "page-tabs") {
                    Column(
                        modifier = Modifier.fillMaxWidth().spotlightAnchor(SpotlightAnchor.ModelsOverview),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        OmniTabs(
                            items = ModelsPageTab.entries,
                            selected = tab,
                            label = { localized.getString(it.labelRes) },
                            onSelect = { tab = it }
                        )
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            if (hubState.storage.availableBytes > 0L) {
                                Text(
                                    tr(
                                        R.string.models_storage_line,
                                        formatBytesCompact(hubState.storage.modelsUsedBytes),
                                        formatBytesCompact(hubState.storage.availableBytes)
                                    ),
                                    color = OmniColors.Dim,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.weight(1f).padding(horizontal = 4.dp)
                                )
                            } else {
                                Spacer(Modifier.weight(1f))
                            }
                            if (tab == ModelsPageTab.Installed) {
                                OutlinedButton(
                                    onClick = {
                                        hubViewModel.refreshStoragePermission()
                                        showStorageSheet = true
                                    },
                                    modifier = Modifier.heightIn(min = 34.dp),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(0.5.dp, OmniColors.Line),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = OmniColors.Muted),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Outlined.FolderOpen, null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(4.dp))
                                    Text(tr(R.string.models_storage_dir_short), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                }
                                OutlinedButton(
                                    onClick = {
                                        hubViewModel.clearLocalImport()
                                        showLocalImportSheet = true
                                    },
                                    modifier = Modifier.heightIn(min = 34.dp),
                                    shape = RoundedCornerShape(10.dp),
                                    border = BorderStroke(0.5.dp, OmniColors.Line),
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = OmniColors.Accent),
                                    contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                                ) {
                                    Icon(Icons.Outlined.FileOpen, null, modifier = Modifier.size(15.dp))
                                    Spacer(Modifier.width(5.dp))
                                    Text(tr(R.string.models_import_local), style = MaterialTheme.typography.labelMedium, maxLines = 1)
                                }
                            }
                        }
                    }
                }

                if (downloads.active != null || downloads.lastError != null) {
                    item(key = "active-download") {
                        Spacer(Modifier.height(10.dp))
                        DownloadStatusCard(
                            active = downloads.active,
                            queueSize = downloads.queue.size,
                            error = downloads.lastError,
                            onCancel = hubViewModel::cancelActiveDownload,
                            onDismissError = hubViewModel::clearDownloadError
                        )
                    }
                }

                when (tab) {
                    ModelsPageTab.Installed -> {
                        hubState.deviceHardware?.takeIf { it.totalRamGb > 0.0 }?.let { hw ->
                            item(key = "ram-starter-guide") {
                                val ramGb = hw.totalRamGb
                                val adviceRes = when {
                                    ramGb >= 16.0 -> R.string.models_ram_guide_high
                                    ramGb >= 11.0 -> R.string.models_ram_guide_mid
                                    else -> R.string.models_ram_guide_low
                                }
                                val starterPicks = remember(ramGb) {
                                    ModelBenchmarkCatalog.starterRecommendationsForRam(ramGb)
                                }
                                Surface(
                                    shape = RoundedCornerShape(12.dp),
                                    color = OmniColors.Field,
                                    border = BorderStroke(0.5.dp, OmniColors.Line),
                                    modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
                                ) {
                                    Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                        Text(
                                            tr(R.string.models_ram_guide_title, String.format(Locale.US, "%.0f", ramGb)),
                                            color = OmniColors.Ink,
                                            style = MaterialTheme.typography.labelMedium,
                                            fontWeight = FontWeight.Medium
                                        )
                                        Text(
                                            tr(adviceRes),
                                            color = OmniColors.Muted,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                            items(starterPicks, key = { "${it.modality.name}-${it.label}" }) { pick ->
                                                ComposerChip(
                                                    label = "${pick.modality.localizedLabel()} · ${pick.label} (${pick.sizeHint})",
                                                    onClick = {
                                                        if (pick.repo != null && pick.category != null) {
                                                            hubViewModel.inspectRepo(pick.repo, pick.category)
                                                        } else {
                                                            localFilter = when (pick.builtInFilter) {
                                                                BenchmarkModality.Chat -> LocalModelFilter.Chat
                                                                BenchmarkModality.Decision -> LocalModelFilter.Decision
                                                                BenchmarkModality.Image -> LocalModelFilter.Image
                                                                BenchmarkModality.Music -> LocalModelFilter.Music
                                                                BenchmarkModality.Video -> LocalModelFilter.Video
                                                                BenchmarkModality.Speech -> LocalModelFilter.Voice
                                                                BenchmarkModality.Transcribe -> LocalModelFilter.Transcribe
                                                                null -> LocalModelFilter.All
                                                            }
                                                        }
                                                    }
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }

                        item(key = "local-modality-filter") {
                            LazyRow(
                                modifier = Modifier.fillMaxWidth().padding(top = 12.dp, bottom = 4.dp),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                items(LocalModelFilter.entries) { filter ->
                                    ComposerChip(
                                        label = localized.getString(filter.labelRes),
                                        onClick = { localFilter = filter },
                                        selected = localFilter == filter
                                    )
                                }
                            }
                        }

                        val filteredHub = hubState.installedModels.filter { it.type.matchesFilter(localFilter) }
                        if (filteredHub.isNotEmpty()) {
                            item(key = "hub-installed-label") {
                                SectionLabel(tr(R.string.common_community_downloaded), Modifier.padding(top = 12.dp))
                            }
                            items(filteredHub, key = { "hub-${it.id}" }) { model ->
                                val sourceLabel = when {
                                    model.isLinkedExternal || model.repo == InstalledHubModelsRepository.EXTERNAL_LINK_REPO_TAG ->
                                        tr(R.string.models_source_linked)
                                    model.repo == LocalModelImporter.LOCAL_REPO_TAG ->
                                        tr(R.string.models_source_local)
                                    else -> model.repo
                                }
                                val hasMmproj = model.type == HubModelType.GgufChat && !model.metadata["mmprojFile"].isNullOrBlank()
                                val visionSuffix = if (hasMmproj) " · ${tr(R.string.models_vision_badge)}" else ""
                                ModelRow(
                                    name = model.name,
                                    status = "${model.type.localizedLabel()}$visionSuffix · ${formatBytesCompact(model.totalBytes)} · $sourceLabel",
                                    ready = true,
                                    trailing = {
                                        if (model.type == HubModelType.GgufChat) {
                                            ModelButton(
                                                text = if (hasMmproj) tr(R.string.models_replace_mmproj) else tr(R.string.models_bind_mmproj),
                                                onClick = {
                                                    bindMmprojTargetModel = model
                                                    bindMmprojPicker.launch(arrayOf("*/*"))
                                                },
                                                enabled = !hubDeleteBusy
                                            )
                                        }
                                        ModelButton(tr(R.string.common_use), { onUseHubModel(model) })
                                        ModelButton(
                                            text = if (model.isLinkedExternal) tr(R.string.models_unlink_short) else tr(R.string.common_delete),
                                            onClick = { deleteHubModel = model },
                                            enabled = !hubDeleteBusy,
                                            danger = true
                                        )
                                    }
                                )
                            }
                        }

                        if (localFilter == LocalModelFilter.All || localFilter == LocalModelFilter.Chat) {
                            item(key = "chat-label") { SectionLabel(tr(R.string.models_sec_chat_builtin), Modifier.padding(top = 16.dp)) }
                            items(llmState.models, key = { "chat-${it.spec.id}" }) { status ->
                                val dlId = "builtin-llm:${status.spec.id}"
                                val queued = downloads.isPendingOrActive(dlId)
                                val complete = status.present == status.spec.artifacts.size
                                ModelRow(
                                    name = status.spec.name,
                                    status = status.localizedStatus(),
                                    ready = status.ready,
                                    trailing = {
                                        when {
                                            queued -> ModelButton(tr(R.string.common_cancel), { hubViewModel.cancelQueuedDownload(dlId) })
                                            status.ready -> ModelButton(tr(R.string.common_delete), { deleteChat = status }, enabled = !llmState.busy, danger = true)
                                            complete -> ModelButton(tr(R.string.common_verify), { llmViewModel.verifyModel(status.spec.id) }, enabled = !llmState.busy)
                                            else -> ModelButton(tr(R.string.common_download), {
                                                requestNotificationPermissionIfNeeded()
                                                llmViewModel.downloadModel(status.spec.id)
                                            })
                                        }
                                    }
                                )
                            }
                        }

                        if (localFilter == LocalModelFilter.All || localFilter == LocalModelFilter.Decision) {
                            item(key = "decision-label") { SectionLabel(tr(R.string.models_sec_decision_builtin), Modifier.padding(top = 16.dp)) }
                            item(key = "decision") {
                                val model = decisionState.model
                                val dlId = "builtin-decision:elephant-1"
                                val queued = downloads.isPendingOrActive(dlId)
                                if (model == null) {
                                    Text(
                                        tr(R.string.models_reading_status),
                                        color = OmniColors.Muted,
                                        style = MaterialTheme.typography.bodyMedium,
                                        modifier = Modifier.padding(vertical = 16.dp)
                                    )
                                } else {
                                    val complete = model.present == model.spec.artifacts.size
                                    ModelRow(
                                        name = model.spec.name,
                                        status = model.localizedStatus(),
                                        ready = model.ready,
                                        trailing = {
                                            when {
                                                queued -> ModelButton(tr(R.string.common_cancel), { hubViewModel.cancelQueuedDownload(dlId) })
                                                model.ready -> ModelButton(
                                                    tr(R.string.common_delete),
                                                    { deleteBuiltIn = BuiltInDeleteTarget.Decision },
                                                    enabled = !decisionState.busy,
                                                    danger = true
                                                )
                                                complete -> ModelButton(tr(R.string.common_verify), decisionViewModel::verifyModel, enabled = !decisionState.busy)
                                                else -> ModelButton(tr(R.string.common_download), {
                                                    requestNotificationPermissionIfNeeded()
                                                    decisionViewModel.downloadModel()
                                                })
                                            }
                                        },
                                        below = {
                                            if (decisionState.busy) {
                                                Text(
                                                    when (decisionState.phase) {
                                                        DecisionPhase.Verifying -> tr(R.string.decision_verifying)
                                                        DecisionPhase.Loading -> tr(R.string.chat_loading_model)
                                                        DecisionPhase.Computing -> tr(R.string.models_inferring)
                                                        DecisionPhase.Idle -> ""
                                                    },
                                                    color = OmniColors.Muted,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    modifier = Modifier.padding(bottom = 6.dp)
                                                )
                                            }
                                            decisionState.error?.let {
                                                Text(
                                                    it,
                                                    color = OmniColors.Danger,
                                                    style = MaterialTheme.typography.bodySmall,
                                                    modifier = Modifier.padding(bottom = 6.dp)
                                                )
                                            }
                                            if (!model.ready) {
                                                TextButton(onClick = { elephantManualOpen = !elephantManualOpen }) {
                                                    Text(
                                                        if (elephantManualOpen) tr(R.string.models_usb_hide) else tr(R.string.models_usb_import_hint),
                                                        color = OmniColors.Dim,
                                                        style = MaterialTheme.typography.labelMedium
                                                    )
                                                }
                                                if (elephantManualOpen) {
                                                    SelectionContainer(Modifier.padding(bottom = 8.dp)) {
                                                        Text(
                                                            "scripts/prepare_elephant_model.sh\nscripts/push_llm_models.sh elephant-1",
                                                            color = OmniColors.Ink,
                                                            style = MaterialTheme.typography.bodySmall,
                                                            fontFamily = FontFamily.Monospace,
                                                            modifier = Modifier.fillMaxWidth().clip(RoundedCornerShape(10.dp))
                                                                .background(OmniColors.Field).padding(12.dp)
                                                        )
                                                    }
                                                }
                                            }
                                        }
                                    )
                                }
                            }
                        }

                        if (localFilter == LocalModelFilter.All || localFilter == LocalModelFilter.Image) {
                            item(key = "image-label") { SectionLabel(tr(R.string.models_sec_image_builtin), Modifier.padding(top = 16.dp)) }
                            item(key = "moss") {
                                val dlId = "builtin-image:moss"
                                val queued = downloads.isPendingOrActive(dlId)
                                ModelRow(
                                    name = "MOSS-Image",
                                    status = mossStatus?.localizedStatus() ?: tr(R.string.common_not_downloaded),
                                    ready = mossStatus?.ready == true,
                                    trailing = {
                                        when {
                                            queued -> ModelButton(tr(R.string.common_cancel), { hubViewModel.cancelQueuedDownload(dlId) })
                                            mossStatus?.ready == true -> ModelButton(
                                                tr(R.string.common_delete),
                                                { deleteBuiltIn = BuiltInDeleteTarget.Moss },
                                                enabled = !modelBusy,
                                                danger = true
                                            )
                                            else -> ModelButton(tr(R.string.common_download), {
                                                requestNotificationPermissionIfNeeded()
                                                viewModel.downloadMossModels()
                                            })
                                        }
                                    },
                                    below = {
                                        if (showModelTask && mossTaskActive) TaskLine(modelTask, modifier = Modifier.padding(bottom = 4.dp))
                                        Row(Modifier.padding(bottom = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                            ModelButton(tr(R.string.models_import_dir), { mossFolderPicker.launch(null) }, enabled = !modelBusy, modifier = Modifier.weight(1f))
                                            ModelButton(
                                                tr(R.string.common_verify),
                                                viewModel::verifyMossModels,
                                                enabled = !modelBusy && mossStatus?.let { it.total > 0 && it.present == it.total } == true,
                                                modifier = Modifier.weight(1f)
                                            )
                                        }
                                    }
                                )
                            }
                            item(key = "qwen") {
                                val dlId = "builtin-image:qwen"
                                val queued = downloads.isPendingOrActive(dlId)
                                ModelRow(
                                    name = "Qwen-Image 2.1",
                                    status = qwenStatus?.localizedStatus() ?: tr(R.string.common_not_downloaded),
                                    ready = qwenStatus?.ready == true,
                                    trailing = {
                                        if (qwenStatus?.ready == true) {
                                            ModelButton(
                                                tr(R.string.common_delete),
                                                { deleteBuiltIn = BuiltInDeleteTarget.Qwen },
                                                enabled = !modelBusy,
                                                danger = true
                                            )
                                        }
                                    },
                                    below = {
                                        if (showModelTask && qwenTaskActive) TaskLine(modelTask, modifier = Modifier.padding(bottom = 4.dp))
                                        if (qwenStatus?.ready == true) {
                                            ModelButton(
                                                tr(R.string.models_check_engine),
                                                viewModel::checkRuntime,
                                                enabled = !modelBusy
                                            )
                                        }
                                        SettingRow(
                                            title = tr(R.string.models_source_repo),
                                            detail = state.repo.ifBlank { tr(R.string.models_repo_unset) },
                                            onClick = { sourceOpen = !sourceOpen },
                                            trailing = {
                                                Icon(
                                                    if (sourceOpen) Icons.Outlined.ExpandLess else Icons.Outlined.ExpandMore,
                                                    if (sourceOpen) tr(R.string.models_collapse_source) else tr(R.string.models_expand_source),
                                                    tint = OmniColors.Dim
                                                )
                                            }
                                        )
                                        if (sourceOpen) {
                                            Column(Modifier.padding(bottom = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                                OmniTextField(
                                                    value = state.repo,
                                                    onValueChange = viewModel::setRepo,
                                                    label = tr(R.string.models_repo_label),
                                                    placeholder = tr(R.string.models_repo_placeholder),
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                                OmniTextField(
                                                    value = state.revision,
                                                    onValueChange = viewModel::setRevision,
                                                    label = tr(R.string.models_revision_label),
                                                    modifier = Modifier.fillMaxWidth()
                                                )
                                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                                    if (queued) {
                                                        ModelButton(tr(R.string.models_cancel_download), { hubViewModel.cancelQueuedDownload(dlId) }, modifier = Modifier.weight(1f))
                                                    } else {
                                                        ModelButton(
                                                            tr(R.string.common_download),
                                                            {
                                                                requestNotificationPermissionIfNeeded()
                                                                viewModel.downloadModels()
                                                            },
                                                            enabled = state.repo.isNotBlank(),
                                                            modifier = Modifier.weight(1f)
                                                        )
                                                    }
                                                    ModelButton(
                                                        tr(R.string.models_import_short),
                                                        { qwenFolderPicker.launch(null) },
                                                        enabled = !modelBusy,
                                                        modifier = Modifier.weight(1f)
                                                    )
                                                }
                                            }
                                        }
                                    }
                                )
                            }
                            item(key = "realesrgan-x4") {
                                val upStatus = enhanceState.upscalerStatus
                                val ready = upStatus?.ready == true
                                ModelRow(
                                    name = "Real-ESRGAN 4× 超分",
                                    status = upStatus?.localizedStatus() ?: "~17 MB",
                                    ready = ready,
                                    trailing = {
                                        when {
                                            enhanceState.downloadingUpscaler -> Text("${(enhanceState.upscalerDownloadProgress * 100).toInt()}%", color = OmniColors.Accent, style = MaterialTheme.typography.labelSmall)
                                            ready -> ModelButton(tr(R.string.common_delete), { deleteBuiltIn = BuiltInDeleteTarget.Esrgan }, enabled = !enhanceState.processing, danger = true)
                                            else -> ModelButton(tr(R.string.common_download), imageEnhanceViewModel::downloadUpscaler)
                                        }
                                    },
                                    below = {
                                        Text(tr(R.string.models_esrgan_note), color = OmniColors.Dim, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(bottom = 8.dp))
                                    }
                                )
                            }
                            item(key = "birefnet-lite") {
                                val matStatus = enhanceState.mattingStatus
                                val ready = matStatus?.ready == true
                                ModelRow(
                                    name = "BiRefNet-lite 智能抠图 (MIT)",
                                    status = matStatus?.localizedStatus() ?: "~109 MB",
                                    ready = ready,
                                    trailing = {
                                        when {
                                            enhanceState.downloadingMatting -> Text("${(enhanceState.mattingDownloadProgress * 100).toInt()}%", color = OmniColors.Accent, style = MaterialTheme.typography.labelSmall)
                                            ready -> ModelButton(tr(R.string.common_delete), { deleteBuiltIn = BuiltInDeleteTarget.BiRefNet }, enabled = !enhanceState.processing, danger = true)
                                            else -> ModelButton(tr(R.string.common_download), imageEnhanceViewModel::downloadMatting)
                                        }
                                    },
                                    below = {
                                        Text(tr(R.string.models_birefnet_note), color = OmniColors.Dim, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(bottom = 8.dp))
                                    }
                                )
                            }
                        }

                        if (localFilter == LocalModelFilter.All || localFilter == LocalModelFilter.Music) {
                            item(key = "music-label") { SectionLabel(tr(R.string.models_sec_music_builtin), Modifier.padding(top = 16.dp)) }
                            item(key = "yue2") {
                                val dlId = "builtin-music:yue2"
                                val queued = downloads.isPendingOrActive(dlId)
                                val ready = yue2Status?.ready == true
                                ModelRow(
                                    name = "YuE2-3B",
                                    status = yue2Status?.localizedStatus() ?: "~2.9 GB",
                                    ready = ready,
                                    trailing = {
                                        when {
                                            queued -> ModelButton(tr(R.string.common_cancel), { hubViewModel.cancelQueuedDownload(dlId) })
                                            ready -> {
                                                if (yue2Status?.verified != true) {
                                                    ModelButton(tr(R.string.common_verify), viewModel::verifyYue2Models, enabled = !modelBusy)
                                                }
                                                ModelButton(tr(R.string.common_delete), { deleteBuiltIn = BuiltInDeleteTarget.Yue2 }, enabled = !modelBusy, danger = true)
                                            }
                                            else -> ModelButton(tr(R.string.common_download), {
                                                requestNotificationPermissionIfNeeded()
                                                viewModel.downloadYue2Models()
                                            })
                                        }
                                    },
                                    below = {
                                        if (showModelTask && yue2TaskActive) TaskLine(modelTask, modifier = Modifier.padding(bottom = 4.dp))
                                        Text(
                                            tr(R.string.models_cc_by_nc_note),
                                            color = OmniColors.Dim,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(bottom = 8.dp)
                                        )
                                    }
                                )
                            }
                        }

                        if (localFilter == LocalModelFilter.All || localFilter == LocalModelFilter.Video) {
                            item(key = "video-label") { SectionLabel(tr(R.string.models_sec_video_builtin), Modifier.padding(top = 16.dp)) }
                            item(key = "wan22") {
                                val dlId = "builtin-video:wan22"
                                val queued = downloads.isPendingOrActive(dlId)
                                val ready = wanStatus?.ready == true
                                ModelRow(
                                    name = "Wan2.2 Turbo",
                                    status = wanStatus?.localizedStatus() ?: "~5.9 GB",
                                    ready = ready,
                                    trailing = {
                                        when {
                                            queued -> ModelButton(tr(R.string.common_cancel), { hubViewModel.cancelQueuedDownload(dlId) })
                                            ready -> {
                                                if (wanStatus?.verified != true) {
                                                    ModelButton(tr(R.string.common_verify), viewModel::verifyWanModels, enabled = !modelBusy)
                                                }
                                                ModelButton(tr(R.string.common_delete), { deleteBuiltIn = BuiltInDeleteTarget.Wan }, enabled = !modelBusy, danger = true)
                                            }
                                            else -> ModelButton(tr(R.string.common_download), {
                                                requestNotificationPermissionIfNeeded()
                                                viewModel.downloadWanModels()
                                            })
                                        }
                                    },
                                    below = {
                                        if (showModelTask && wanTaskActive) TaskLine(modelTask, modifier = Modifier.padding(bottom = 4.dp))
                                        Text(
                                            tr(R.string.models_wan_note),
                                            color = OmniColors.Dim,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(bottom = 8.dp)
                                        )
                                    }
                                )
                            }
                        }

                        if (localFilter == LocalModelFilter.All || localFilter == LocalModelFilter.Voice) {
                            item(key = "voice-label") { SectionLabel(tr(R.string.models_sec_voice_builtin), Modifier.padding(top = 16.dp)) }
                            item(key = "ming3-tts") {
                                val mingStatus = speechState.builtInModelStatus
                                val dlId = "builtin:ming3_tts"
                                val queued = downloads.isPendingOrActive(dlId)
                                val ready = mingStatus?.ready == true
                                val mingBusy = speechState.busyModelAction || speechState.running
                                ModelRow(
                                    name = "Ming-3.0-tts 0.5B (Q8_0)",
                                    status = mingStatus?.localizedStatus() ?: "~1.6 GB",
                                    ready = ready,
                                    trailing = {
                                        when {
                                            queued -> ModelButton(tr(R.string.common_cancel), { hubViewModel.cancelQueuedDownload(dlId) })
                                            ready -> {
                                                if (mingStatus?.verified != true) {
                                                    ModelButton(tr(R.string.common_verify), speechViewModel::verifyBuiltInModel, enabled = !mingBusy)
                                                }
                                                ModelButton(tr(R.string.common_delete), { deleteBuiltIn = BuiltInDeleteTarget.MingTts }, enabled = !mingBusy, danger = true)
                                            }
                                            else -> ModelButton(tr(R.string.common_download), {
                                                requestNotificationPermissionIfNeeded()
                                                speechViewModel.downloadBuiltInModel()
                                            })
                                        }
                                    },
                                    below = {
                                        speechState.modelProgressMessage?.let { msg ->
                                            Text(msg, color = OmniColors.Accent, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(bottom = 4.dp))
                                        }
                                        Text(
                                            tr(R.string.models_ming_note),
                                            color = OmniColors.Dim,
                                            style = MaterialTheme.typography.labelSmall,
                                            modifier = Modifier.padding(bottom = 8.dp)
                                        )
                                    }
                                )
                            }
                            item(key = "lfm3-audio") {
                                val s2sStatus = transcribeState.builtInS2sStatus
                                val ready = s2sStatus?.ready == true
                                ModelRow(
                                    name = "LFM3-Audio 2B (端到端语音通话)",
                                    status = s2sStatus?.localizedStatus() ?: "~1.31 GB",
                                    ready = ready,
                                    trailing = {
                                        when {
                                            transcribeState.downloadingS2s -> Text("${(transcribeState.s2sDownloadProgress * 100).toInt()}%", color = OmniColors.Accent, style = MaterialTheme.typography.labelSmall)
                                            ready -> ModelButton(tr(R.string.common_delete), { deleteBuiltIn = BuiltInDeleteTarget.Lfm3Audio }, danger = true)
                                            else -> ModelButton(tr(R.string.common_download), transcribeViewModel::downloadBuiltInS2s)
                                        }
                                    },
                                    below = {
                                        Text(tr(R.string.models_lfm3_note), color = OmniColors.Dim, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(bottom = 8.dp))
                                    }
                                )
                            }
                        }

                        if (localFilter == LocalModelFilter.All || localFilter == LocalModelFilter.Transcribe) {
                            item(key = "asr-label") { SectionLabel(tr(R.string.models_sec_asr_builtin), Modifier.padding(top = 16.dp)) }
                            item(key = "sensevoice-asr") {
                                val asrStatus = transcribeState.builtInAsrStatus
                                val ready = asrStatus?.ready == true
                                ModelRow(
                                    name = "SenseVoice-Small (Q8 · Apache-2.0)",
                                    status = asrStatus?.localizedStatus() ?: "~242 MB",
                                    ready = ready,
                                    trailing = {
                                        when {
                                            transcribeState.downloadingAsr -> Text("${(transcribeState.asrDownloadProgress * 100).toInt()}%", color = OmniColors.Accent, style = MaterialTheme.typography.labelSmall)
                                            ready -> ModelButton(tr(R.string.common_delete), { deleteBuiltIn = BuiltInDeleteTarget.SenseVoice }, enabled = transcribeState.activeJob == null, danger = true)
                                            else -> ModelButton(tr(R.string.common_download), transcribeViewModel::downloadBuiltInAsr)
                                        }
                                    },
                                    below = {
                                        Text(tr(R.string.models_sensevoice_note), color = OmniColors.Dim, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(bottom = 8.dp))
                                    }
                                )
                            }
                        }

                        if (localFilter == LocalModelFilter.All || localFilter == LocalModelFilter.Ocr) {
                            item(key = "ocr-label") { SectionLabel(tr(R.string.models_sec_ocr_builtin), Modifier.padding(top = 16.dp)) }
                            item(key = "paddleocr-vl") {
                                val ocrStatus = ocrState.builtInStatus
                                val ready = ocrStatus?.ready == true
                                ModelRow(
                                    name = "PaddleOCR-VL 1.5 (Q8 + FP16 · Apache-2.0)",
                                    status = ocrStatus?.localizedStatus() ?: "~1.28 GB",
                                    ready = ready,
                                    trailing = {
                                        when {
                                            ocrState.downloading -> Text("${(ocrState.downloadProgress * 100).toInt()}%", color = OmniColors.Accent, style = MaterialTheme.typography.labelSmall)
                                            ready -> ModelButton(tr(R.string.common_delete), { deleteBuiltIn = BuiltInDeleteTarget.PaddleOcr }, enabled = ocrState.activeJob == null, danger = true)
                                            else -> ModelButton(tr(R.string.common_download), ocrViewModel::downloadBuiltInOcr)
                                        }
                                    },
                                    below = {
                                        Text(tr(R.string.models_paddleocr_note), color = OmniColors.Dim, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(bottom = 8.dp))
                                    }
                                )
                            }
                        }
                    }

                    ModelsPageTab.Discover -> {
                        item(key = "hub-search-controls") {
                            Column(
                                Modifier.padding(top = 12.dp, bottom = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(HubSearchCategory.entries) { cat ->
                                        ComposerChip(
                                            label = cat.localizedLabel(),
                                            onClick = { hubViewModel.selectCategory(cat) },
                                            selected = hubState.category == cat
                                        )
                                    }
                                }
                                if (hubState.category == HubSearchCategory.DecisionGguf) {
                                    Text(
                                        tr(R.string.decision_discover_note),
                                        color = OmniColors.Dim,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 2.dp)
                                    )
                                }
                                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    val submitSearch = {
                                        if (!hubState.searching && hubState.query.isNotBlank()) {
                                            keyboardController?.hide()
                                            focusManager.clearFocus()
                                            hubViewModel.executeSearch()
                                        }
                                    }
                                    OmniTextField(
                                        value = hubState.query,
                                        onValueChange = hubViewModel::updateQuery,
                                        label = tr(R.string.models_search_placeholder),
                                        placeholder = hubState.category.localizedHint(),
                                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                                        keyboardActions = KeyboardActions(onSearch = { submitSearch() }),
                                        trailingIcon = if (hubState.query.isNotEmpty()) ({
                                            IconButton(onClick = { hubViewModel.updateQuery("") }) {
                                                Icon(Icons.Outlined.Close, tr(R.string.common_clear), tint = OmniColors.Dim, modifier = Modifier.size(18.dp))
                                            }
                                        }) else null,
                                        modifier = Modifier.weight(1f)
                                    )
                                    ModelButton(
                                        text = if (hubState.searching) tr(R.string.models_searching) else tr(R.string.common_search),
                                        onClick = submitSearch,
                                        enabled = !hubState.searching && hubState.query.isNotBlank()
                                    )
                                }
                                val quickKeywords = remember(hubState.category) {
                                    HuggingFaceHubClient.quickSearchKeywords(hubState.category)
                                }
                                if (quickKeywords.isNotEmpty()) {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(quickKeywords) { kw ->
                                            ComposerChip(
                                                label = kw,
                                                onClick = {
                                                    keyboardController?.hide()
                                                    focusManager.clearFocus()
                                                    hubViewModel.searchInCategory(kw, hubState.category)
                                                },
                                                selected = !hubState.showingRecommendations &&
                                                    hubState.query.trim().equals(kw, ignoreCase = true)
                                            )
                                        }
                                    }
                                }
                                if (!hubState.showingRecommendations) {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                        items(HubSearchSort.entries) { sortOption ->
                                            ComposerChip(
                                                label = sortOption.localizedLabel(),
                                                onClick = { hubViewModel.setSearchSort(sortOption) },
                                                selected = hubState.searchSort == sortOption
                                            )
                                        }
                                    }
                                }
                                hubState.searchErrorDetail?.let { detail ->
                                    Text(
                                        tr(R.string.hub_search_failed_fmt, detail),
                                        color = OmniColors.Danger,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                                SectionLabel(
                                    if (hubState.showingRecommendations) tr(R.string.models_starter_header)
                                    else tr(R.string.models_search_results, sourceDisplayName)
                                )
                            }
                        }
                        if (hubState.searching) {
                            item(key = "hub-loading") {
                                Box(Modifier.fillMaxWidth().padding(vertical = 32.dp), contentAlignment = Alignment.Center) {
                                    CircularProgressIndicator(Modifier.size(24.dp), color = OmniColors.Accent, strokeWidth = 2.dp)
                                }
                            }
                        } else if (hubState.searchResults.isEmpty()) {
                            item(key = "hub-empty") {
                                OmniEmptyState(Icons.Outlined.Search, tr(R.string.models_empty_search), tr(R.string.models_empty_search_hint))
                            }
                        } else {
                            items(hubState.searchResults, key = { "repo-${it.id}" }) { repo ->
                                HubRepoRow(repo) { hubViewModel.inspectRepo(repo.id) }
                            }
                        }
                    }

                    ModelsPageTab.Reference -> {
                        val liveSourceEnum = when (activeRefSource) {
                            ReferenceSourceTab.ArtificialAnalysis -> LiveBoardSource.ArtificialAnalysis
                            ReferenceSourceTab.JevDecisionIndex -> LiveBoardSource.JevDecisionIndex
                            ReferenceSourceTab.HfOpenLlm -> LiveBoardSource.HfOpenLlm
                            ReferenceSourceTab.OnDeviceGuide -> null
                        }
                        val activeBoardId = liveSourceEnum?.let {
                            LiveLeaderboardClient.boardId(it, benchmarkModality, chatTier, musicTrack, speechTrack, imageTrack)
                        }
                        val liveSnap = activeBoardId?.let { hubState.liveBoards[it] }
                        val liveLoading = activeBoardId != null && activeBoardId in hubState.liveLoading
                        val liveError = activeBoardId?.let { hubState.liveErrors[it] }

                        item(key = "ref-header") {
                            Column(
                                Modifier.padding(top = 12.dp, bottom = 8.dp),
                                verticalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                // Modality row
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(BenchmarkModality.entries) { modality ->
                                        ComposerChip(
                                            label = modality.localizedLabel(),
                                            onClick = { benchmarkModality = modality },
                                            selected = benchmarkModality == modality
                                        )
                                    }
                                }
                                // Source selector row (Artificial Analysis live / secondary live boards / On-Device Guide)
                                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    items(validSources) { src ->
                                        ComposerChip(
                                            label = localized.getString(src.labelRes),
                                            onClick = { refSource = src },
                                            selected = activeRefSource == src
                                        )
                                    }
                                }
                                // Contextual sub-filters for live boards
                                if (activeRefSource == ReferenceSourceTab.ArtificialAnalysis && benchmarkModality == BenchmarkModality.Chat) {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(LiveChatTier.entries) { tier ->
                                            val labelRes = when (tier) {
                                                LiveChatTier.Tiny -> R.string.ref_tier_tiny
                                                LiveChatTier.Small -> R.string.ref_tier_small
                                                LiveChatTier.AllOpen -> R.string.ref_tier_all_open
                                            }
                                            ComposerChip(
                                                label = localized.getString(labelRes),
                                                onClick = { chatTier = tier },
                                                selected = chatTier == tier
                                            )
                                        }
                                    }
                                } else if (activeRefSource == ReferenceSourceTab.ArtificialAnalysis && benchmarkModality == BenchmarkModality.Music) {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(LiveMusicTrack.entries) { track ->
                                            val labelRes = when (track) {
                                                LiveMusicTrack.Vocals -> R.string.ref_music_vocals
                                                LiveMusicTrack.Instrumental -> R.string.ref_music_inst
                                            }
                                            ComposerChip(
                                                label = localized.getString(labelRes),
                                                onClick = { musicTrack = track },
                                                selected = musicTrack == track
                                            )
                                        }
                                    }
                                } else if (activeRefSource == ReferenceSourceTab.ArtificialAnalysis && benchmarkModality == BenchmarkModality.Image) {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(LiveImageTrack.entries) { track ->
                                            val labelRes = when (track) {
                                                LiveImageTrack.TextToImage -> R.string.ref_image_t2i
                                                LiveImageTrack.ImageEditing -> R.string.ref_image_editing
                                            }
                                            ComposerChip(
                                                label = localized.getString(labelRes),
                                                onClick = { imageTrack = track },
                                                selected = imageTrack == track
                                            )
                                        }
                                        item {
                                            ComposerChip(
                                                label = tr(R.string.ref_filter_open_only),
                                                onClick = { openWeightsOnly = !openWeightsOnly },
                                                selected = openWeightsOnly
                                            )
                                        }
                                    }
                                } else if (activeRefSource == ReferenceSourceTab.ArtificialAnalysis && benchmarkModality == BenchmarkModality.Speech) {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        items(LiveSpeechTrack.entries) { track ->
                                            val labelRes = when (track) {
                                                LiveSpeechTrack.ControlledVoice -> R.string.ref_speech_controlled
                                                LiveSpeechTrack.ProviderVoice -> R.string.ref_speech_provider
                                                LiveSpeechTrack.SpeechToSpeech -> R.string.ref_speech_s2s
                                            }
                                            ComposerChip(
                                                label = localized.getString(labelRes),
                                                onClick = { speechTrack = track },
                                                selected = speechTrack == track
                                            )
                                        }
                                        item {
                                            ComposerChip(
                                                label = tr(R.string.ref_filter_open_only),
                                                onClick = { openWeightsOnly = !openWeightsOnly },
                                                selected = openWeightsOnly
                                            )
                                        }
                                    }
                                } else if (activeRefSource == ReferenceSourceTab.ArtificialAnalysis &&
                                    (benchmarkModality == BenchmarkModality.Video ||
                                        benchmarkModality == BenchmarkModality.Decision ||
                                        benchmarkModality == BenchmarkModality.Transcribe) ||
                                    activeRefSource == ReferenceSourceTab.JevDecisionIndex
                                ) {
                                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        item {
                                            ComposerChip(
                                                label = tr(R.string.ref_filter_open_only),
                                                onClick = { openWeightsOnly = !openWeightsOnly },
                                                selected = openWeightsOnly
                                            )
                                        }
                                    }
                                }

                                if (liveSourceEnum != null) {
                                    LiveBoardAttributionCard(
                                        source = liveSourceEnum,
                                        sourceUrl = liveSnap?.sourceUrl ?: LiveLeaderboardClient.sourcePageUrl(
                                            liveSourceEnum, benchmarkModality, chatTier, musicTrack, speechTrack, imageTrack
                                        ),
                                        snapshot = liveSnap,
                                        loading = liveLoading,
                                        device = hubState.deviceHardware,
                                        onRefresh = {
                                            hubViewModel.loadLiveLeaderboard(
                                                source = liveSourceEnum,
                                                modality = benchmarkModality,
                                                chatTier = chatTier,
                                                musicTrack = musicTrack,
                                                speechTrack = speechTrack,
                                                imageTrack = imageTrack,
                                                forceRefresh = true
                                            )
                                        },
                                        onOpenSite = openUrl
                                    )
                                } else {
                                    ContentCard(title = tr(R.string.bench_guide_title)) {
                                        val hwNote = hubState.deviceHardware?.localizedSummary()?.let {
                                            tr(R.string.bench_device_prefix, it)
                                        }.orEmpty()
                                        Text(
                                            tr(R.string.bench_guide_body, hwNote),
                                            color = OmniColors.Muted,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }
                        }

                        if (liveSourceEnum != null) {
                            when {
                                liveLoading && liveSnap == null -> {
                                    item(key = "live-loading") {
                                        Row(
                                            Modifier.fillMaxWidth().padding(vertical = 32.dp),
                                            horizontalArrangement = Arrangement.Center,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            CircularProgressIndicator(Modifier.size(20.dp), color = OmniColors.Accent, strokeWidth = 2.dp)
                                            Spacer(Modifier.width(10.dp))
                                            Text(tr(R.string.ref_loading), color = OmniColors.Muted, style = MaterialTheme.typography.bodyMedium)
                                        }
                                    }
                                }
                                liveSnap != null -> {
                                    val showOpenToggle = (activeRefSource == ReferenceSourceTab.ArtificialAnalysis &&
                                        (benchmarkModality == BenchmarkModality.Image ||
                                            benchmarkModality == BenchmarkModality.Video ||
                                            benchmarkModality == BenchmarkModality.Decision ||
                                            benchmarkModality == BenchmarkModality.Speech)) ||
                                        activeRefSource == ReferenceSourceTab.JevDecisionIndex
                                    val displayed = if (showOpenToggle && openWeightsOnly) {
                                        liveSnap.entries.filter { it.openWeights }
                                    } else {
                                        liveSnap.entries
                                    }
                                    itemsIndexed(
                                        displayed,
                                        key = { idx, item -> "live-${liveSnap.boardId}-$idx-${item.name}" }
                                    ) { idx, entry ->
                                        LiveLeaderboardRow(
                                            displayRank = if (showOpenToggle && openWeightsOnly) idx + 1 else entry.rank,
                                            entry = entry,
                                            device = hubState.deviceHardware,
                                            onDownloadRepo = if (entry.huggingFaceRepo != null && entry.searchCategory != null) {
                                                { hubViewModel.openRepoInCategory(entry.huggingFaceRepo, entry.searchCategory) }
                                            } else null,
                                            onSearchHf = if (entry.huggingFaceRepo == null && entry.openWeights &&
                                                entry.searchQuery != null && entry.searchCategory != null
                                            ) {
                                                {
                                                    hubViewModel.searchInCategory(entry.searchQuery, entry.searchCategory)
                                                    tab = ModelsPageTab.Discover
                                                }
                                            } else null
                                        )
                                    }
                                }
                                else -> {
                                    if (liveError != null) {
                                        item(key = "live-error") {
                                            Text(
                                                tr(R.string.ref_error_fallback, liveError),
                                                color = OmniColors.Warning,
                                                style = MaterialTheme.typography.bodySmall,
                                                modifier = Modifier.padding(vertical = 8.dp)
                                            )
                                        }
                                    }
                                    // Graceful offline fallback to curated on-device catalog
                                    val fallbackEntries = ModelBenchmarkCatalog.byModality(benchmarkModality)
                                    itemsIndexed(fallbackEntries, key = { _, entry -> "fallback-${entry.id}" }) { index, entry ->
                                        BenchmarkReferenceRow(
                                            rank = index + 1,
                                            entry = entry,
                                            device = hubState.deviceHardware,
                                            onInspect = if (entry.recommendedRepo != null && entry.searchCategory != null) {
                                                { hubViewModel.openRepoInCategory(entry.recommendedRepo, entry.searchCategory) }
                                            } else null
                                        )
                                    }
                                }
                            }
                        } else {
                            val entries = ModelBenchmarkCatalog.byModality(benchmarkModality)
                            itemsIndexed(entries, key = { _, entry -> "bench-${entry.id}" }) { index, entry ->
                                BenchmarkReferenceRow(
                                    rank = index + 1,
                                    entry = entry,
                                    device = hubState.deviceHardware,
                                    onInspect = if (entry.recommendedRepo != null && entry.searchCategory != null) {
                                        { hubViewModel.openRepoInCategory(entry.recommendedRepo, entry.searchCategory) }
                                    } else null
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    if (showMirrorSheet) {
        MirrorSourceSheet(hubState, hubViewModel) { showMirrorSheet = false }
    }

    if (showStorageSheet) {
        ModelStorageSheet(
            state = hubState,
            hubViewModel = hubViewModel,
            onModelsChanged = {
                viewModel.refreshAllModelStatuses()
                llmViewModel.refreshModels()
                decisionViewModel.refreshModel()
                speechViewModel.refreshBuiltInStatus()
            },
            onDismiss = { showStorageSheet = false }
        )
    }

    if (showLocalImportSheet) {
        LocalModelImportSheet(
            state = hubState,
            onPickFile = { localFilePicker.launch(arrayOf("*/*")) },
            onPickFolder = { localFolderPicker.launch(null) },
            onPickPairedMmproj = { pairedMmprojPicker.launch(arrayOf("*/*")) },
            onClearPairedMmproj = hubViewModel::clearPairedMmprojFromPreview,
            onConfirm = { type, asCompanion, mmprojTargetId ->
                requestNotificationPermissionIfNeeded()
                hubViewModel.confirmLocalImport(type, asCompanion, mmprojTargetId) {
                    viewModel.refreshAllModelStatuses()
                    llmViewModel.refreshModels()
                    decisionViewModel.refreshModel()
                    speechViewModel.refreshBuiltInStatus()
                }
                showLocalImportSheet = false
            },
            onDismiss = {
                hubViewModel.clearLocalImport()
                showLocalImportSheet = false
            }
        )
    }

    hubState.inspectedRepo?.let { repo ->
        HubRepoFilesSheet(
            repo = repo,
            state = hubState,
            onDownload = { option ->
                requestNotificationPermissionIfNeeded()
                hubViewModel.downloadOption(option)
            },
            onDismiss = hubViewModel::closeRepoSheet
        )
    }

    deleteChat?.let { status ->
        ConfirmModelDelete(
            status.spec.name,
            tr(R.string.models_free_space_keep_chats, formatBytesCompact(status.spec.totalBytes)),
            onConfirm = { llmViewModel.deleteModel(status.spec.id); deleteChat = null },
            onDismiss = { deleteChat = null }
        )
    }
    deleteHubModel?.let { model ->
        val deleteBody = if (model.isLinkedExternal) {
            tr(R.string.models_unlink_confirm_body)
        } else {
            tr(R.string.models_free_space, formatBytesCompact(model.totalBytes))
        }
        ConfirmModelDelete(
            model.name,
            deleteBody,
            onConfirm = {
                hubViewModel.deleteInstalled(model.id) {
                    llmViewModel.unloadIfLoadedSync(model.id)
                    decisionViewModel.unloadIfLoadedSync(model.id)
                }
                deleteHubModel = null
            },
            onDismiss = { deleteHubModel = null }
        )
    }
    deleteBuiltIn?.let { target ->
        ConfirmModelDelete(
            target.label,
            tr(R.string.models_delete_generic_body),
            onConfirm = {
                when (target) {
                    BuiltInDeleteTarget.Decision -> decisionViewModel.deleteModel()
                    BuiltInDeleteTarget.Qwen -> viewModel.deleteQwenModels()
                    BuiltInDeleteTarget.Moss -> viewModel.deleteMossModels()
                    BuiltInDeleteTarget.Yue2 -> viewModel.deleteYue2Models()
                    BuiltInDeleteTarget.Wan -> viewModel.deleteWanModels()
                    BuiltInDeleteTarget.MingTts -> speechViewModel.deleteBuiltInModel()
                    BuiltInDeleteTarget.SenseVoice -> transcribeViewModel.deleteBuiltInAsr()
                    BuiltInDeleteTarget.Lfm3Audio -> transcribeViewModel.deleteBuiltInS2s()
                    BuiltInDeleteTarget.PaddleOcr -> ocrViewModel.deleteBuiltInOcr()
                    BuiltInDeleteTarget.Esrgan -> imageEnhanceViewModel.deleteUpscaler()
                    BuiltInDeleteTarget.BiRefNet -> imageEnhanceViewModel.deleteMatting()
                }
                deleteBuiltIn = null
            },
            onDismiss = { deleteBuiltIn = null }
        )
    }
}

@Composable
private fun LiveBoardAttributionCard(
    source: LiveBoardSource,
    sourceUrl: String,
    snapshot: LiveLeaderboardSnapshot?,
    loading: Boolean,
    device: DeviceHardwareSnapshot?,
    onRefresh: () -> Unit,
    onOpenSite: (String) -> Unit
) {
    val timeLabel = remember(snapshot?.fetchedAtMs) {
        snapshot?.fetchedAtMs?.takeIf { it > 0L }?.let { ts ->
            SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(ts))
        }
    }
    val statusText = when {
        snapshot == null -> ""
        snapshot.stale && timeLabel != null -> tr(R.string.ref_stale_cache, timeLabel)
        snapshot.fromCache && timeLabel != null -> tr(R.string.ref_cached_updated, timeLabel)
        timeLabel != null -> tr(R.string.ref_live_updated, timeLabel)
        else -> ""
    }
    ContentCard(
        title = tr(R.string.ref_attribution_prefix, source.displayName),
        trailing = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onRefresh, enabled = !loading, modifier = Modifier.size(36.dp)) {
                    if (loading) {
                        CircularProgressIndicator(Modifier.size(16.dp), color = OmniColors.Accent, strokeWidth = 2.dp)
                    } else {
                        Icon(Icons.Outlined.Refresh, tr(R.string.ref_refresh), tint = OmniColors.Muted, modifier = Modifier.size(18.dp))
                    }
                }
                IconButton(onClick = { onOpenSite(sourceUrl) }, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.AutoMirrored.Outlined.OpenInNew, tr(R.string.ref_open_source_site), tint = OmniColors.Accent, modifier = Modifier.size(18.dp))
                }
            }
        }
    ) {
        val metaLine = buildList {
            if (statusText.isNotBlank()) add(statusText)
            device?.localizedSummary()?.let(::add)
        }.joinToString(" · ")
        if (metaLine.isNotBlank()) {
            Text(metaLine, color = OmniColors.Muted, style = MaterialTheme.typography.labelSmall)
        }
        Text(
            sourceUrl.removePrefix("https://"),
            color = OmniColors.Dim,
            style = MaterialTheme.typography.labelSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.clickable { onOpenSite(sourceUrl) }
        )
    }
}

@Composable
private fun LiveLeaderboardRow(
    displayRank: Int,
    entry: LiveLeaderboardEntry,
    device: DeviceHardwareSnapshot?,
    onDownloadRepo: (() -> Unit)?,
    onSearchHf: (() -> Unit)?
) {
    val fit = remember(entry.estimatedBytes, entry.openWeights, device) {
        if (entry.openWeights && entry.estimatedBytes != null && device != null) {
            ModelBenchmarkCatalog.evaluateDeviceFit(entry.estimatedBytes, device)
        } else null
    }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 11.dp),
            verticalAlignment = Alignment.Top
        ) {
            Text(
                "$displayRank",
                color = OmniColors.Dim,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.width(26.dp).padding(top = 2.dp)
            )
            Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        entry.name,
                        color = OmniColors.Ink,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (entry.openWeights) {
                        Surface(
                            shape = RoundedCornerShape(6.dp),
                            color = OmniColors.AccentSoft
                        ) {
                            Text(
                                tr(R.string.ref_open_weights_badge),
                                color = OmniColors.Accent,
                                style = MaterialTheme.typography.labelSmall,
                                modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                            )
                        }
                    }
                }
                val metrics = listOf(entry.primaryMetricLabel, entry.secondaryMetricLabel)
                    .filter { it.isNotBlank() }.joinToString(" · ")
                Text(metrics, color = OmniColors.Accent, style = MaterialTheme.typography.labelMedium)
                val metaParts = buildList {
                    if (entry.creator.isNotBlank()) add(entry.creator)
                    fit?.let { add(it.localizedLabel()) }
                }
                if (metaParts.isNotEmpty()) {
                    Text(
                        metaParts.joinToString(" · "),
                        color = if (fit != null) deviceFitColor(fit) else OmniColors.Muted,
                        style = MaterialTheme.typography.labelSmall
                    )
                }
            }
            when {
                onDownloadRepo != null -> ModelButton(tr(R.string.models_view_downloads), onDownloadRepo)
                onSearchHf != null -> ModelButton(tr(R.string.ref_search_hf), onSearchHf)
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = OmniColors.Line)
    }
}

@Composable
private fun DownloadStatusCard(
    active: ActiveDownloadState?,
    queueSize: Int,
    error: String?,
    onCancel: () -> Unit,
    onDismissError: () -> Unit
) {
    ContentCard(
        title = active?.let { tr(R.string.models_downloading_title, it.title) } ?: tr(R.string.models_download_notice),
        trailing = {
            if (active != null) {
                TextButton(onClick = onCancel) { Text(tr(R.string.common_cancel), color = OmniColors.Danger) }
            } else if (error != null) {
                IconButton(onClick = onDismissError, modifier = Modifier.size(36.dp)) {
                    Icon(Icons.Outlined.Close, tr(R.string.common_close), tint = OmniColors.Dim, modifier = Modifier.size(18.dp))
                }
            }
        }
    ) {
        if (active != null) {
            if (active.totalBytes > 0L) {
                LinearProgressIndicator(
                    progress = { active.fraction },
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = OmniColors.Accent,
                    trackColor = OmniColors.Line,
                    drawStopIndicator = {}
                )
            } else {
                LinearProgressIndicator(
                    modifier = Modifier.fillMaxWidth().height(3.dp),
                    color = OmniColors.Accent,
                    trackColor = OmniColors.Line
                )
            }
            val speed = if (active.bytesPerSecond > 0L) " · ${formatBytesCompact(active.bytesPerSecond)}/s" else ""
            val totalLabel = if (active.totalBytes > 0L) formatBytesCompact(active.totalBytes) else tr(R.string.models_calculating)
            val queueLabel = if (queueSize > 0) tr(R.string.models_queue_more, queueSize) else ""
            if (active.file.isNotBlank() && active.file != active.title) {
                Text(
                    active.file,
                    color = OmniColors.Dim,
                    style = MaterialTheme.typography.labelSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            Text(
                "${formatBytesCompact(active.downloadedBytes)} / $totalLabel$speed$queueLabel",
                color = OmniColors.Muted,
                style = MaterialTheme.typography.labelSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        error?.let {
            Text(it, color = OmniColors.Danger, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun HubRepoRow(repo: HfRepoSummary, onClick: () -> Unit) {
    val benchmark = remember(repo.id) { ModelBenchmarkCatalog.matchRepoOrName(repo.id) }
    val trusted = remember(repo.author) { ModelBenchmarkCatalog.isTrustedPackager(repo.author) }
    val authorText = if (trusted) tr(R.string.models_trusted_packager, repo.author) else repo.author
    val downloadsText = if (repo.downloads > 0L) tr(R.string.models_downloads_count, formatCount(repo.downloads)) else null
    val summaryText = repo.localizedSummary()
    Column(Modifier.fillMaxWidth().clickable(onClick = onClick)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text(
                        repo.name,
                        color = OmniColors.Ink,
                        style = MaterialTheme.typography.bodyLarge,
                        fontWeight = FontWeight.Medium,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false)
                    )
                    if (repo.gated) {
                        Icon(Icons.Outlined.Lock, tr(R.string.models_gated), tint = OmniColors.Dim, modifier = Modifier.size(14.dp))
                    }
                }
                val meta = buildList {
                    add(authorText)
                    downloadsText?.let(::add)
                    if (summaryText.isNotBlank()) add(summaryText)
                }.joinToString(" · ")
                Text(meta, color = OmniColors.Muted, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                if (benchmark != null) {
                    Text(
                        tr(R.string.bench_ref_line, benchmark.familyName, benchmark.primaryScoreLabel, benchmark.evidenceTier.localizedLabel()),
                        color = OmniColors.Dim,
                        style = MaterialTheme.typography.labelSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Icon(Icons.Outlined.CloudDownload, tr(R.string.models_view_files), tint = OmniColors.Accent, modifier = Modifier.size(20.dp))
        }
        HorizontalDivider(thickness = 0.5.dp, color = OmniColors.Line)
    }
}

@Composable
private fun BenchmarkReferenceRow(
    rank: Int,
    entry: ModelBenchmarkEntry,
    device: DeviceHardwareSnapshot?,
    onInspect: (() -> Unit)?
) {
    val ramFit = remember(entry.minRamGb, device) {
        if (device == null || device.totalRamGb <= 0.0) null
        else when {
            device.totalRamGb >= entry.minRamGb * 1.25 -> DeviceFitLevel.Smooth
            device.totalRamGb >= entry.minRamGb * 0.9 -> DeviceFitLevel.Usable
            device.totalRamGb >= entry.minRamGb * 0.72 -> DeviceFitLevel.Tight
            else -> DeviceFitLevel.LikelyOom
        }
    }
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().padding(vertical = 12.dp),
            verticalAlignment = Alignment.Top
        ) {
            Text(
                "$rank",
                color = OmniColors.Dim,
                style = MaterialTheme.typography.labelLarge,
                modifier = Modifier.width(24.dp).padding(top = 2.dp)
            )
            Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                Text(
                    "${entry.familyName} · ${entry.paramScale}",
                    color = OmniColors.Ink,
                    style = MaterialTheme.typography.bodyLarge,
                    fontWeight = FontWeight.Medium
                )
                val scores = listOf(entry.primaryScoreLabel, entry.secondaryScoreLabel)
                    .filter { it.isNotBlank() }.joinToString(" · ")
                Text(scores, color = OmniColors.Accent, style = MaterialTheme.typography.labelMedium)
                Text(entry.localizedStrengths(), color = OmniColors.Muted, style = MaterialTheme.typography.bodySmall)
                val fitText = ramFit?.let { " · ${it.localizedLabel()}" }.orEmpty()
                Text(
                    tr(R.string.bench_rec_line, entry.recommendedQuant, entry.minRamGb, fitText),
                    color = deviceFitColor(ramFit),
                    style = MaterialTheme.typography.labelSmall
                )
                Text(
                    tr(R.string.bench_source_line, entry.source, entry.evidenceTier.localizedLabel()),
                    color = OmniColors.Dim,
                    style = MaterialTheme.typography.labelSmall
                )
            }
            if (onInspect != null) {
                ModelButton(tr(R.string.models_view_downloads), onInspect)
            }
        }
        HorizontalDivider(thickness = 0.5.dp, color = OmniColors.Line)
    }
}

@Composable
private fun deviceFitColor(level: DeviceFitLevel?) = when (level) {
    DeviceFitLevel.Smooth -> OmniColors.Success
    DeviceFitLevel.Usable, null -> OmniColors.Muted
    DeviceFitLevel.Tight -> OmniColors.Warning
    DeviceFitLevel.LikelyOom -> OmniColors.Danger
}

@Composable
private fun HubRepoFilesSheet(
    repo: String,
    state: ModelHubUiState,
    onDownload: (HfRepoOption) -> Unit,
    onDismiss: () -> Unit
) {
    val installedIds = remember(state.installedModels) { state.installedModels.map { it.id }.toSet() }
    val benchmark = remember(repo) { ModelBenchmarkCatalog.matchRepoOrName(repo) }
    OmniSheet(repo, onDismiss) {
        if (benchmark != null) {
            Text(
                tr(R.string.bench_ref_line, benchmark.familyName, benchmark.primaryScoreLabel, benchmark.source),
                color = OmniColors.Muted,
                style = MaterialTheme.typography.labelSmall,
                modifier = Modifier.padding(bottom = 8.dp)
            )
        }
        when {
            state.loadingRepo -> {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 24.dp),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    CircularProgressIndicator(Modifier.size(20.dp), color = OmniColors.Accent, strokeWidth = 2.dp)
                    Spacer(Modifier.width(10.dp))
                    Text(tr(R.string.models_loading_files), color = OmniColors.Muted, style = MaterialTheme.typography.bodyMedium)
                }
            }
            state.repoEmptyCategory != null -> {
                Text(state.repoEmptyCategory.localizedEmptyMessage(), color = OmniColors.Danger, style = MaterialTheme.typography.bodySmall)
            }
            state.repoError != null -> {
                Text(state.repoError, color = OmniColors.Danger, style = MaterialTheme.typography.bodySmall)
            }
            else -> {
                Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                    state.repoOptions.forEach { option ->
                        val installed = option.id in installedIds
                        val queued = state.downloads.isPendingOrActive("hub:${option.id}")
                        val quantHint = remember(option.quantTag) { ModelBenchmarkCatalog.quantQualityHint(option.quantTag) }
                        val fit = remember(option.runtimeBytesForFit, state.deviceHardware) {
                            ModelBenchmarkCatalog.evaluateDeviceFit(option.runtimeBytesForFit, state.deviceHardware)
                        }
                        val recRamText = tr(R.string.models_rec_ram, option.recommendedRamGb)
                        val filesCountText = if (option.files.size > 1) tr(R.string.models_files_count, option.files.size) else null
                        val detail = buildList {
                            option.quantTag?.let(::add)
                            add(formatBytesCompact(option.totalBytes))
                            add(recRamText)
                            filesCountText?.let(::add)
                        }.joinToString(" · ")
                        val fitLabel = fit.localizedLabel()
                        val quantText = quantHint?.let { tr(R.string.models_quant_retention, it.retentionPercent, it.localizedNote()) }
                        val companionNote = option.localizedCompanionSummary()
                        val splitWarn = option.localizedSplitWarning()
                        Column(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f).padding(end = 8.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                    Text(
                                        option.localizedLabel(),
                                        color = OmniColors.Ink,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis
                                    )
                                    Text(detail, color = OmniColors.Muted, style = MaterialTheme.typography.labelSmall)
                                    val fitLine = listOfNotNull(fitLabel, quantText).joinToString(" · ")
                                    Text(fitLine, color = deviceFitColor(fit), style = MaterialTheme.typography.labelSmall)
                                    companionNote?.let {
                                        Text(it, color = OmniColors.Dim, style = MaterialTheme.typography.labelSmall)
                                    }
                                    val reusedBytes = state.inspectedReusedBytes[option.id] ?: 0L
                                    if (reusedBytes > 0L && !installed) {
                                        val remainingBytes = (option.totalBytes - reusedBytes).coerceAtLeast(0L)
                                        Text(
                                            tr(
                                                R.string.hub_reused_companions_fmt,
                                                formatBytesCompact(reusedBytes),
                                                formatBytesCompact(remainingBytes)
                                            ),
                                            color = OmniColors.Success,
                                            style = MaterialTheme.typography.labelSmall
                                        )
                                    }
                                    splitWarn?.let {
                                        Text(it, color = OmniColors.Warning, style = MaterialTheme.typography.labelSmall)
                                    }
                                }
                                ModelButton(
                                    text = when {
                                        installed -> tr(R.string.models_installed_badge)
                                        queued -> tr(R.string.image_status_queued)
                                        else -> tr(R.string.common_download)
                                    },
                                    onClick = { onDownload(option) },
                                    enabled = !installed && !queued && option.splitWarning == null
                                )
                            }
                            HorizontalDivider(thickness = 0.5.dp, color = OmniColors.Line)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun LocalModelImportSheet(
    state: ModelHubUiState,
    onPickFile: () -> Unit,
    onPickFolder: () -> Unit,
    onPickPairedMmproj: () -> Unit,
    onClearPairedMmproj: () -> Unit,
    onConfirm: (HubModelType, Boolean, String?) -> Unit,
    onDismiss: () -> Unit
) {
    val preview = state.localImportPreview
    var selectedType by remember(preview?.uri, preview?.suggestedType) { mutableStateOf(preview?.suggestedType ?: HubModelType.GgufChat) }
    var importAsCompanion by remember(preview?.uri, preview?.kind) { mutableStateOf(preview?.kind == LocalImportKind.Companion) }
    val installedGgufChats = remember(state.installedModels) {
        state.installedModels.filter { it.type == HubModelType.GgufChat }
    }
    var selectedMmprojTargetId by remember(preview?.uri, installedGgufChats) {
        mutableStateOf(installedGgufChats.firstOrNull()?.id)
    }

    OmniSheet(tr(R.string.models_import_title), onDismiss) {
        Column(
            Modifier.verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Text(
                tr(R.string.models_import_desc),
                color = OmniColors.Muted,
                style = MaterialTheme.typography.bodySmall
            )
            Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = onPickFile,
                    enabled = !state.localImportInspecting,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(0.5.dp, OmniColors.Line),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = OmniColors.Accent)
                ) {
                    Icon(Icons.Outlined.FileOpen, null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(tr(R.string.models_import_pick_file), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
                OutlinedButton(
                    onClick = onPickFolder,
                    enabled = !state.localImportInspecting,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 44.dp),
                    shape = RoundedCornerShape(12.dp),
                    border = BorderStroke(0.5.dp, OmniColors.Line),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = OmniColors.Accent)
                ) {
                    Icon(Icons.Outlined.FolderOpen, null, modifier = Modifier.size(17.dp))
                    Spacer(Modifier.width(8.dp))
                    Text(tr(R.string.models_import_pick_folder), maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }

            if (state.localImportInspecting) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp, color = OmniColors.Accent)
                    Text(tr(R.string.models_import_inspecting), color = OmniColors.Muted, style = MaterialTheme.typography.bodySmall)
                }
            }

            state.localImportError?.let { err ->
                Text(err, color = OmniColors.Danger, style = MaterialTheme.typography.bodySmall)
            }

            if (preview != null) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = OmniColors.Field,
                    border = BorderStroke(0.5.dp, OmniColors.Line),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(preview.displayName, color = OmniColors.Ink, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        val metaLine = buildList {
                            if (preview.kind == LocalImportKind.MnnFolder || preview.kind == LocalImportKind.GgufVlmFolder) {
                                add(tr(R.string.models_import_folder_files_fmt, preview.fileCount, formatBytesCompact(preview.totalBytes)))
                            } else if (preview.totalBytes > 0L) {
                                add(formatBytesCompact(preview.totalBytes))
                            }
                            preview.archHint?.takeIf { it.isNotBlank() && it != "companion" }?.let { add(it) }
                            preview.quantTag?.takeIf { it.isNotBlank() }?.let { add(it) }
                        }.joinToString(" · ")
                        if (metaLine.isNotBlank()) {
                            Text(metaLine, color = OmniColors.Muted, style = MaterialTheme.typography.labelSmall)
                        }
                        if (!preview.pairedMmprojName.isNullOrBlank()) {
                            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    tr(
                                        R.string.models_import_mmproj_paired_fmt,
                                        preview.pairedMmprojName,
                                        formatBytesCompact(preview.pairedMmprojBytes)
                                    ),
                                    color = OmniColors.Success,
                                    style = MaterialTheme.typography.labelSmall,
                                    modifier = Modifier.weight(1f)
                                )
                                if (preview.kind == LocalImportKind.SingleFile) {
                                    IconButton(onClick = onClearPairedMmproj, modifier = Modifier.size(28.dp)) {
                                        Icon(Icons.Outlined.Close, tr(R.string.common_cancel), tint = OmniColors.Muted, modifier = Modifier.size(14.dp))
                                    }
                                }
                            }
                        }
                        if (preview.cachedCompanions.isNotEmpty()) {
                            Text(
                                tr(R.string.models_import_companions_cached, preview.cachedCompanions.size),
                                color = OmniColors.Success,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                        if (preview.missingCompanions.isNotEmpty()) {
                            Text(
                                tr(R.string.models_import_companions_missing, preview.missingCompanions.joinToString(", ")),
                                color = OmniColors.Warning,
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }

                if (preview.kind == LocalImportKind.MmprojProjector) {
                    Text(tr(R.string.models_import_mmproj_target_label), color = OmniColors.Muted, style = MaterialTheme.typography.labelMedium)
                    if (installedGgufChats.isEmpty()) {
                        Text(tr(R.string.models_import_mmproj_no_target), color = OmniColors.Warning, style = MaterialTheme.typography.bodySmall)
                    } else {
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(installedGgufChats, key = { it.id }) { target ->
                                ComposerChip(
                                    label = target.name.take(24),
                                    onClick = { selectedMmprojTargetId = target.id },
                                    selected = selectedMmprojTargetId == target.id
                                )
                            }
                        }
                    }
                } else {
                    if (!preview.companionSharedKey.isNullOrBlank()) {
                        ComposerChip(
                            label = tr(R.string.models_import_as_companion, preview.companionSharedKey),
                            onClick = { importAsCompanion = !importAsCompanion },
                            selected = importAsCompanion
                        )
                    }

                    if (!importAsCompanion && preview.kind != LocalImportKind.MnnFolder) {
                        Text(tr(R.string.models_import_target_label), color = OmniColors.Muted, style = MaterialTheme.typography.labelMedium)
                        val choices = listOf(
                            HubModelType.GgufChat,
                            HubModelType.Embedding,
                            HubModelType.DecisionGguf,
                            HubModelType.SdImage,
                            HubModelType.VideoWan,
                            HubModelType.MusicAudio,
                            HubModelType.SpeechTts,
                            HubModelType.SpeechAsr,
                            HubModelType.SpeechS2S,
                            HubModelType.DocumentOcr,
                            HubModelType.ImageUpscaler,
                            HubModelType.ImageMatting
                        )
                        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(choices) { choice ->
                                ComposerChip(
                                    label = choice.localizedLabel(),
                                    onClick = { selectedType = choice },
                                    selected = selectedType == choice
                                )
                            }
                        }
                    }

                    if (!importAsCompanion && selectedType == HubModelType.GgufChat && preview.kind == LocalImportKind.SingleFile) {
                        OutlinedButton(
                            onClick = onPickPairedMmproj,
                            modifier = Modifier.fillMaxWidth().heightIn(min = 40.dp),
                            shape = RoundedCornerShape(10.dp),
                            border = BorderStroke(0.5.dp, OmniColors.Line),
                            colors = ButtonDefaults.outlinedButtonColors(contentColor = OmniColors.Accent)
                        ) {
                            Text(
                                if (preview.pairedMmprojUri == null) tr(R.string.models_import_add_mmproj) else tr(R.string.models_replace_mmproj),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }
                }

                val canConfirm = preview.kind != LocalImportKind.MmprojProjector || selectedMmprojTargetId != null
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                    ModelButton(
                        text = tr(R.string.models_import_start),
                        onClick = { onConfirm(selectedType, importAsCompanion, selectedMmprojTargetId) },
                        enabled = canConfirm
                    )
                }
            }
        }
    }
}

@Composable
fun ModelStorageSheet(
    state: ModelHubUiState,
    hubViewModel: ModelHubViewModel,
    onModelsChanged: () -> Unit = {},
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val settings = state.storageSettings
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) {
        hubViewModel.refreshStoragePermission()
        onModelsChanged()
    }
    val customRootPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            hubViewModel.setCustomStorageDirectory(uri)
            onModelsChanged()
        }
    }
    val linkedDirPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocumentTree()
    ) { uri ->
        if (uri != null) {
            hubViewModel.addLinkedDirectory(uri, onModelsChanged)
        }
    }
    val privateLabel = tr(R.string.storage_mode_private)
    val sharedLabel = tr(R.string.storage_mode_shared_download)
    val customLabel = tr(R.string.common_custom)

    OmniSheet(tr(R.string.storage_sheet_title), onDismiss) {
        Column(
            Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = OmniColors.Field,
                border = BorderStroke(0.5.dp, OmniColors.Line),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(
                        tr(R.string.storage_active_dir_label),
                        color = OmniColors.Muted,
                        style = MaterialTheme.typography.labelSmall
                    )
                    Text(
                        state.activeStoragePath.ifBlank { tr(R.string.storage_mode_private) },
                        color = OmniColors.Ink,
                        style = MaterialTheme.typography.bodySmall,
                        fontFamily = FontFamily.Monospace
                    )
                    if (state.storage.availableBytes > 0L) {
                        Text(
                            tr(
                                R.string.models_storage_line,
                                formatBytesCompact(state.storage.modelsUsedBytes),
                                formatBytesCompact(state.storage.availableBytes)
                            ),
                            color = OmniColors.Dim,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                }
            }

            if (!state.hasExternalStoragePermission) {
                Surface(
                    shape = RoundedCornerShape(12.dp),
                    color = OmniColors.Field,
                    border = BorderStroke(0.5.dp, OmniColors.Line),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            tr(R.string.storage_perm_desc),
                            color = OmniColors.Muted,
                            style = MaterialTheme.typography.bodySmall
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ModelButton(
                                text = tr(R.string.storage_grant_perm),
                                onClick = {
                                    runCatching {
                                        permissionLauncher.launch(ModelStorageConfig.buildAllFilesPermissionIntent(context))
                                    }
                                }
                            )
                            ModelButton(
                                text = tr(R.string.storage_refresh_perm),
                                onClick = {
                                    hubViewModel.refreshStoragePermission()
                                    onModelsChanged()
                                }
                            )
                        }
                    }
                }
            }

            Text(tr(R.string.storage_download_root_title), color = OmniColors.Ink, style = MaterialTheme.typography.labelLarge)
            OmniTabs(
                items = ModelStorageMode.entries,
                selected = settings.mode,
                label = { mode ->
                    when (mode) {
                        ModelStorageMode.Private -> privateLabel
                        ModelStorageMode.SharedDownload -> sharedLabel
                        ModelStorageMode.Custom -> customLabel
                    }
                },
                onSelect = { mode ->
                    if (mode == ModelStorageMode.Custom && settings.customPath.isBlank()) {
                        if (state.hasExternalStoragePermission) {
                            customRootPicker.launch(null)
                        } else {
                            hubViewModel.setStorageMode(mode)
                        }
                    } else {
                        hubViewModel.setStorageMode(mode)
                        onModelsChanged()
                    }
                }
            )
            Text(
                tr(
                    when (settings.mode) {
                        ModelStorageMode.Private -> R.string.storage_mode_private_desc
                        ModelStorageMode.SharedDownload -> R.string.storage_mode_shared_desc
                        ModelStorageMode.Custom -> R.string.storage_mode_custom_desc
                    }
                ),
                color = OmniColors.Muted,
                style = MaterialTheme.typography.bodySmall
            )
            if (settings.mode == ModelStorageMode.Custom || settings.customPath.isNotBlank()) {
                OutlinedButton(
                    onClick = { customRootPicker.launch(null) },
                    enabled = state.hasExternalStoragePermission,
                    modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp),
                    shape = RoundedCornerShape(10.dp),
                    border = BorderStroke(0.5.dp, OmniColors.Line),
                    colors = ButtonDefaults.outlinedButtonColors(contentColor = OmniColors.Accent)
                ) {
                    Icon(Icons.Outlined.FolderOpen, null, modifier = Modifier.size(16.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(tr(R.string.storage_pick_custom_dir), maxLines = 1)
                }
            }

            HorizontalDivider(thickness = 0.5.dp, color = OmniColors.Line)

            Text(tr(R.string.storage_linked_title), color = OmniColors.Ink, style = MaterialTheme.typography.labelLarge)
            Text(tr(R.string.storage_linked_desc), color = OmniColors.Muted, style = MaterialTheme.typography.bodySmall)

            settings.linkedDirs.forEach { dirPath ->
                Surface(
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
                        Text(
                            ModelStorageConfig.compactDisplayPath(dirPath),
                            color = OmniColors.Ink,
                            style = MaterialTheme.typography.bodySmall,
                            fontFamily = FontFamily.Monospace,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(
                            onClick = { hubViewModel.removeLinkedDirectory(dirPath, onModelsChanged) },
                            modifier = Modifier.size(32.dp)
                        ) {
                            Icon(Icons.Outlined.Close, tr(R.string.common_delete), tint = OmniColors.Muted, modifier = Modifier.size(16.dp))
                        }
                    }
                }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                ModelButton(
                    text = tr(R.string.storage_add_linked_dir),
                    onClick = { linkedDirPicker.launch(null) },
                    enabled = state.hasExternalStoragePermission && !state.scanningExternalDirs,
                    modifier = Modifier.weight(1f)
                )
                if (settings.linkedDirs.isNotEmpty()) {
                    ModelButton(
                        text = if (state.scanningExternalDirs) tr(R.string.storage_scanning) else tr(R.string.storage_rescan),
                        onClick = { hubViewModel.rescanLinkedDirectories(onModelsChanged) },
                        enabled = state.hasExternalStoragePermission && !state.scanningExternalDirs
                    )
                }
            }

            state.externalScanSummary?.let { summary ->
                Text(summary, color = OmniColors.Success, style = MaterialTheme.typography.bodySmall)
            }
            state.storageError?.let { err ->
                Text(err, color = OmniColors.Danger, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
fun MirrorSourceSheet(
    state: ModelHubUiState,
    hubViewModel: ModelHubViewModel,
    onDismiss: () -> Unit
) {
    val settings = state.hubSettings
    val customLabel = tr(R.string.common_custom)
    var customUrl by remember(settings.customBaseUrl) { mutableStateOf(settings.customBaseUrl) }
    var token by remember(settings.token) { mutableStateOf(settings.token) }
    OmniSheet(tr(R.string.models_mirror_title), onDismiss) {
        Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            OmniTabs(
                items = HubMirrorMode.entries,
                selected = settings.mode,
                label = {
                    when (it) {
                        HubMirrorMode.Official -> "Hugging Face"
                        HubMirrorMode.HfMirror -> "HF-Mirror"
                        HubMirrorMode.Custom -> customLabel
                    }
                },
                onSelect = hubViewModel::setMirrorMode
            )
            Text(
                tr(R.string.models_mirror_desc, settings.effectiveBaseUrl),
                color = OmniColors.Muted,
                style = MaterialTheme.typography.bodySmall
            )
            if (settings.mode == HubMirrorMode.Custom) {
                OmniTextField(
                    value = customUrl,
                    onValueChange = {
                        customUrl = it
                        hubViewModel.setCustomMirrorUrl(it)
                    },
                    label = tr(R.string.models_mirror_custom_url),
                    placeholder = "https://hf-mirror.com",
                    modifier = Modifier.fillMaxWidth()
                )
            }
            var tokenVisible by remember { mutableStateOf(false) }
            OmniTextField(
                value = token,
                onValueChange = {
                    token = it
                    hubViewModel.setHubToken(it)
                },
                label = tr(R.string.models_mirror_token),
                placeholder = "hf_...",
                visualTransformation = if (tokenVisible) {
                    androidx.compose.ui.text.input.VisualTransformation.None
                } else {
                    androidx.compose.ui.text.input.PasswordVisualTransformation()
                },
                trailingIcon = {
                    IconButton(onClick = { tokenVisible = !tokenVisible }) {
                        Icon(
                            if (tokenVisible) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility,
                            contentDescription = tr(if (tokenVisible) R.string.common_hide_token else R.string.common_show_token),
                            tint = OmniColors.Muted
                        )
                    }
                },
                modifier = Modifier.fillMaxWidth()
            )
            state.settingsError?.let {
                Text(it, color = OmniColors.Danger, style = MaterialTheme.typography.bodySmall)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                ModelButton(
                    text = if (state.probing) tr(R.string.models_testing) else tr(R.string.models_test_conn),
                    onClick = hubViewModel::probeHub,
                    enabled = !state.probing
                )
                state.probeResult?.let { result ->
                    Text(
                        result.localizedMessage(),
                        color = if (result.reachable) OmniColors.Success else OmniColors.Danger,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.weight(1f)
                    )
                }
            }
        }
    }
}

@Composable
private fun ModelRow(
    name: String,
    status: String,
    ready: Boolean,
    trailing: (@Composable RowScope.() -> Unit)? = null,
    below: (@Composable () -> Unit)? = null
) {
    Column(Modifier.fillMaxWidth()) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 64.dp).padding(vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(Modifier.weight(1f).padding(end = 8.dp)) {
                Text(name, color = OmniColors.Ink, style = MaterialTheme.typography.bodyLarge)
                Text(
                    status,
                    color = if (ready) OmniColors.Success else OmniColors.Muted,
                    style = MaterialTheme.typography.bodySmall
                )
            }
            if (trailing != null) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    content = trailing
                )
            }
        }
        below?.invoke()
        HorizontalDivider(thickness = 0.5.dp, color = OmniColors.Line)
    }
}

@Composable
private fun ModelButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    danger: Boolean = false
) {
    OutlinedButton(
        onClick = onClick,
        enabled = enabled,
        modifier = modifier.heightIn(min = 44.dp),
        shape = RoundedCornerShape(12.dp),
        border = BorderStroke(0.5.dp, OmniColors.Line),
        colors = ButtonDefaults.outlinedButtonColors(
            contentColor = if (danger) OmniColors.Danger else OmniColors.Accent,
            disabledContentColor = OmniColors.Dim
        ),
        contentPadding = PaddingValues(horizontal = 14.dp)
    ) { Text(text, maxLines = 1) }
}

@Composable
private fun ConfirmModelDelete(name: String, text: String, onConfirm: () -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr(R.string.models_delete_confirm, name)) },
        text = { Text(text) },
        confirmButton = { TextButton(onClick = onConfirm) { Text(tr(R.string.common_delete), color = OmniColors.Danger) } },
        dismissButton = { TextButton(onClick = onDismiss) { Text(tr(R.string.common_cancel)) } },
        containerColor = OmniColors.Raised
    )
}

private fun formatCount(value: Long): String = when {
    value >= 1_000_000L -> String.format(Locale.getDefault(), "%.1fM", value / 1_000_000.0)
    value >= 1_000L -> String.format(Locale.getDefault(), "%.1fK", value / 1_000.0)
    else -> value.toString()
}
