package com.tiggy.qwenimage.engine

import com.tiggy.qwenimage.data.AsrFamily
import com.tiggy.qwenimage.data.AsrLanguage
import com.tiggy.qwenimage.data.AsrSegment
import com.tiggy.qwenimage.data.SpeechComputeBackend
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

internal data class AudioCppAsrOptions(
    val modelFile: File,
    val audioFile: File,
    val textOutFile: File,
    val segmentsOutFile: File? = null,
    val turnsOutFile: File? = null,
    val family: AsrFamily,
    val language: AsrLanguage = AsrLanguage.Auto,
    val backend: SpeechComputeBackend = SpeechComputeBackend.Auto,
    val threads: Int = 6,
    val enableItn: Boolean = true,
    val chunkSeconds: Int = 30
)

internal data class AudioCppS2sOptions(
    val modelFile: File,
    val audioFile: File,
    val replyWavFile: File,
    val replyTextFile: File,
    val family: AsrFamily,
    val backend: SpeechComputeBackend = SpeechComputeBackend.Auto,
    val threads: Int = 6,
    val voiceId: String = ""
)

internal fun resolveEffectiveAsrBackend(
    requested: SpeechComputeBackend,
    family: AsrFamily
): SpeechComputeBackend = when (requested) {
    SpeechComputeBackend.Vulkan -> SpeechComputeBackend.Vulkan
    SpeechComputeBackend.Cpu -> SpeechComputeBackend.Cpu
    SpeechComputeBackend.Auto -> when (family) {
        // SenseVoice, Parakeet-TDT, and LFM3-Audio are validated on ARM CPU NEON/dotprod;
        // LFM3-Audio upstream only validates CPU/CUDA/Metal (Adreno Vulkan can abort on custom conv ops).
        AsrFamily.SenseVoice, AsrFamily.ParakeetTdt, AsrFamily.Lfm3Audio -> SpeechComputeBackend.Cpu
        // Larger AR/LLM-backed ASR & Ming-3.0-Audio benefit from Vulkan GPU offload with CPU fallback.
        AsrFamily.Qwen3Asr, AsrFamily.MossTranscribeDiarize, AsrFamily.NemotronAsr,
        AsrFamily.FunAsrNano, AsrFamily.Ming3Audio -> SpeechComputeBackend.Vulkan
    }
}

internal fun buildAudioCppAsrCommand(options: AudioCppAsrOptions): List<String> {
    require(options.threads in 2..8) { "线程数必须在 2–8 之间" }
    require(options.chunkSeconds in 10..60) { "分段时长必须在 10–60 秒之间" }
    val effBackend = resolveEffectiveAsrBackend(options.backend, options.family)
    val backendArg = if (effBackend == SpeechComputeBackend.Vulkan) "vulkan" else "cpu"

    return buildList {
        add("audiocpp-jni")
        add("--task"); add("asr")
        add("--family"); add(options.family.wire)
        add("--model"); add(options.modelFile.absolutePath)
        add("--backend"); add(backendArg)
        add("--threads"); add(options.threads.toString())
        add("--audio"); add(options.audioFile.absolutePath)
        add("--text-out"); add(options.textOutFile.absolutePath)
        add("--log")

        when (options.family) {
            AsrFamily.SenseVoice -> {
                // Use fixed chunking so SenseVoice never requires external silero_vad asset files on Android.
                add("--request-option"); add("audio_chunk_mode=fixed")
                add("--request-option"); add("audio_chunk_duration_sec=${options.chunkSeconds}")
                add("--request-option"); add("enable_itn=${if (options.enableItn) "true" else "false"}")
                add("--request-option"); add("keep_tags=false")
                add("--request-option"); add("language=${options.language.code}")
            }
            AsrFamily.Qwen3Asr -> {
                add("--text"); add("")
                add("--audio-chunk-mode"); add("fixed")
                add("--audio-chunk-seconds"); add(options.chunkSeconds.toString())
                if (options.language != AsrLanguage.Auto) {
                    val qwenLang = when (options.language) {
                        AsrLanguage.Chinese -> "Chinese"
                        AsrLanguage.English -> "English"
                        AsrLanguage.Cantonese -> "Cantonese"
                        AsrLanguage.Japanese -> "Japanese"
                        AsrLanguage.Korean -> "Korean"
                        AsrLanguage.German -> "German"
                        AsrLanguage.French -> "French"
                        AsrLanguage.Spanish -> "Spanish"
                        AsrLanguage.Auto -> ""
                    }
                    if (qwenLang.isNotEmpty()) {
                        add("--language"); add(qwenLang)
                    }
                }
            }
            AsrFamily.MossTranscribeDiarize -> {
                options.segmentsOutFile?.let {
                    add("--segments-out"); add(it.absolutePath)
                }
                options.turnsOutFile?.let {
                    add("--turns-out"); add(it.absolutePath)
                }
            }
            AsrFamily.FunAsrNano -> {
                if (options.language != AsrLanguage.Auto) {
                    add("--language"); add(options.language.code)
                }
            }
            AsrFamily.NemotronAsr -> {
                if (options.language != AsrLanguage.Auto) {
                    add("--language"); add(options.language.code)
                }
            }
            AsrFamily.ParakeetTdt -> {
                // Parakeet TDT auto-detects European languages without language flag.
            }
            AsrFamily.Lfm3Audio -> {
                add("--language"); add(options.language.code)
            }
            AsrFamily.Ming3Audio -> {
                // Default Ming 3.0 Audio ASR prompt auto-detects language and transcribes.
            }
        }
    }
}

