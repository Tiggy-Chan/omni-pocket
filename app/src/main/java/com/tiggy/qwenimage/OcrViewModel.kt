package com.tiggy.qwenimage

import android.app.Application
import android.net.Uri
import android.provider.OpenableColumns
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tiggy.qwenimage.data.HubModelType
import com.tiggy.qwenimage.data.InstalledHubModelsRepository
import com.tiggy.qwenimage.data.OcrJob
import com.tiggy.qwenimage.data.OcrModelFlavor
import com.tiggy.qwenimage.data.OcrRecord
import com.tiggy.qwenimage.data.OcrTaskMode
import com.tiggy.qwenimage.data.PackagedModelRepository
import com.tiggy.qwenimage.data.PackagedModelStatus
import com.tiggy.qwenimage.engine.InferenceKeepAliveManager
import com.tiggy.qwenimage.engine.LocalInferenceCoordinator
import com.tiggy.qwenimage.engine.OcrEngine
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID

data class OcrModelOption(
    val id: String,
    val name: String,
    val flavor: OcrModelFlavor,
    val modelFile: File?,
    val mmprojFile: File?,
    val ready: Boolean,
    val isBuiltIn: Boolean
)

data class OcrUiState(
    val selectedModelId: String = OcrRecord.BUILTIN_PADDLEOCR_ID,
    val mode: OcrTaskMode = OcrTaskMode.DocumentMarkdown,
    val builtInStatus: PackagedModelStatus? = null,
    val availableModels: List<OcrModelOption> = emptyList(),
    val downloading: Boolean = false,
    val downloadProgress: Float = 0f,
    val downloadMessage: String = "",
    val activeJob: OcrJob? = null,
    val streamingPreview: String = "",
    val records: List<OcrRecord> = emptyList(),
    val error: String? = null
) {
    val activeModel: OcrModelOption?
        get() = availableModels.firstOrNull { it.id == selectedModelId && it.ready }
            ?: availableModels.firstOrNull { it.ready }
            ?: availableModels.firstOrNull()
}

