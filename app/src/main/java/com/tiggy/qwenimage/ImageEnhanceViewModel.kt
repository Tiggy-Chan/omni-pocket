package com.tiggy.qwenimage

import android.app.Application
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tiggy.qwenimage.data.HubModelType
import com.tiggy.qwenimage.data.InstalledHubModelsRepository
import com.tiggy.qwenimage.data.MaskStroke
import com.tiggy.qwenimage.data.PackagedModelRepository
import com.tiggy.qwenimage.data.PackagedModelStatus
import com.tiggy.qwenimage.engine.ImageEnhanceEngine
import com.tiggy.qwenimage.engine.ImageEnhanceResult
import com.tiggy.qwenimage.engine.InferenceKeepAliveManager
import com.tiggy.qwenimage.engine.LocalInferenceCoordinator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File

data class ImageEnhanceUiState(
    val upscalerStatus: PackagedModelStatus? = null,
    val mattingStatus: PackagedModelStatus? = null,
    val downloadingUpscaler: Boolean = false,
    val upscalerDownloadProgress: Float = 0f,
    val upscalerDownloadMessage: String = "",
    val downloadingMatting: Boolean = false,
    val mattingDownloadProgress: Float = 0f,
    val mattingDownloadMessage: String = "",
    val processing: Boolean = false,
    val progress: Float = 0f,
    val stage: String = "",
    val lastResult: ImageEnhanceResult? = null,
    val error: String? = null
) {
    val upscalerReady: Boolean get() = upscalerStatus?.ready == true
    val mattingReady: Boolean get() = mattingStatus?.ready == true
}

class ImageEnhanceViewModel(application: Application) : AndroidViewModel(application) {
    private val coordinator = LocalInferenceCoordinator.shared
    private val hubRepo = InstalledHubModelsRepository.get(application)
    private val upscalerRepo = PackagedModelRepository(
        context = application,
        assetName = "realesrgan_x4.json",
        dirRelativePath = "models/realesrgan_x4",
        displayName = "Real-ESRGAN 4×"
    )
    private val mattingRepo = PackagedModelRepository(
        context = application,
        assetName = "birefnet_lite.json",
        dirRelativePath = "models/birefnet_lite",
        displayName = "BiRefNet-lite 抠图"
    )
    private val engine = ImageEnhanceEngine(application)

    private val _state = MutableStateFlow(ImageEnhanceUiState())
    val state: StateFlow<ImageEnhanceUiState> = _state.asStateFlow()

    private var activeJob: Job? = null
    private var upscalerDlJob: Job? = null
    private var mattingDlJob: Job? = null

    init {
        refreshModels()
        viewModelScope.launch { hubRepo.models.collect { refreshModels() } }
    }

    fun refreshModels() {
        val up = runCatching { upscalerRepo.status() }.getOrNull()
        val mat = runCatching { mattingRepo.status() }.getOrNull()
        _state.update { it.copy(upscalerStatus = up, mattingStatus = mat) }
    }

    fun clearError() = _state.update { it.copy(error = null) }
    fun clearLastResult() = _state.update { it.copy(lastResult = null) }

    private fun resolveUpscalerFile(): File? {
        val builtIn = File(upscalerRepo.modelDir, "RealESRGAN_x4plus_6B.safetensors")
        if (builtIn.isFile && builtIn.length() > 1_000_000L) return builtIn
        val legacy = File(upscalerRepo.modelDir, "RealESRGAN_x4plus.safetensors")
        if (legacy.isFile && legacy.length() > 1_000_000L) return legacy
        return hubRepo.models.value
            .firstOrNull { it.type == HubModelType.ImageUpscaler }
            ?.let { hubRepo.entryFile(it) }
            ?.takeIf { it.isFile }
    }

