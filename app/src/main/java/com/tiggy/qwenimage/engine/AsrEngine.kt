package com.tiggy.qwenimage.engine

import android.content.Context
import android.media.MediaMetadataRetriever
import com.tiggy.qwenimage.data.AsrFamily
import com.tiggy.qwenimage.data.AsrRecord
import com.tiggy.qwenimage.data.AsrSettings
import com.tiggy.qwenimage.data.SpeechComputeBackend
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import java.io.File
import java.util.Locale
import java.util.UUID

data class NativeS2sTurnResult(
    val replyText: String,
    val replyWavFile: File,
    val durationSec: Float,
    val elapsedSec: Float
)

/**
 * On-device ASR (Speech-to-Text + Diarization) and Native Speech-to-Speech (LFM3-Audio / Ming-3.0-Audio)
 * engine backed by the unified 16KB-aligned `libyue2_jni.so` (audio.cpp) inside the isolated `:engine` process.
 */
class AsrEngine(private val context: Context) {
    private val workerClient = InferenceWorkerClient(context)
    private val runMutex = Mutex()
    private val rootDir: File get() = File(context.filesDir, "omni_asr").apply { mkdirs() }
    private val historyFile: File get() = File(rootDir, "history.json")
    private val workDir: File get() = File(context.cacheDir, "omni_asr_work").apply { mkdirs() }

    fun loadHistory(): List<AsrRecord> {
        if (!historyFile.isFile) return emptyList()
        return runCatching {
            val arr = JSONArray(historyFile.readText())
            buildList {
                for (i in 0 until arr.length()) {
                    arr.optJSONObject(i)?.let(AsrRecord::fromJson)?.let(::add)
                }
            }
        }.getOrDefault(emptyList())
    }

    fun saveHistory(records: List<AsrRecord>) {
        runCatching {
            rootDir.mkdirs()
            val arr = JSONArray().apply { records.take(60).forEach { put(it.toJson()) } }
            val tmp = File(rootDir, "history.json.tmp")
            tmp.writeText(arr.toString())
            if (historyFile.exists()) historyFile.delete()
            tmp.renameTo(historyFile)
        }
    }

    fun deleteRecord(record: AsrRecord) {
        runCatching {
            val f = File(record.audioPath)
            if (f.isFile && f.absolutePath.startsWith(rootDir.absolutePath)) {
                f.delete()
            }
        }
    }

    fun newRecordingFile(): File = File(rootDir, "rec_${System.currentTimeMillis()}.wav")

    fun cancelActive() {
        workerClient.cancel()
    }