internal fun buildAudioCppS2sCommand(options: AudioCppS2sOptions): List<String> {
    require(options.family == AsrFamily.Lfm3Audio || options.family == AsrFamily.Ming3Audio) {
        "当前模型不支持端到端语音对话（S2S）：${options.family.displayName}"
    }
    require(options.threads in 2..8) { "线程数必须在 2–8 之间" }
    val effBackend = resolveEffectiveAsrBackend(options.backend, options.family)
    val backendArg = if (effBackend == SpeechComputeBackend.Vulkan) "vulkan" else "cpu"

    return buildList {
        add("audiocpp-jni")
        add("--task"); add("s2s")
        add("--family"); add(options.family.wire)
        add("--model"); add(options.modelFile.absolutePath)
        add("--backend"); add(backendArg)
        add("--threads"); add(options.threads.toString())
        add("--audio"); add(options.audioFile.absolutePath)
        add("--out"); add(options.replyWavFile.absolutePath)
        add("--text-out"); add(options.replyTextFile.absolutePath)
        if (options.voiceId.isNotBlank()) {
            if (options.family == AsrFamily.Ming3Audio) {
                add("--request-option"); add("voice_id=${options.voiceId}")
            } else {
                add("--voice-id"); add(options.voiceId)
            }
        }
        add("--log")
    }
}

private val SENSEVOICE_META_TAG_REGEX = Regex("""<\|[^|>]{1,32}\|>""")

/** Cleans model-specific inline tags (e.g., SenseVoice `<|zh|><|NEUTRAL|>` or Ming language prefix). */
internal fun cleanAsrTranscript(raw: String, family: AsrFamily): String {
    var text = raw.replace("\r\n", "\n").trim()
    if (text.isEmpty()) return ""
    if (family == AsrFamily.SenseVoice) {
        text = SENSEVOICE_META_TAG_REGEX.replace(text, "").trim()
    }
    if (family == AsrFamily.Ming3Audio) {
        // Ming-3.0-Audio returns "<lang>\t<transcript>" by default.
        val tabIdx = text.indexOf('\t')
        if (tabIdx in 1..16) {
            text = text.substring(tabIdx + 1).trim()
        }
    }
    return text.replace(Regex("[ \t]{2,}"), " ").trim()
}

/** Parses `segments.json` / `turns.json` emitted by MOSS-Transcribe-Diarize or aligner pipelines. */
internal fun parseAsrSegmentsJson(jsonText: String): List<AsrSegment> {
    val trimmed = jsonText.trim()
    if (trimmed.isEmpty()) return emptyList()
    val arr = runCatching {
        when {
            trimmed.startsWith("[") -> JSONArray(trimmed)
            trimmed.startsWith("{") -> {
                val obj = JSONObject(trimmed)
                obj.optJSONArray("turns") ?: obj.optJSONArray("segments") ?: JSONArray()
            }
            else -> JSONArray()
        }
    }.getOrNull() ?: return emptyList()

    val out = mutableListOf<AsrSegment>()
    for (i in 0 until arr.length()) {
        val obj = arr.optJSONObject(i) ?: continue
        val text = obj.optString("text").trim()
        if (text.isEmpty()) continue
        val start = obj.optDouble("start", obj.optDouble("start_sec", obj.optDouble("startSec", 0.0)))
            .takeIf { it.isFinite() }?.toFloat() ?: 0f
        val end = obj.optDouble("end", obj.optDouble("end_sec", obj.optDouble("endSec", start.toDouble())))
            .takeIf { it.isFinite() }?.toFloat() ?: start
        val speaker = obj.optString("speaker")
            .ifBlank { obj.optString("speaker_id") }
            .ifBlank { obj.optString("spk") }
            .takeIf { it.isNotBlank() }
        out += AsrSegment(
            startSec = start.coerceAtLeast(0f),
            endSec = end.coerceAtLeast(start),
            text = text,
            speaker = speaker
        )
    }
    return out
}

internal class AsrProgressParser {
    private var lastProgress = 0.05f
    private var lastStage = "正在加载转写模型…"

    fun feed(line: String): Pair<Float, String>? {
        val lower = line.lowercase()
        val next = when {
            lower.contains("loading model") || lower.contains("load_model") -> 0.18f to "正在加载语音识别模型…"
            lower.contains("encode") || lower.contains("mel") || lower.contains("feature") -> 0.45f to "正在提取声学特征…"
            lower.contains("diariz") -> 0.72f to "正在区分说话人…"
            lower.contains("decode") || lower.contains("transcrib") || lower.contains("generating") -> 0.78f to "正在解码文字…"
            lower.contains("wrote") || lower.contains("saved") || lower.contains("completed") -> 0.95f to "正在整理转写结果…"
            else -> null
        } ?: return null
        if (next.first >= lastProgress || next.second != lastStage) {
            lastProgress = maxOf(lastProgress, next.first)
            lastStage = next.second
            return lastProgress to lastStage
        }
        return null
    }
}
