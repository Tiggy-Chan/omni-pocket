package com.tiggy.qwenimage

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tiggy.qwenimage.data.AsrFamily
import com.tiggy.qwenimage.data.AsrJob
import com.tiggy.qwenimage.data.AsrLanguage
import com.tiggy.qwenimage.data.AsrRecord
import com.tiggy.qwenimage.data.AsrSettings
import com.tiggy.qwenimage.data.HubModelType
import com.tiggy.qwenimage.data.InstalledHubModel
import com.tiggy.qwenimage.data.InstalledHubModelsRepository
import com.tiggy.qwenimage.data.PackagedModelRepository
import com.tiggy.qwenimage.data.PackagedModelStatus
import com.tiggy.qwenimage.data.SpeechComputeBackend
import com.tiggy.qwenimage.engine.AsrEngine
import com.tiggy.qwenimage.engine.AudioRecorderHelper
import com.tiggy.qwenimage.engine.InferenceKeepAliveManager
import com.tiggy.qwenimage.engine.LocalInferenceCoordinator
import com.tiggy.qwenimage.engine.NativeS2sTurnResult
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.io.File
import java.util.UUID

data class AsrModelOption(
    val id: String,
    val name: String,
    val family: AsrFamily,
    val modelFile: File?,
    val ready: Boolean,
    val isBuiltIn: Boolean
)

data class TranscribeUiState(
    val settings: AsrSettings = AsrSettings(),
    val builtInAsrStatus: PackagedModelStatus? = null,
    val builtInS2sStatus: PackagedModelStatus? = null,
    val availableModels: List<AsrModelOption> = emptyList(),
    val s2sModels: List<AsrModelOption> = emptyList(),
    val downloadingAsr: Boolean = false,
    val asrDownloadProgress: Float = 0f,
    val asrDownloadMessage: String = "",
    val downloadingS2s: Boolean = false,
    val s2sDownloadProgress: Float = 0f,
    val s2sDownloadMessage: String = "",
    val isRecording: Boolean = false,
    val micAmplitude: Float = 0f,
    val recordingSec: Int = 0,
    val activeJob: AsrJob? = null,
    val records: List<AsrRecord> = emptyList(),
    val error: String? = null
) {
    val activeModel: AsrModelOption?
        get() = availableModels.firstOrNull { it.id == settings.selectedModelId }
            ?: availableModels.firstOrNull { it.ready }
            ?: availableModels.firstOrNull()

    val activeS2sModel: AsrModelOption?
        get() = s2sModels.firstOrNull { it.ready }
}

class TranscribeViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences("omni_asr_prefs", Application.MODE_PRIVATE)
    private val hubRepo = InstalledHubModelsRepository.get(application)
    private val coordinator = LocalInferenceCoordinator.shared
    private val builtInAsrRepo = PackagedModelRepository(
        context = application,
        assetName = "sensevoice_asr.json",
        dirRelativePath = "models/sensevoice_asr",
        displayName = "SenseVoice-Small"
    )
    private val builtInS2sRepo = PackagedModelRepository(
        context = application,
        assetName = "lfm3_audio.json",
        dirRelativePath = "models/lfm3_audio",
        displayName = "LFM3-Audio 2B"
    )
    private val engine = AsrEngine(application)
    val recorder = AudioRecorderHelper(viewModelScope)

    private val _state = MutableStateFlow(
        TranscribeUiState(
            settings = loadSettings(),
            records = engine.loadHistory()
        )
    )
    val state: StateFlow<TranscribeUiState> = _state.asStateFlow()

    private var activeTranscribeJob: Job? = null
    private var asrDownloadJob: Job? = null
    private var s2sDownloadJob: Job? = null

    init {
        refreshModels()
        viewModelScope.launch {
            hubRepo.models.collect { refreshModels() }
        }
        viewModelScope.launch {
            recorder.isRecording.collect { rec -> _state.update { it.copy(isRecording = rec) } }
        }
        viewModelScope.launch {
            recorder.amplitude.collect { amp -> _state.update { it.copy(micAmplitude = amp) } }
        }
        viewModelScope.launch {
            recorder.elapsedSec.collect { sec -> _state.update { it.copy(recordingSec = sec) } }
        }
    }

    fun refreshModels() {
        val asrStatus = builtInAsrRepo.status()
        val s2sStatus = builtInS2sRepo.status()
        val installed = hubRepo.models.value

        val asrOptions = buildList {
            val builtInFile = File(builtInAsrRepo.modelDir, "sensevoice-small-q8-audiocpp-v1.gguf")
                .takeIf { it.isFile && asrStatus.ready }
            add(
                AsrModelOption(
                    id = AsrSettings.BUILTIN_SENSEVOICE_ID,
                    name = "SenseVoice-Small (242 MB)",
                    family = AsrFamily.SenseVoice,
                    modelFile = builtInFile,
                    ready = builtInFile != null,
                    isBuiltIn = true
                )
            )
            installed.filter { it.type == HubModelType.SpeechAsr }.forEach { model ->
                val f = hubRepo.entryFile(model).takeIf { it.isFile }
                val fam = AsrFamily.fromWire(model.metadata["family"])
                    ?: AsrFamily.detectFromName(model.name + " " + model.entryFile)
                    ?: AsrFamily.Qwen3Asr
                add(
                    AsrModelOption(
                        id = model.id,
                        name = model.name,
                        family = fam,
                        modelFile = f,
                        ready = f != null,
                        isBuiltIn = false
                    )
                )
            }
        }

        val s2sOptions = buildList {
            val builtInS2sFile = File(builtInS2sRepo.modelDir, "LFM3-Audio-2B-Q4_K_M.gguf")
                .takeIf { it.isFile && s2sStatus.ready }
            add(
                AsrModelOption(
                    id = AsrSettings.BUILTIN_LFM3_AUDIO_ID,
                    name = "LFM3-Audio 2B (1.31 GB)",
                    family = AsrFamily.Lfm3Audio,
                    modelFile = builtInS2sFile,
                    ready = builtInS2sFile != null,
                    isBuiltIn = true
                )
            )
            installed.filter { it.type == HubModelType.SpeechS2S }.forEach { model ->
                val f = hubRepo.entryFile(model).takeIf { it.isFile }
                val fam = AsrFamily.fromWire(model.metadata["family"])
                    ?: AsrFamily.detectFromName(model.name + " " + model.entryFile)
                    ?: AsrFamily.Lfm3Audio
                add(
                    AsrModelOption(
                        id = model.id,
                        name = model.name,
                        family = fam,
                        modelFile = f,
                        ready = f != null,
                        isBuiltIn = false
                    )
                )
            }
        }

        _state.update {
            it.copy(
                builtInAsrStatus = asrStatus,
                builtInS2sStatus = s2sStatus,
                availableModels = asrOptions,
                s2sModels = s2sOptions
            )
        }
    }

    fun updateSettings(transform: (AsrSettings) -> AsrSettings) {
        val next = transform(_state.value.settings)
        prefs.edit().putString("settings_json", next.toJson().toString()).apply()
        _state.update { it.copy(settings = next, error = null) }
    }

    fun selectModel(modelId: String) = updateSettings { it.copy(selectedModelId = modelId) }
    fun setLanguage(lang: AsrLanguage) = updateSettings { it.copy(language = lang) }
    fun setBackend(backend: SpeechComputeBackend) = updateSettings { it.copy(backend = backend) }
    fun setThreads(threads: Int) = updateSettings { it.copy(threads = threads.coerceIn(2, 8)) }
    fun setEnableItn(enable: Boolean) = updateSettings { it.copy(enableItn = enable) }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    fun downloadBuiltInAsr() {
        if (_state.value.downloadingAsr) return
        asrDownloadJob?.cancel()
        _state.update { it.copy(downloadingAsr = true, asrDownloadProgress = 0f, asrDownloadMessage = "准备下载 SenseVoice-Small…", error = null) }
        asrDownloadJob = viewModelScope.launch {
            try {
                builtInAsrRepo.download { file, done, total ->
                    val frac = if (total > 0L) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                    _state.update {
                        it.copy(
                            asrDownloadProgress = frac,
                            asrDownloadMessage = "$file · ${(frac * 100).toInt()}%"
                        )
                    }
                }
                builtInAsrRepo.verify { msg ->
                    _state.update { it.copy(asrDownloadMessage = msg) }
                }
                refreshModels()
                _state.update { it.copy(downloadingAsr = false, asrDownloadProgress = 1f, asrDownloadMessage = "下载完成") }
            } catch (e: CancellationException) {
                _state.update { it.copy(downloadingAsr = false, asrDownloadMessage = "已取消") }
            } catch (t: Throwable) {
                _state.update { it.copy(downloadingAsr = false, error = "SenseVoice-Small 下载失败：${t.message}") }
            }
        }
    }

    fun deleteBuiltInAsr() {
        viewModelScope.launch(Dispatchers.IO) {
            builtInAsrRepo.delete()
            refreshModels()
        }
    }

    fun downloadBuiltInS2s() {
        if (_state.value.downloadingS2s) return
        s2sDownloadJob?.cancel()
        _state.update { it.copy(downloadingS2s = true, s2sDownloadProgress = 0f, s2sDownloadMessage = "准备下载 LFM3-Audio 2B…", error = null) }
        s2sDownloadJob = viewModelScope.launch {
            try {
                builtInS2sRepo.download { file, done, total ->
                    val frac = if (total > 0L) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                    _state.update {
                        it.copy(
                            s2sDownloadProgress = frac,
                            s2sDownloadMessage = "$file · ${(frac * 100).toInt()}%"
                        )
                    }
                }
                builtInS2sRepo.verify { msg ->
                    _state.update { it.copy(s2sDownloadMessage = msg) }
                }
                refreshModels()
                _state.update { it.copy(downloadingS2s = false, s2sDownloadProgress = 1f, s2sDownloadMessage = "下载完成") }
            } catch (e: CancellationException) {
                _state.update { it.copy(downloadingS2s = false, s2sDownloadMessage = "已取消") }
            } catch (t: Throwable) {
                _state.update { it.copy(downloadingS2s = false, error = "LFM3-Audio 2B 下载失败：${t.message}") }
            }
        }
    }

    fun deleteBuiltInS2s() {
        viewModelScope.launch(Dispatchers.IO) {
            builtInS2sRepo.delete()
            refreshModels()
        }
    }

    fun startRecording() {
        val out = engine.newRecordingFile()
        val res = recorder.start(out)
        res.onFailure { err ->
            _state.update { it.copy(error = err.message ?: "无法启动录音") }
        }
    }

    fun cancelRecording() {
        viewModelScope.launch { recorder.cancel() }
    }

    fun stopRecordingAndTranscribe() {
        viewModelScope.launch {
            val captured = recorder.stop()
            if (captured == null) {
                _state.update { it.copy(error = "录音时长过短，请重试") }
                return@launch
            }
            val (wavFile, _) = captured
            launchTranscription(wavFile, title = "离线录音 ${java.text.SimpleDateFormat("MM-dd HH:mm", java.util.Locale.getDefault()).format(java.util.Date())}")
        }
    }

    fun importAndTranscribe(uri: Uri) {
        viewModelScope.launch {
            val displayName = resolveUriDisplayName(uri) ?: "导入音频"
            _state.update {
                it.copy(
                    activeJob = AsrJob(UUID.randomUUID().toString(), displayName, 0.04f, "正在解码音频文件…"),
                    error = null
                )
            }
            val destWav = engine.newRecordingFile()
            val decoded = runCatching {
                AudioRecorderHelper.decodeAudioUriToMono16kWav(getApplication(), uri, destWav)
            }
            decoded.onFailure { err ->
                destWav.delete()
                _state.update { it.copy(activeJob = null, error = "音频解码失败：${err.message}") }
            }.onSuccess {
                launchTranscription(destWav, title = displayName.substringBeforeLast('.'))
            }
        }
    }

    fun launchTranscription(audioWav: File, title: String) {
        val model = _state.value.activeModel
        if (model == null || !model.ready || model.modelFile == null) {
            _state.update { it.copy(activeJob = null, error = "请先在「模型」页下载 SenseVoice-Small 或其他转写模型") }
            return
        }
        activeTranscribeJob?.cancel()
        val jobId = UUID.randomUUID().toString()
        _state.update {
            it.copy(
                activeJob = AsrJob(jobId, title, 0.06f, "等待推理队列…"),
                error = null
            )
        }
        activeTranscribeJob = viewModelScope.launch {
            val app = getApplication<Application>()
            InferenceKeepAliveManager.begin(app, "语音转写", title, onCancel = ::cancelActive)
            try {
                val record = coordinator.withInference("asr:$jobId") {
                    engine.transcribe(
                        audioFile = audioWav,
                        title = title,
                        modelFile = model.modelFile,
                        modelId = model.id,
                        modelName = model.name,
                        family = model.family,
                        settings = _state.value.settings
                    ) { upd ->
                        _state.update { s ->
                            s.copy(activeJob = s.activeJob?.copy(progress = upd.progress ?: s.activeJob.progress, stage = upd.stage ?: s.activeJob.stage))
                        }
                        InferenceKeepAliveManager.update(upd.stage ?: title, upd.progress)
                    }
                }
                if (record == null) {
                    _state.update { it.copy(activeJob = null, error = "当前有其他本地推理任务正在执行，请稍后再试") }
                    return@launch
                }
                val updated = listOf(record) + _state.value.records.take(59)
                engine.saveHistory(updated)
                _state.update { it.copy(activeJob = null, records = updated, error = null) }
            } catch (e: CancellationException) {
                _state.update { it.copy(activeJob = null) }
            } catch (t: Throwable) {
                _state.update { it.copy(activeJob = null, error = t.message ?: "转写失败") }
            } finally {
                InferenceKeepAliveManager.end()
            }
        }
    }

    /** Direct suspend helper used by Chat Voice Input and Cascaded Live Voice Call. */
    suspend fun transcribeAudioDirect(audioWav: File): Result<String> {
        refreshModels()
        val model = _state.value.activeModel
        if (model == null || !model.ready || model.modelFile == null) {
            return Result.failure(IllegalStateException("请先在「模型」页下载 SenseVoice-Small (242 MB) 离线语音转写模型"))
        }
        return runCatching {
            val rec = coordinator.withInference("asr-quick") {
                engine.transcribe(
                    audioFile = audioWav,
                    title = "语音输入",
                    modelFile = model.modelFile,
                    modelId = model.id,
                    modelName = model.name,
                    family = model.family,
                    settings = _state.value.settings
                ) {}
            } ?: throw IllegalStateException("本地推理忙，请稍候重试")
            rec.text
        }
    }

    /** Direct suspend helper used by Native S2S Live Voice Call (LFM3-Audio / Ming-3.0-Audio). */
    suspend fun runNativeS2sDirect(
        inputWav: File,
        onStage: (String) -> Unit
    ): Result<NativeS2sTurnResult> {
        refreshModels()
        val model = _state.value.activeS2sModel
        if (model == null || !model.ready || model.modelFile == null) {
            return Result.failure(IllegalStateException("请先在「模型」页下载 LFM3-Audio 2B 端到端语音通话模型"))
        }
        return runCatching {
            coordinator.withInference("s2s-live") {
                engine.runNativeS2sTurn(
                    inputWav = inputWav,
                    modelFile = model.modelFile,
                    family = model.family,
                    backend = _state.value.settings.backend,
                    threads = _state.value.settings.threads
                ) { upd -> upd.stage?.let(onStage) }
            } ?: throw IllegalStateException("本地推理忙，请稍候重试")
        }
    }

    fun cancelActive() {
        engine.cancelActive()
        activeTranscribeJob?.cancel()
        _state.update { it.copy(activeJob = null) }
    }

    fun deleteRecord(record: AsrRecord) {
        engine.deleteRecord(record)
        val updated = _state.value.records.filterNot { it.id == record.id }
        engine.saveHistory(updated)
        _state.update { it.copy(records = updated) }
    }

    private fun resolveUriDisplayName(uri: Uri): String? = runCatching {
        getApplication<Application>().contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }.getOrNull()

    private fun loadSettings(): AsrSettings = runCatching {
        prefs.getString("settings_json", null)?.let { AsrSettings.fromJson(JSONObject(it)) }
    }.getOrNull() ?: AsrSettings()
}