    suspend fun transcribe(
        audioFile: File,
        title: String,
        modelFile: File,
        modelId: String,
        modelName: String,
        family: AsrFamily,
        settings: AsrSettings,
        onUpdate: (EngineUpdate) -> Unit
    ): AsrRecord = runMutex.withLock {
        withContext(Dispatchers.IO) {
            check(modelFile.isFile && modelFile.length() > 1_000_000L) {
                "转写模型权重缺失或不完整：${modelFile.name}"
            }
            check(audioFile.isFile && audioFile.length() > 100L) {
                "音频文件不存在或为空"
            }

            if (family == AsrFamily.Lfm3Audio) {
                ensureLfm3SpecStaged(modelFile)
            }

            val effBackend = resolveEffectiveAsrBackend(settings.backend, family)
            val modelBytes = modelFile.length()
            val guard = MemoryGuardrails.checkBeforeRun(
                context = context,
                requiredTotalRamBytes = (modelBytes * 1.6).toLong() + 1_200_000_000L,
                requiredAvailRamBytes = (modelBytes * 1.25).toLong() + 512L * 1024L * 1024L,
                taskLabel = "语音转写 (${family.displayName})"
            )
            if (guard.blocked) {
                throw IllegalStateException(guard.message ?: "可用内存不足以运行 ${family.displayName}")
            }

            val runId = UUID.randomUUID().toString().take(8)
            val runTmp = File(workDir, "asr_$runId").apply { mkdirs() }
            val textOut = File(runTmp, "transcript.txt")
            val segmentsOut = if (family == AsrFamily.MossTranscribeDiarize) File(runTmp, "segments.json") else null
            val turnsOut = if (family == AsrFamily.MossTranscribeDiarize) File(runTmp, "turns.json") else null

            val args = buildAudioCppAsrCommand(
                AudioCppAsrOptions(
                    modelFile = modelFile,
                    audioFile = audioFile,
                    textOutFile = textOut,
                    segmentsOutFile = segmentsOut,
                    turnsOutFile = turnsOut,
                    family = family,
                    language = settings.language,
                    backend = effBackend,
                    threads = settings.threads,
                    enableItn = settings.enableItn,
                    chunkSeconds = settings.chunkSeconds
                )
            )
            val parser = AsrProgressParser()
            val tailLock = Any()
            var outputTail = ""
            val startedMs = System.currentTimeMillis()
            val effectiveWorkDir = (modelFile.parentFile ?: runTmp).absolutePath
            onUpdate(EngineUpdate(0.08f, "正在加载 ${family.displayName}…", "启动离线转写引擎"))

            val exitCode = runCatching {
                workerClient.run(
                    jobId = "asr-$runId",
                    engine = InferenceWorkerProtocol.ENGINE_YUE2,
                    args = args,
                    workDir = effectiveWorkDir
                ) { chunk ->
                    synchronized(tailLock) {
                        outputTail = (outputTail + chunk).takeLast(4_000)
                        chunk.lineSequence().forEach { line ->
                            parser.feed(line)?.let { (p, s) -> onUpdate(EngineUpdate(p, s, line)) }
                        }
                    }
                }
            }.getOrElse { err ->
                if (err is kotlinx.coroutines.CancellationException) {
                    runTmp.deleteRecursively()
                    throw err
                }
                if (effBackend == SpeechComputeBackend.Vulkan && settings.backend == SpeechComputeBackend.Auto) {
                    -1
                } else {
                    runTmp.deleteRecursively()
                    throw err
                }
            }

            // If Vulkan failed on an incompatible mobile Adreno/Mali driver, auto-fallback to CPU cleanly.
            val finalExit = if (exitCode != 0 && effBackend == SpeechComputeBackend.Vulkan && settings.backend == SpeechComputeBackend.Auto) {
                onUpdate(EngineUpdate(0.15f, "Vulkan 回退至 CPU 继续转写…", "切换 CPU 后端重试"))
                val cpuArgs = buildAudioCppAsrCommand(
                    AudioCppAsrOptions(
                        modelFile = modelFile,
                        audioFile = audioFile,
                        textOutFile = textOut,
                        segmentsOutFile = segmentsOut,
                        turnsOutFile = turnsOut,
                        family = family,
                        language = settings.language,
                        backend = SpeechComputeBackend.Cpu,
                        threads = settings.threads,
                        enableItn = settings.enableItn,
                        chunkSeconds = settings.chunkSeconds
                    )
                )
                workerClient.run(
                    jobId = "asr-$runId-cpu",
                    engine = InferenceWorkerProtocol.ENGINE_YUE2,
                    args = cpuArgs,
                    workDir = effectiveWorkDir
                ) { chunk ->
                    synchronized(tailLock) {
                        outputTail = (outputTail + chunk).takeLast(4_000)
                        chunk.lineSequence().forEach { line ->
                            parser.feed(line)?.let { (p, s) -> onUpdate(EngineUpdate(p, s, line)) }
                        }
                    }
                }
            } else exitCode

            val elapsedSec = ((System.currentTimeMillis() - startedMs) / 1000f).coerceAtLeast(0.1f)
            if (finalExit != 0) {
                val diag = outputTail.lines().filter { it.isNotBlank() }.takeLast(8).joinToString("\n")
                    .ifBlank { "退出码 $finalExit" }
                runTmp.deleteRecursively()
                throw IllegalStateException("语音转写失败：$diag")
            }

            val rawText = if (textOut.isFile) textOut.readText() else ""
            val cleaned = cleanAsrTranscript(rawText, family)
            val segments = buildList {
                if (turnsOut != null && turnsOut.isFile) {
                    addAll(parseAsrSegmentsJson(turnsOut.readText()))
                }
                if (isEmpty() && segmentsOut != null && segmentsOut.isFile) {
                    addAll(parseAsrSegmentsJson(segmentsOut.readText()))
                }
            }
            val finalText = cleaned.ifBlank {
                segments.joinToString("\n") { seg ->
                    if (!seg.speaker.isNullOrBlank()) "[${seg.speaker}] ${seg.text}" else seg.text
                }.trim()
            }
            val durationSec = probeDurationSec(audioFile)
            runTmp.deleteRecursively()

            onUpdate(
                EngineUpdate(
                    progress = 1f,
                    stage = "转写完成",
                    log = "时长 ${String.format(Locale.US, "%.1f", durationSec)}s · 用时 ${String.format(Locale.US, "%.1f", elapsedSec)}s"
                )
            )

            AsrRecord(
                id = UUID.randomUUID().toString(),
                title = title.ifBlank { audioFile.nameWithoutExtension },
                audioPath = audioFile.absolutePath,
                durationSec = durationSec,
                modelId = modelId,
                modelName = modelName,
                family = family,
                language = settings.language.code,
                text = finalText.ifBlank { "（未检测到有效语音内容）" },
                segments = segments,
                elapsedSec = elapsedSec,
                createdAtMs = System.currentTimeMillis()
            )
        }
    }

