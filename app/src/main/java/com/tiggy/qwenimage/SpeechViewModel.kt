package com.tiggy.qwenimage

import android.app.Application
import android.content.Context
import android.net.Uri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.tiggy.qwenimage.data.HubModelType
import com.tiggy.qwenimage.data.InstalledHubModel
import com.tiggy.qwenimage.data.InstalledHubModelsRepository
import com.tiggy.qwenimage.data.ModelDownloadManager
import com.tiggy.qwenimage.data.PackagedModelRepository
import com.tiggy.qwenimage.data.PackagedModelStatus
import com.tiggy.qwenimage.data.SpeechClip
import com.tiggy.qwenimage.data.SpeechFamily
import com.tiggy.qwenimage.data.SpeechJob
import com.tiggy.qwenimage.data.SpeechSettings
import com.tiggy.qwenimage.data.SpeechTaskMode
import com.tiggy.qwenimage.engine.InferenceKeepAliveManager
import com.tiggy.qwenimage.engine.LocalInferenceCoordinator
import com.tiggy.qwenimage.engine.SpeechEngine
import com.tiggy.qwenimage.engine.stripMarkdownForSpeech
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

data class SpeechUiState(
    val settings: SpeechSettings = SpeechSettings(),
    val builtInModelStatus: PackagedModelStatus? = null,
    val customModels: List<InstalledHubModel> = emptyList(),
    val activeFamily: SpeechFamily = SpeechFamily.Ming3Tts,
    val activeQwenVariant: String? = null,
    val running: Boolean = false,
    val progress: Float? = null,
    val statusText: String = "",
    val activeJob: SpeechJob? = null,
    val clips: List<SpeechClip> = emptyList(),
    val nowPlayingClip: SpeechClip? = null,
    val isPlaying: Boolean = false,
    val positionMs: Int = 0,
    val durationMs: Int = 0,
    val importingRef: Boolean = false,
    val busyModelAction: Boolean = false,
    val modelProgress: Float? = null,
    val modelProgressMessage: String? = null,
    val error: String? = null,
    /** Message ID currently being synthesized/played via Chat read-aloud, if any. */
    val chatReadAloudMessageId: String? = null
)