    private fun resolveMattingFile(): File? {
        val builtIn = File(mattingRepo.modelDir, "birefnet_lite_fp16.onnx")
        if (builtIn.isFile && builtIn.length() > 1_000_000L) return builtIn
        return hubRepo.models.value
            .firstOrNull { it.type == HubModelType.ImageMatting }
            ?.let { hubRepo.entryFile(it) }
            ?.takeIf { it.isFile }
    }

    fun downloadUpscaler() {
        if (_state.value.downloadingUpscaler) return
        upscalerDlJob?.cancel()
        _state.update { it.copy(downloadingUpscaler = true, upscalerDownloadProgress = 0f, upscalerDownloadMessage = "准备下载 Real-ESRGAN 4×…", error = null) }
        upscalerDlJob = viewModelScope.launch {
            try {
                upscalerRepo.download { file, done, total ->
                    val frac = if (total > 0L) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                    _state.update { it.copy(upscalerDownloadProgress = frac, upscalerDownloadMessage = "$file · ${(frac * 100).toInt()}%") }
                }
                upscalerRepo.verify { msg -> _state.update { it.copy(upscalerDownloadMessage = msg) } }
                refreshModels()
                _state.update { it.copy(downloadingUpscaler = false, upscalerDownloadProgress = 1f, upscalerDownloadMessage = "下载完成") }
            } catch (_: CancellationException) {
                _state.update { it.copy(downloadingUpscaler = false, upscalerDownloadMessage = "已取消") }
            } catch (t: Throwable) {
                _state.update { it.copy(downloadingUpscaler = false, error = "Real-ESRGAN 下载失败：${t.message}") }
            }
        }
    }

    fun deleteUpscaler() {
        viewModelScope.launch(Dispatchers.IO) {
            upscalerRepo.delete()
            refreshModels()
        }
    }

    fun downloadMatting() {
        if (_state.value.downloadingMatting) return
        mattingDlJob?.cancel()
        _state.update { it.copy(downloadingMatting = true, mattingDownloadProgress = 0f, mattingDownloadMessage = "准备下载 BiRefNet-lite…", error = null) }
        mattingDlJob = viewModelScope.launch {
            try {
                mattingRepo.download { file, done, total ->
                    val frac = if (total > 0L) (done.toFloat() / total.toFloat()).coerceIn(0f, 1f) else 0f
                    _state.update { it.copy(mattingDownloadProgress = frac, mattingDownloadMessage = "$file · ${(frac * 100).toInt()}%") }
                }
                mattingRepo.verify { msg -> _state.update { it.copy(mattingDownloadMessage = msg) } }
                refreshModels()
                _state.update { it.copy(downloadingMatting = false, mattingDownloadProgress = 1f, mattingDownloadMessage = "下载完成") }
            } catch (_: CancellationException) {
                _state.update { it.copy(downloadingMatting = false, mattingDownloadMessage = "已取消") }
            } catch (t: Throwable) {
                _state.update { it.copy(downloadingMatting = false, error = "BiRefNet-lite 下载失败：${t.message}") }
            }
        }
    }

    fun deleteMatting() {
        viewModelScope.launch(Dispatchers.IO) {
            mattingRepo.delete()
            refreshModels()
        }
    }

    fun upscaleImageUri(uri: Uri, onResult: ((ImageEnhanceResult) -> Unit)? = null) {
        runEnhance(
            title = "Real-ESRGAN 4× 超分",
            modelMissingMsg = "请先在「模型」页下载 Real-ESRGAN 4× 超分模型（64 MB）",
            modelProvider = ::resolveUpscalerFile,
            runner = { modelFile, onStage ->
                val staged = engine.stageInputPng(uri, maxInputSide = 768)
                try {
                    engine.upscaleEsrgan(staged, modelFile, onUpdate = onStage)
                } finally {
                    staged.delete()
                }
            },
            onResult = onResult
        )
    }