    /** Runs native end-to-end Speech-to-Speech (audio-in -> reply audio + text) via audio.cpp. */
    suspend fun runNativeS2sTurn(
        inputWav: File,
        modelFile: File,
        family: AsrFamily,
        backend: SpeechComputeBackend = SpeechComputeBackend.Auto,
        threads: Int = 6,
        voiceId: String = "",
        onUpdate: (EngineUpdate) -> Unit
    ): NativeS2sTurnResult = runMutex.withLock {
        withContext(Dispatchers.IO) {
            check(modelFile.isFile && modelFile.length() > 1_000_000L) {
                "端到端语音通话模型未就绪：${modelFile.name}"
            }
            if (family == AsrFamily.Lfm3Audio) {
                ensureLfm3SpecStaged(modelFile)
            }
            val effBackend = resolveEffectiveAsrBackend(backend, family)
            val runId = UUID.randomUUID().toString().take(8)
            val outWav = File(rootDir, "s2s_reply_$runId.wav")
            val outTxt = File(workDir, "s2s_reply_$runId.txt")
            val args = buildAudioCppS2sCommand(
                AudioCppS2sOptions(
                    modelFile = modelFile,
                    audioFile = inputWav,
                    replyWavFile = outWav,
                    replyTextFile = outTxt,
                    family = family,
                    backend = effBackend,
                    threads = threads,
                    voiceId = voiceId
                )
            )
            val startedMs = System.currentTimeMillis()
            val tailLock = Any()
            var outputTail = ""
            val effectiveWorkDir = (modelFile.parentFile ?: workDir).absolutePath
            onUpdate(EngineUpdate(0.15f, "正在理解并生成语音回复…", "运行 ${family.displayName} S2S"))

            var exitCode = runCatching {
                workerClient.run(
                    jobId = "s2s-$runId",
                    engine = InferenceWorkerProtocol.ENGINE_YUE2,
                    args = args,
                    workDir = effectiveWorkDir
                ) { chunk ->
                    synchronized(tailLock) { outputTail = (outputTail + chunk).takeLast(4_000) }
                }
            }.getOrElse { err ->
                if (err is kotlinx.coroutines.CancellationException) throw err
                if (effBackend == SpeechComputeBackend.Vulkan && backend == SpeechComputeBackend.Auto) -1
                else throw err
            }
            if (exitCode != 0 && effBackend == SpeechComputeBackend.Vulkan && backend == SpeechComputeBackend.Auto) {
                onUpdate(EngineUpdate(0.25f, "切换 CPU 继续生成回复…", "Vulkan 回退 CPU"))
                val cpuArgs = buildAudioCppS2sCommand(
                    AudioCppS2sOptions(
                        modelFile = modelFile,
                        audioFile = inputWav,
                        replyWavFile = outWav,
                        replyTextFile = outTxt,
                        family = family,
                        backend = SpeechComputeBackend.Cpu,
                        threads = threads,
                        voiceId = voiceId
                    )
                )
                exitCode = workerClient.run(
                    jobId = "s2s-$runId-cpu",
                    engine = InferenceWorkerProtocol.ENGINE_YUE2,
                    args = cpuArgs,
                    workDir = effectiveWorkDir
                ) { chunk ->
                    synchronized(tailLock) { outputTail = (outputTail + chunk).takeLast(4_000) }
                }
            }

            val elapsedSec = ((System.currentTimeMillis() - startedMs) / 1000f).coerceAtLeast(0.1f)
            if (exitCode != 0 || !outWav.isFile || outWav.length() < 100L) {
                val diag = outputTail.lines().filter { it.isNotBlank() }.takeLast(8).joinToString("\n")
                    .ifBlank { "退出码 $exitCode" }
                outTxt.delete()
                throw IllegalStateException("端到端语音回复失败：$diag")
            }
            val replyText = if (outTxt.isFile) outTxt.readText().trim() else ""
            outTxt.delete()
            val durationSec = probeDurationSec(outWav)
            onUpdate(EngineUpdate(1f, "回复完成", "耗时 ${String.format(Locale.US, "%.1f", elapsedSec)}s"))
            NativeS2sTurnResult(
                replyText = replyText,
                replyWavFile = outWav,
                durationSec = durationSec,
                elapsedSec = elapsedSec
            )
        }
    }

    /**
     * LiquidAI published LFM3-Audio GGUFs do not embed audio.cpp's `lfm3_audio.json` model spec,
     * so we stage our bundled 10 KB spec under `<modelDir>/model_specs/lfm3_audio.json` and
     * `<modelDir>/lfm3_audio.json` so `load_resource_bundle_for_family` always resolves it offline.
     */
    private fun ensureLfm3SpecStaged(modelFile: File) {
        val parent = modelFile.parentFile ?: return
        runCatching {
            val specBytes = context.assets.open("audio_specs/lfm3_audio.json").use { it.readBytes() }
            val candidates = listOf(
                File(File(parent, "model_specs").apply { mkdirs() }, "lfm3_audio.json"),
                File(parent, "lfm3_audio.json")
            )
            for (dest in candidates) {
                if (!dest.isFile || dest.length() != specBytes.size.toLong()) {
                    dest.writeBytes(specBytes)
                }
            }
        }
    }

    private fun probeDurationSec(audioFile: File): Float {
        return runCatching {
            val mmr = MediaMetadataRetriever()
            try {
                mmr.setDataSource(audioFile.absolutePath)
                (mmr.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toFloatOrNull() ?: 0f) / 1000f
            } finally {
                runCatching { mmr.release() }
            }
        }.getOrDefault(0f)
    }
}