class OcrViewModel(application: Application) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences("omni_ocr_prefs", Application.MODE_PRIVATE)
    private val hubRepo = InstalledHubModelsRepository.get(application)
    private val coordinator = LocalInferenceCoordinator.shared
    private val builtInRepo = PackagedModelRepository(
        context = application,
        assetName = "paddleocr_vl.json",
        dirRelativePath = "models/paddleocr_vl",
        displayName = "PaddleOCR-VL 1.5"
    )
    private val engine = OcrEngine(application)

    private val _state = MutableStateFlow(
        OcrUiState(
            selectedModelId = prefs.getString("selected_model_id", OcrRecord.BUILTIN_PADDLEOCR_ID)
                ?: OcrRecord.BUILTIN_PADDLEOCR_ID,
            mode = OcrTaskMode.fromWire(prefs.getString("ocr_mode", OcrTaskMode.DocumentMarkdown.wire)),
            records = engine.loadHistory()
        )
    )
    val state: StateFlow<OcrUiState> = _state.asStateFlow()

    private var activeOcrJob: Job? = null
    private var downloadJob: Job? = null

    init {
        refreshModels()
        viewModelScope.launch {
            hubRepo.models.collect { refreshModels() }
        }
    }

    fun refreshModels() {
        val status = builtInRepo.status()
        val builtInMain = File(builtInRepo.modelDir, "PaddleOCR-VL-1.5-Q8_0.gguf").takeIf { it.isFile }
        val builtInMmproj = File(builtInRepo.modelDir, "mmproj-F16.gguf").takeIf { it.isFile }
        val installed = hubRepo.models.value

        val options = buildList {
            add(
                OcrModelOption(
                    id = OcrRecord.BUILTIN_PADDLEOCR_ID,
                    name = "PaddleOCR-VL 1.5 (Q8 · FP16)",
                    flavor = OcrModelFlavor.PaddleOcrVl,
                    modelFile = builtInMain,
                    mmprojFile = builtInMmproj,
                    ready = status.ready && builtInMain != null && builtInMmproj != null,
                    isBuiltIn = true
                )
            )
            // Dedicated OCR GGUFs downloaded from HF Hub (DeepSeek-OCR-2, PaddleOCR-VL-1.5, etc.)
            installed.filter { it.type == HubModelType.DocumentOcr }.forEach { model ->
                val mainF = hubRepo.entryFile(model).takeIf { it.isFile }
                val mmF = hubRepo.mmprojFile(model)?.takeIf { it.isFile }
                val flavor = OcrModelFlavor.detect(model.name + " " + model.repo)
                add(
                    OcrModelOption(
                        id = model.id,
                        name = model.name,
                        flavor = flavor,
                        modelFile = mainF,
                        mmprojFile = mmF,
                        ready = mainF != null && mmF != null,
                        isBuiltIn = false
                    )
                )
            }
            // Fallback: any installed Vision LLM with mmproj (Inkling-2-Mini / Qwen3-VL / Gemma 4)
            installed.filter { it.type == HubModelType.GgufChat }.forEach { model ->
                val mainF = hubRepo.entryFile(model).takeIf { it.isFile }
                val mmF = hubRepo.mmprojFile(model)?.takeIf { it.isFile }
                if (mainF != null && mmF != null) {
                    add(
                        OcrModelOption(
                            id = model.id,
                            name = "${model.name} (视觉对话模型)",
                            flavor = OcrModelFlavor.GeneralVlm,
                            modelFile = mainF,
                            mmprojFile = mmF,
                            ready = true,
                            isBuiltIn = false
                        )
                    )
                }
            }
        }
        _state.update { it.copy(builtInStatus = status, availableModels = options) }
    }

    fun selectModel(modelId: String) {
        prefs.edit().putString("selected_model_id", modelId).apply()
        _state.update { it.copy(selectedModelId = modelId, error = null) }
    }

    fun setMode(mode: OcrTaskMode) {
        prefs.edit().putString("ocr_mode", mode.wire).apply()
        _state.update { it.copy(mode = mode) }
    }

    fun clearError() {
        _state.update { it.copy(error = null) }
    }

    fun newCameraImageFile(): File = engine.newCameraImageFile()

    fun exportMarkdownFile(record: OcrRecord): File = engine.exportMarkdownFile(record)

    fun downloadBuiltInOcr() {
        if (_state.value.downloading) return
        downloadJob?.cancel()
        _state.update { it.copy(downloading = true, downloadProgress = 0f, downloadMessage = "准备下载 PaddleOCR-VL 1.8…", error = null) }
        downloadJob = viewModelScope.launch {
            try {
                builtInRepo.download { file, done, total ->
                    val frac = if (total > 0L) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                    _state.update {
                        it.copy(
                            downloadProgress = frac,
                            downloadMessage = "$file · ${(frac * 100).toInt()}%"
                        )
                    }
                }
                builtInRepo.verify { msg ->
                    _state.update { it.copy(downloadMessage = msg) }
                }
                refreshModels()
                _state.update { it.copy(downloading = false, downloadProgress = 1f, downloadMessage = "下载完成") }
            } catch (e: CancellationException) {
                _state.update { it.copy(downloading = false, downloadMessage = "已取消") }
            } catch (t: Throwable) {
                _state.update { it.copy(downloading = false, error = "PaddleOCR-VL 下载失败：${t.message}") }
            }
        }
    }

    fun deleteBuiltInOcr() {
        viewModelScope.launch(Dispatchers.IO) {
            builtInRepo.delete()
            refreshModels()
        }
    }

    fun scanImageUri(uri: Uri) {
        viewModelScope.launch {
            val name = resolveUriDisplayName(uri)?.substringBeforeLast('.') ?: "图片扫描"
            runCatching { engine.prepareImageFromUri(uri) }
                .onSuccess { file -> launchOcr(file, name) }
                .onFailure { err -> _state.update { it.copy(error = "读取图片失败：${err.message}") } }
        }
    }

    fun scanImageFile(file: File, title: String = "拍照扫描") {
        launchOcr(file, title)
    }

    fun scanPdfUri(uri: Uri, pageIndex: Int = 0) {
        viewModelScope.launch {
            val name = resolveUriDisplayName(uri)?.substringBeforeLast('.') ?: "PDF 文档"
            _state.update {
                it.copy(
                    activeJob = OcrJob(UUID.randomUUID().toString(), name, 0.05f, "正在渲染 PDF 页面…"),
                    error = null
                )
            }
            runCatching { engine.renderPdfPageFromUri(uri, pageIndex) }
                .onSuccess { (pngFile, totalPages) ->
                    val label = if (totalPages > 1) "$name · 第 ${pageIndex + 1}/$totalPages 页" else name
                    launchOcr(pngFile, label)
                }
                .onFailure { err ->
                    _state.update { it.copy(activeJob = null, error = "PDF 渲染失败：${err.message}") }
                }
        }
    }

    private fun launchOcr(imageFile: File, title: String) {
        refreshModels()
        val model = _state.value.activeModel
        if (model == null || !model.ready || model.modelFile == null || model.mmprojFile == null) {
            _state.update {
                it.copy(
                    activeJob = null,
                    error = "请先在「模型」页下载 PaddleOCR-VL 1.8，或安装任意带视觉投影（mmproj）的对话模型"
                )
            }
            return
        }
        activeOcrJob?.cancel()
        val mode = _state.value.mode
        _state.update {
            it.copy(
                activeJob = OcrJob(UUID.randomUUID().toString(), title, 0.08f, "等待推理队列…"),
                streamingPreview = "",
                error = null
            )
        }
        activeOcrJob = viewModelScope.launch {
            val app = getApplication<Application>()
            InferenceKeepAliveManager.begin(app, "文档扫描 OCR", title, onCancel = ::cancelActive)
            try {
                val record = coordinator.withInference("ocr:${title.hashCode()}") {
                    engine.recognize(
                        imageFile = imageFile,
                        title = title,
                        mode = mode,
                        modelFile = model.modelFile,
                        mmprojFile = model.mmprojFile,
                        modelId = model.id,
                        modelName = model.name,
                        flavor = model.flavor,
                        onStreamText = { preview ->
                            _state.update { it.copy(streamingPreview = preview) }
                        },
                        onUpdate = { upd ->
                            _state.update { s ->
                                s.copy(activeJob = s.activeJob?.copy(progress = upd.progress ?: s.activeJob.progress, stage = upd.stage ?: s.activeJob.stage))
                            }
                            InferenceKeepAliveManager.update(upd.stage ?: title, upd.progress)
                        }
                    )
                }
                if (record == null) {
                    _state.update { it.copy(activeJob = null, error = "当前有其他本地推理任务正在执行，请稍后再试") }
                    return@launch
                }
                val updated = listOf(record) + _state.value.records.take(59)
                engine.saveHistory(updated)
                _state.update { it.copy(activeJob = null, streamingPreview = "", records = updated, error = null) }
            } catch (e: CancellationException) {
                _state.update { it.copy(activeJob = null, streamingPreview = "") }
            } catch (t: Throwable) {
                _state.update { it.copy(activeJob = null, streamingPreview = "", error = t.message ?: "文档解析失败") }
            } finally {
                InferenceKeepAliveManager.end()
            }
        }
    }

    fun cancelActive() {
        engine.cancelActive()
        activeOcrJob?.cancel()
        _state.update { it.copy(activeJob = null, streamingPreview = "") }
    }

    fun deleteRecord(record: OcrRecord) {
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

    override fun onCleared() {
        super.onCleared()
        engine.cancelActive()
    }
}