class SpeechViewModel(
    application: Application,
    private val coordinator: LocalInferenceCoordinator = LocalInferenceCoordinator.shared
) : AndroidViewModel(application) {
    private val prefs = application.getSharedPreferences("omni_speech_settings", Context.MODE_PRIVATE)
    private val hubRepo = InstalledHubModelsRepository.get(application)
    private val builtInRepo = PackagedModelRepository(
        context = application,
        assetName = "ming3_tts.json",
        dirRelativePath = "models/ming3_tts",
        displayName = "Ming-3.0-tts 0.5B"
    )
    private val engine = SpeechEngine(application, hubRepo)

    private val _state = MutableStateFlow(SpeechUiState(settings = loadSavedSettings()))
    val state: StateFlow<SpeechUiState> = _state.asStateFlow()

    private var synthesisJob: Job? = null
    private var modelActionJob: Job? = null

    init {
        viewModelScope.launch {
            hubRepo.models.collect { all ->
                val ttsModels = all.filter { it.type == HubModelType.SpeechTts }
                _state.update { cur ->
                    val validSelection = cur.settings.modelId.isBlank() || ttsModels.any { it.id == cur.settings.modelId }
                    val nextSettings = if (validSelection) cur.settings else cur.settings.copy(modelId = "")
                    cur.copy(
                        settings = nextSettings,
                        customModels = ttsModels,
                        activeFamily = engine.resolveFamily(nextSettings.modelId),
                        activeQwenVariant = engine.resolveQwenVariant(nextSettings.modelId)
                    )
                }
            }
        }
        viewModelScope.launch {
            ModelDownloadManager.state.collect { dl ->
                if (dl.revision > 0) refreshBuiltInStatus()
            }
        }
        viewModelScope.launch { engine.activeClip.collect { clip -> _state.update { it.copy(nowPlayingClip = clip) } } }
        viewModelScope.launch { engine.isPlaying.collect { playing -> _state.update { it.copy(isPlaying = playing) } } }
        viewModelScope.launch { engine.currentPositionMs.collect { pos -> _state.update { it.copy(positionMs = pos) } } }
        viewModelScope.launch { engine.durationMs.collect { dur -> _state.update { it.copy(durationMs = dur) } } }
        viewModelScope.launch {
            engine.playbackError.collect { err ->
                if (!err.isNullOrBlank()) {
                    _state.update { it.copy(error = err) }
                    engine.clearPlaybackError()
                }
            }
        }
        viewModelScope.launch(Dispatchers.IO) {
            val status = runCatching { builtInRepo.status() }.getOrNull()
            val clips = runCatching { engine.preloadClips() }.getOrDefault(emptyList())
            val curModelId = _state.value.settings.modelId
            _state.update {
                it.copy(
                    builtInModelStatus = status,
                    clips = clips,
                    activeFamily = engine.resolveFamily(curModelId),
                    activeQwenVariant = engine.resolveQwenVariant(curModelId)
                )
            }
        }
    }

    fun refreshBuiltInStatus() {
        viewModelScope.launch(Dispatchers.IO) {
            val status = runCatching { builtInRepo.status() }.getOrNull()
            _state.update { it.copy(builtInModelStatus = status) }
        }
    }

    fun missingComponents(modelId: String = _state.value.settings.modelId): List<String> =
        engine.missingComponents(modelId)

    /** Returns true if either the selected model or any installed TTS model can speak immediately. */
    fun hasAnyReadySpeechModel(): Boolean {
        if (engine.missingComponents(_state.value.settings.modelId).isEmpty()) return true
        if (engine.missingComponents("").isEmpty()) return true
        return _state.value.customModels.any { engine.missingComponents(it.id).isEmpty() }
    }

    fun setText(value: String) = updateSettings(persist = false) { it.copy(text = value.take(SpeechSettings.MAX_TEXT_CHARS)) }

    fun appendTag(tag: String) = updateSettings(persist = false) { cur ->
        val sep = if (cur.text.isBlank() || cur.text.endsWith(" ")) "" else " "
        cur.copy(text = (cur.text + sep + tag + " ").take(SpeechSettings.MAX_TEXT_CHARS))
    }

    fun selectModel(modelId: String) {
        val family = engine.resolveFamily(modelId)
        val qwenVariant = engine.resolveQwenVariant(modelId)
        updateSettings { cur ->
            val nextMode = when {
                family == SpeechFamily.Qwen3Tts && qwenVariant == "base" -> SpeechTaskMode.Clone
                family == SpeechFamily.Qwen3Tts && qwenVariant == "voicedesign" -> SpeechTaskMode.Design
                family == SpeechFamily.Qwen3Tts && qwenVariant == "customvoice" -> SpeechTaskMode.Speak
                cur.mode == SpeechTaskMode.Clone && !family.supportsClone -> SpeechTaskMode.Speak
                cur.mode == SpeechTaskMode.Design && !family.supportsDesign -> SpeechTaskMode.Speak
                else -> cur.mode
            }
            val nextVoice = if (cur.voiceId in family.builtInVoices) cur.voiceId else ""
            cur.copy(modelId = modelId, mode = nextMode, voiceId = nextVoice)
        }
        _state.update { it.copy(activeFamily = family, activeQwenVariant = qwenVariant, error = null) }
    }

    fun setMode(mode: SpeechTaskMode) = updateSettings { it.copy(mode = mode) }
    fun setLanguage(lang: String) = updateSettings { it.copy(language = lang) }
    fun setVoiceId(voiceId: String) = updateSettings {
        it.copy(voiceId = voiceId, emotion = "", dialect = "", speed = "", pitch = "")
    }
    fun setInstruct(value: String) = updateSettings { it.copy(instruct = value.take(600)) }
    fun setEmotion(value: String) = updateSettings {
        it.copy(emotion = value, dialect = "", voiceId = "", speed = "", pitch = "")
    }
    fun setDialect(value: String) = updateSettings {
        it.copy(dialect = value, emotion = "", voiceId = "", speed = "", pitch = "")
    }
    fun setSpeed(value: String) = updateSettings {
        it.copy(speed = value, emotion = "", dialect = "", voiceId = "")
    }
    fun setPitch(value: String) = updateSettings {
        it.copy(pitch = value, emotion = "", dialect = "", voiceId = "")
    }
    fun setReferenceText(value: String) = updateSettings { it.copy(referenceText = value.take(800)) }
    fun setSeed(value: Long) = updateSettings { it.copy(seed = value.coerceAtLeast(0L)) }
    fun setGuidanceScale(value: Float) = updateSettings { it.copy(guidanceScale = value.coerceIn(0f, 10f)) }
    fun setUseVulkan(enabled: Boolean) = updateSettings { it.copy(useVulkan = enabled) }
    fun setThreads(threads: Int) = updateSettings { it.copy(threads = threads.coerceIn(2, 8)) }

    fun clearReferenceAudio() {
        val old = _state.value.settings.referenceAudioPath
        updateSettings { it.copy(referenceAudioPath = "", referenceAudioLabel = "", referenceText = "") }
        if (old.isNotBlank()) {
            viewModelScope.launch(Dispatchers.IO) { runCatching { File(old).delete() } }
        }
    }

    fun importReferenceAudio(uri: Uri) {
        if (_state.value.importingRef) return
        _state.update { it.copy(importingRef = true, error = null) }
        viewModelScope.launch {
            runCatching {
                engine.prepareReferenceAudio(uri)
            }.onSuccess { (wavFile, label) ->
                val old = _state.value.settings.referenceAudioPath
                updateSettings { cur ->
                    cur.copy(
                        referenceAudioPath = wavFile.absolutePath,
                        referenceAudioLabel = label,
                        mode = if (_state.value.activeFamily.supportsClone) SpeechTaskMode.Clone else cur.mode
                    )
                }
                if (old.isNotBlank() && old != wavFile.absolutePath) {
                    withContext(Dispatchers.IO) { runCatching { File(old).delete() } }
                }
                _state.update { it.copy(importingRef = false) }
            }.onFailure { err ->
                _state.update { it.copy(importingRef = false, error = err.message ?: "参考音频解码失败") }
            }
        }
    }

    fun startSynthesis() {
        val snapshot = _state.value
        if (snapshot.running) return
        val settings = snapshot.settings
        val modelLabel = currentModelLabel(snapshot)
        launchSynthesis(settings = settings, modelLabel = modelLabel, clearDraft = true, autoPlay = true, chatMsgId = null)
    }

    /**
     * Synthesizes and immediately plays an assistant reply from the Chat workspace using whichever
     * ready local TTS model is available (preferring the active selection, then built-in Ming-3.0-tts).
     */
    fun speakChatMessage(messageId: String, markdownContent: String, onNotReady: () -> Unit = {}) {
        val cur = _state.value
        // Tapping the same message while playing toggles stop.
        if (cur.chatReadAloudMessageId == messageId && (cur.running || cur.isPlaying)) {
            if (cur.running) cancelSynthesis()
            engine.stopPlayback()
            _state.update { it.copy(chatReadAloudMessageId = null) }
            return
        }
        val cleanText = stripMarkdownForSpeech(markdownContent).take(SpeechSettings.MAX_TEXT_CHARS)
        if (cleanText.isBlank()) return

        // Find a ready Speak-capable TTS model (avoid requiring reference audio for chat read-aloud).
        val chosenModelId = pickReadyReadAloudModelId(cur)
        if (chosenModelId == null) {
            onNotReady()
            return
        }
        val chosenFamily = engine.resolveFamily(chosenModelId)
        val modelLabel = if (chosenModelId.isBlank()) {
            "Ming-3.0-tts 0.5B"
        } else {
            cur.customModels.firstOrNull { it.id == chosenModelId }?.name ?: chosenFamily.displayName
        }
        val speechSettings = cur.settings.copy(
            text = cleanText,
            modelId = chosenModelId,
            mode = SpeechTaskMode.Speak
        )
        if (cur.running) cancelSynthesis()
        launchSynthesis(
            settings = speechSettings,
            modelLabel = modelLabel,
            clearDraft = false,
            autoPlay = true,
            chatMsgId = messageId
        )
    }

    private fun pickReadyReadAloudModelId(cur: SpeechUiState): String? {
        fun canSpeakWithoutRef(id: String): Boolean {
            if (engine.missingComponents(id).isNotEmpty()) return false
            val fam = engine.resolveFamily(id)
            if (fam == SpeechFamily.Qwen3Tts && engine.resolveQwenVariant(id) == "base") return false
            return true
        }
        if (canSpeakWithoutRef(cur.settings.modelId)) return cur.settings.modelId
        if (canSpeakWithoutRef("")) return ""
        return cur.customModels.firstOrNull { canSpeakWithoutRef(it.id) }?.id
    }

    private fun launchSynthesis(
        settings: SpeechSettings,
        modelLabel: String,
        clearDraft: Boolean,
        autoPlay: Boolean,
        chatMsgId: String?
    ) {
        val validationError = runCatching { settings.validate() }.exceptionOrNull()
        if (validationError != null) {
            _state.update { it.copy(error = validationError.message) }
            return
        }
        val jobId = "speech-${UUID.randomUUID().toString().take(8)}"
        val job = SpeechJob(
            id = jobId,
            text = settings.text.trim(),
            modelLabel = modelLabel,
            mode = settings.mode,
            state = "running",
            stageDescription = "正在准备本机语音引擎"
        )
        if (clearDraft) {
            updateSettings(persist = false) { it.copy(text = "") }
        }
        _state.update {
            it.copy(
                running = true,
                progress = null,
                statusText = job.stageDescription,
                activeJob = job,
                error = null,
                chatReadAloudMessageId = chatMsgId
            )
        }
        synthesisJob?.cancel()
        synthesisJob = viewModelScope.launch {
            val app = getApplication<Application>()
            val keepAliveTitle = app.getString(R.string.nav_voice)
            InferenceKeepAliveManager.begin(app, keepAliveTitle, job.stageDescription, onCancel = ::cancelSynthesis)
            try {
                val clip = coordinator.withInference("speech:$jobId") {
                    engine.executeSynthesis(settings) { upd ->
                        InferenceKeepAliveManager.update(upd.stage, upd.progress)
                        _state.update { cur ->
                            val updatedLogs = if (!upd.log.isNullOrBlank()) {
                                ((cur.activeJob?.liveLogs ?: emptyList()) + upd.log).takeLast(40)
                            } else cur.activeJob?.liveLogs ?: emptyList()
                            cur.copy(
                                progress = upd.progress ?: cur.progress,
                                statusText = upd.stage,
                                activeJob = cur.activeJob?.copy(
                                    progress = upd.progress ?: cur.activeJob.progress,
                                    stageDescription = upd.stage,
                                    liveLogs = updatedLogs
                                )
                            )
                        }
                    }
                }
                if (clip == null) {
                    _state.update {
                        it.copy(
                            running = false,
                            progress = null,
                            statusText = "",
                            activeJob = null,
                            error = "另一项本地推理正在进行中，请稍后再试",
                            chatReadAloudMessageId = null
                        )
                    }
                    return@launch
                }
                _state.update { cur ->
                    cur.copy(
                        running = false,
                        progress = 1f,
                        statusText = "",
                        activeJob = null,
                        clips = listOf(clip) + cur.clips.filterNot { it.id == clip.id },
                        error = null
                    )
                }
                if (autoPlay) {
                    engine.playClip(clip) {
                        _state.update { cur ->
                            if (cur.chatReadAloudMessageId == chatMsgId) cur.copy(chatReadAloudMessageId = null) else cur
                        }
                    }
                }
            } catch (_: CancellationException) {
                _state.update {
                    it.copy(
                        running = false,
                        progress = null,
                        statusText = "",
                        activeJob = null,
                        chatReadAloudMessageId = null
                    )
                }
            } catch (err: Throwable) {
                _state.update {
                    it.copy(
                        running = false,
                        progress = null,
                        statusText = "",
                        activeJob = null,
                        error = err.message ?: "本机语音合成失败",
                        chatReadAloudMessageId = null
                    )
                }
            } finally {
                InferenceKeepAliveManager.end()
            }
        }
    }

    fun cancelSynthesis() {
        engine.cancelGeneration()
        synthesisJob?.cancel()
    }

    fun playClip(clip: SpeechClip) = engine.togglePlayPause(clip)
    fun seekTo(positionMs: Int) = engine.seekTo(positionMs)
    fun stopPlayback() {
        engine.stopPlayback()
        _state.update { it.copy(chatReadAloudMessageId = null) }
    }

    fun reuseClip(clip: SpeechClip) {
        updateSettings(persist = false) { it.copy(text = clip.text, mode = clip.mode) }
    }

    fun deleteClip(clip: SpeechClip) {
        viewModelScope.launch(Dispatchers.IO) {
            engine.deleteClip(clip)
            _state.update { cur -> cur.copy(clips = cur.clips.filterNot { it.id == clip.id }) }
        }
    }

    fun clearError() = _state.update { it.copy(error = null) }

    // --- Built-in Ming-3.0-tts-0.5B Q8_0 download / verify / delete ---

    fun downloadBuiltInModel() {
        val app = getApplication<Application>()
        ModelDownloadManager.enqueue(
            context = app,
            id = "builtin:ming3_tts",
            title = "Ming-3.0-tts 0.5B (Q8_0)",
            onSuccess = { refreshBuiltInStatus() }
        ) { onProgress ->
            builtInRepo.download { file, done, total ->
                onProgress(file, done, total)
            }
        }
    }

    fun verifyBuiltInModel() {
        if (_state.value.busyModelAction) return
        modelActionJob?.cancel()
        modelActionJob = viewModelScope.launch {
            _state.update { it.copy(busyModelAction = true, modelProgress = 0f, modelProgressMessage = "正在校验 Ming-3.0-tts…", error = null) }
            runCatching {
                builtInRepo.verify { msg ->
                    _state.update { it.copy(modelProgressMessage = msg) }
                }
                builtInRepo.status()
            }.onSuccess { status ->
                _state.update { it.copy(builtInModelStatus = status, busyModelAction = false, modelProgress = null, modelProgressMessage = null) }
            }.onFailure { err ->
                _state.update { it.copy(busyModelAction = false, modelProgress = null, modelProgressMessage = null, error = err.message) }
            }
        }
    }

    fun deleteBuiltInModel() {
        if (_state.value.busyModelAction || _state.value.running) return
        modelActionJob?.cancel()
        modelActionJob = viewModelScope.launch {
            _state.update { it.copy(busyModelAction = true, modelProgressMessage = "正在删除 Ming-3.0-tts…", error = null) }
            runCatching {
                builtInRepo.delete()
                builtInRepo.status()
            }.onSuccess { status ->
                _state.update { it.copy(builtInModelStatus = status, busyModelAction = false, modelProgressMessage = null) }
            }.onFailure { err ->
                _state.update { it.copy(busyModelAction = false, modelProgressMessage = null, error = err.message) }
            }
        }
    }

    private fun currentModelLabel(snapshot: SpeechUiState): String {
        val id = snapshot.settings.modelId
        if (id.isBlank()) return "Ming-3.0-tts 0.5B"
        return snapshot.customModels.firstOrNull { it.id == id }?.name ?: snapshot.activeFamily.displayName
    }

    private fun updateSettings(persist: Boolean = true, transform: (SpeechSettings) -> SpeechSettings) {
        val next = transform(_state.value.settings)
        _state.update { it.copy(settings = next, error = null) }
        if (persist) {
            prefs.edit().putString("settings_json", next.toJson().toString()).apply()
        }
    }

    private fun loadSavedSettings(): SpeechSettings {
        val raw = prefs.getString("settings_json", null) ?: return SpeechSettings()
        return runCatching { SpeechSettings.fromJson(JSONObject(raw)) }.getOrDefault(SpeechSettings())
    }

    override fun onCleared() {
        synthesisJob?.cancel()
        modelActionJob?.cancel()
        engine.close()
        super.onCleared()
    }
}