    fun upscaleImageFile(file: File, onResult: ((ImageEnhanceResult) -> Unit)? = null) {
        runEnhance(
            title = "Real-ESRGAN 4× 超分",
            modelMissingMsg = "请先在「模型」页下载 Real-ESRGAN 4× 超分模型（64 MB）",
            modelProvider = ::resolveUpscalerFile,
            runner = { modelFile, onStage ->
                val staged = engine.stageInputFilePng(file, maxInputSide = 768)
                try {
                    engine.upscaleEsrgan(staged, modelFile, onUpdate = onStage)
                } finally {
                    staged.delete()
                }
            },
            onResult = onResult
        )
    }

    fun removeBackgroundUri(uri: Uri, onResult: ((ImageEnhanceResult) -> Unit)? = null) {
        runEnhance(
            title = "BiRefNet 智能抠图",
            modelMissingMsg = "请先在「模型」页下载 BiRefNet-lite 抠图模型（109 MB）",
            modelProvider = ::resolveMattingFile,
            runner = { modelFile, onStage ->
                val staged = engine.stageInputPng(uri, maxInputSide = 2048)
                try {
                    engine.removeBackground(staged, modelFile, onUpdate = onStage)
                } finally {
                    staged.delete()
                }
            },
            onResult = onResult
        )
    }

    fun removeBackgroundFile(file: File, onResult: ((ImageEnhanceResult) -> Unit)? = null) {
        runEnhance(
            title = "BiRefNet 智能抠图",
            modelMissingMsg = "请先在「模型」页下载 BiRefNet-lite 抠图模型（109 MB）",
            modelProvider = ::resolveMattingFile,
            runner = { modelFile, onStage ->
                engine.removeBackground(file, modelFile, onUpdate = onStage)
            },
            onResult = onResult
        )
    }

    fun renderInpaintMask(width: Int, height: Int, strokes: List<MaskStroke>, invert: Boolean): File {
        val dir = File(getApplication<Application>().cacheDir, "omni_inpaint_masks").apply { mkdirs() }
        return ImageEnhanceEngine.renderInpaintMaskPng(
            width = width,
            height = height,
            strokes = strokes,
            invert = invert,
            destFile = File(dir, "mask_${System.currentTimeMillis()}.png")
        )
    }

    private fun runEnhance(
        title: String,
        modelMissingMsg: String,
        modelProvider: () -> File?,
        runner: suspend (File, (com.tiggy.qwenimage.engine.EngineUpdate) -> Unit) -> ImageEnhanceResult,
        onResult: ((ImageEnhanceResult) -> Unit)?
    ) {
        val modelFile = modelProvider()
        if (modelFile == null) {
            _state.update { it.copy(error = modelMissingMsg) }
            return
        }
        activeJob?.cancel()
        _state.update { it.copy(processing = true, progress = 0.05f, stage = "等待推理队列…", error = null) }
        activeJob = viewModelScope.launch {
            val app = getApplication<Application>()
            InferenceKeepAliveManager.begin(app, title, "准备中…", onCancel = ::cancelActive)
            try {
                val res = coordinator.withInference("enhance:$title") {
                    runner(modelFile) { upd ->
                        _state.update { s ->
                            s.copy(
                                progress = upd.progress ?: s.progress,
                                stage = upd.stage ?: s.stage
                            )
                        }
                        InferenceKeepAliveManager.update(upd.stage ?: title, upd.progress)
                    }
                }
                if (res == null) {
                    _state.update { it.copy(processing = false, error = "当前有其他本地推理任务正在执行，请稍后再试") }
                    return@launch
                }
                _state.update { it.copy(processing = false, progress = 1f, stage = res.summary, lastResult = res, error = null) }
                onResult?.invoke(res)
            } catch (_: CancellationException) {
                _state.update { it.copy(processing = false, stage = "") }
            } catch (t: Throwable) {
                _state.update { it.copy(processing = false, error = t.message ?: "$title 失败") }
            } finally {
                InferenceKeepAliveManager.end()
            }
        }
    }

    fun cancelActive() {
        engine.cancelActive()
        activeJob?.cancel()
        _state.update { it.copy(processing = false, stage = "") }
    }
}
