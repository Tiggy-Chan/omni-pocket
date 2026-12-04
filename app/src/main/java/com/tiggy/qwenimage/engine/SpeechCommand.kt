package com.tiggy.qwenimage.engine

import com.tiggy.qwenimage.data.SpeechFamily
import com.tiggy.qwenimage.data.SpeechTaskMode
import java.io.File
import java.util.Locale

internal const val MING3_BUILT_IN_MODEL_FILE = "ming-3.0-tts-0.5b-q8_0.gguf"
internal const val MING3_BUILT_IN_MODEL_BYTES = 1_742_280_896L

internal data class AudioCppTtsOptions(
    val family: SpeechFamily,
    val modelPath: File,
    val output: File,
    val text: String,
    val mode: SpeechTaskMode = SpeechTaskMode.Speak,
    val language: String = "auto",
    val voiceId: String = "",
    val instruct: String = "",
    val emotion: String = "",
    val dialect: String = "",
    val speed: String = "",
    val pitch: String = "",
    val referenceAudio: File? = null,
    val referenceText: String = "",
    val seed: Long = 1895L,
    val guidanceScale: Float = 2.0f,
    val threads: Int = 6,
    val useVulkan: Boolean = false,
    /** For Qwen3-TTS: "base", "customvoice", or "voicedesign". */
    val qwenVariant: String? = null
)

/**
 * Lightweight Unicode script heuristic used when language is "auto".
 */
internal fun detectDominantSpeechLanguage(text: String): String {
    var han = 0
    var kana = 0
    var hangul = 0
    var latin = 0
    for (ch in text) {
        val code = ch.code
        when {
            code in 0x3040..0x30FF -> kana++
            code in 0xAC00..0xD7A3 -> hangul++
            code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF -> han++
            ch in 'a'..'z' || ch in 'A'..'Z' -> latin++
        }
    }
    return when {
        kana > 0 && kana * 3 >= han -> "ja"
        hangul > han && hangul * 3 >= latin -> "ko"
        han > 0 && han * 5 >= latin -> "zh"
        else -> "en"
    }
}

/**
 * Strips common Markdown syntax before sending an AI chat reply to local TTS.
 */
internal fun stripMarkdownForSpeech(markdown: String): String {
    var s = markdown
    s = s.replace(Regex("```[\\s\\S]*?```"), " ")
    s = s.replace(Regex("`([^`]*)`"), "$1")
    s = s.replace(Regex("!\\[[^\\]]*]\\([^)]*\\)"), " ")
    s = s.replace(Regex("\\[([^\\]]+)]\\([^)]*\\)"), "$1")
    s = s.replace(Regex("(?m)^#{1,6}\\s+"), "")
    s = s.replace(Regex("(?m)^>\\s*"), "")
    s = s.replace(Regex("(?m)^[-*+]\\s+"), "")
    s = s.replace(Regex("[*_~]{1,3}"), "")
    s = s.replace(Regex("\\s+"), " ")
    return s.trim()
}

/**
 * Builds the exact `audiocpp_cli` argument list executed inside `libyue2_jni.so` for all supported
 * zero-dependency TTS families (`ming3_tts`, `moss_tts_nano`, `moss_tts_local`, `breeze_tts`,
 * `voxcpm2`, `qwen3_tts`, `gradium_phonon`, `pocket_tts`).
 */
internal fun buildAudioCppTtsCommand(options: AudioCppTtsOptions): List<String> {
    val cleanText = options.text.trim()
    require(cleanText.isNotEmpty()) { "请输入要合成的文本" }
    require(options.threads in 2..8) { "线程数必须为 2–8" }
    require(options.seed >= 0L) { "随机种子不能为负数" }
    require(options.guidanceScale.isFinite() && options.guidanceScale in 0f..10f) { "引导强度必须在 0 到 10 之间" }
    require(options.output.extension.equals("wav", ignoreCase = true)) { "输出必须为 .wav 文件" }

    val backend = if (options.useVulkan) "vulkan" else "cpu"
    val refFile = options.referenceAudio?.takeIf { it.isFile }
    val refText = options.referenceText.trim()
    val instruct = options.instruct.trim()
    val voiceId = options.voiceId.trim()
    val emotion = options.emotion.trim()
    val dialect = options.dialect.trim()
    val speed = options.speed.trim()
    val pitch = options.pitch.trim()
    val resolvedLang = if (options.language.isBlank() || options.language.equals("auto", ignoreCase = true)) {
        detectDominantSpeechLanguage(cleanText)
    } else {
        options.language.trim().lowercase(Locale.ROOT)
    }

    fun fmt(v: Float): String = String.format(Locale.US, "%.2f", v).trimEnd('0').trimEnd('.')

    return buildList {
        add("audiocpp-jni")
        when (options.family) {
            SpeechFamily.Ming3Tts -> {
                val effectiveTask = when {
                    options.mode == SpeechTaskMode.Clone -> {
                        require(refFile != null) { "声音克隆模式请先选择参考音频" }
                        "clon"
                    }
                    options.mode == SpeechTaskMode.Design -> {
                        require(instruct.isNotEmpty()) { "声音设计模式请输入音色描述" }
                        "vdes"
                    }
                    else -> "tts"
                }
                addAll(listOf("--task", effectiveTask, "--family", options.family.wire, "--backend", backend))
                addAll(listOf("--model", options.modelPath.absolutePath))
                addAll(listOf("--threads", options.threads.toString()))
                addAll(listOf("--text", cleanText))

                // Ming-3.0-tts prompt builder enforces strictly separate template modes;
                // never mix structured controls (`ip`/`dialect`/`emotion`/`basic`) with raw `instruct`.
                when (effectiveTask) {
                    "vdes" -> {
                        addAll(listOf("--request-option", "template_name=voice_design"))
                        addAll(listOf("--request-option", "instruct=$instruct"))
                        addAll(listOf("--request-option", "language=$resolvedLang"))
                    }
                    "clon" -> {
                        addAll(listOf("--voice-ref", refFile!!.absolutePath))
                        if (refText.isNotEmpty()) {
                            addAll(listOf("--request-option", "reference_text=$refText"))
                        }
                        if (dialect.isNotEmpty()) {
                            addAll(listOf("--request-option", "template_name=dialect"))
                            addAll(listOf("--request-option", "dialect=$dialect"))
                        } else if (emotion.isNotEmpty()) {
                            addAll(listOf("--request-option", "template_name=emotion"))
                            addAll(listOf("--request-option", "emotion=$emotion"))
                            addAll(listOf("--request-option", "language=$resolvedLang"))
                        } else if (speed.isNotEmpty() || pitch.isNotEmpty()) {
                            addAll(listOf("--request-option", "template_name=basic"))
                            if (speed.isNotEmpty()) addAll(listOf("--request-option", "speed=$speed"))
                            if (pitch.isNotEmpty()) addAll(listOf("--request-option", "pitch=$pitch"))
                            addAll(listOf("--request-option", "language=$resolvedLang"))
                        } else {
                            addAll(listOf("--request-option", "template_name=tts"))
                            addAll(listOf("--request-option", "language=$resolvedLang"))
                            if (instruct.isNotEmpty()) {
                                addAll(listOf("--request-option", "instruct=$instruct"))
                            }
                        }
                    }
                    else -> {
                        when {
                            dialect.isNotEmpty() -> {
                                addAll(listOf("--request-option", "template_name=dialect"))
                                addAll(listOf("--request-option", "dialect=$dialect"))
                            }
                            emotion.isNotEmpty() -> {
                                addAll(listOf("--request-option", "template_name=emotion"))
                                addAll(listOf("--request-option", "emotion=$emotion"))
                                addAll(listOf("--request-option", "language=$resolvedLang"))
                            }
                            speed.isNotEmpty() || pitch.isNotEmpty() -> {
                                addAll(listOf("--request-option", "template_name=basic"))
                                if (speed.isNotEmpty()) addAll(listOf("--request-option", "speed=$speed"))
                                if (pitch.isNotEmpty()) addAll(listOf("--request-option", "pitch=$pitch"))
                                addAll(listOf("--request-option", "language=$resolvedLang"))
                            }
                            voiceId.isNotEmpty() -> {
                                addAll(listOf("--request-option", "template_name=ip"))
                                addAll(listOf("--request-option", "voice_id=$voiceId"))
                                addAll(listOf("--request-option", "language=$resolvedLang"))
                            }
                            instruct.isNotEmpty() -> {
                                addAll(listOf("--request-option", "template_name=freeform"))
                                addAll(listOf("--request-option", "instruct=$instruct"))
                                addAll(listOf("--request-option", "language=$resolvedLang"))
                            }
                            resolvedLang == "en" -> {
                                // Ming-3.0-tts zero-speaker English can drift without a built-in IP voice;
                                // default to US_Emma for crisp out-of-the-box English synthesis.
                                addAll(listOf("--request-option", "template_name=ip"))
                                addAll(listOf("--request-option", "voice_id=US_Emma"))
                                addAll(listOf("--request-option", "language=en"))
                            }
                            else -> {
                                addAll(listOf("--request-option", "template_name=tts"))
                                addAll(listOf("--request-option", "language=$resolvedLang"))
                            }
                        }
                    }
                }
                addAll(listOf("--request-option", "guidance_scale=${fmt(options.guidanceScale)}"))
                addAll(listOf("--request-option", "seed=${options.seed}"))
            }

            SpeechFamily.BreezeTts -> {
                val effectiveTask = when {
                    options.mode == SpeechTaskMode.Clone -> {
                        require(refFile != null) { "Breeze TTS 2 克隆模式请先选择参考音频" }
                        require(refText.isNotEmpty()) { "Breeze TTS 2 克隆模式需要填写参考音频对应的文字内容" }
                        "clon"
                    }
                    options.mode == SpeechTaskMode.Design -> "tts"
                    else -> "tts"
                }
                addAll(listOf("--task", effectiveTask, "--family", options.family.wire, "--backend", backend))
                addAll(listOf("--model", options.modelPath.absolutePath))
                addAll(listOf("--threads", options.threads.toString()))
                addAll(listOf("--text", cleanText))
                if (effectiveTask == "clon" && refFile != null) {
                    addAll(listOf("--voice-ref", refFile.absolutePath))
                    addAll(listOf("--request-option", "reference_text=$refText"))
                }
                val effInstruct = instruct.ifEmpty { "Speak clearly and naturally." }
                addAll(listOf("--request-option", "instruct=$effInstruct"))
                addAll(listOf("--request-option", "guidance_scale=${fmt(options.guidanceScale.coerceAtMost(3.0f))}"))
                addAll(listOf("--request-option", "seed=${options.seed}"))
            }

            SpeechFamily.MossTtsNano, SpeechFamily.MossTtsLocal -> {
                val isClone = options.mode == SpeechTaskMode.Clone && refFile != null
                if (options.mode == SpeechTaskMode.Clone) {
                    require(refFile != null) { "声音克隆模式请先选择参考音频" }
                }
                addAll(listOf("--task", if (isClone) "clon" else "tts", "--family", options.family.wire, "--backend", backend))
                addAll(listOf("--model", options.modelPath.absolutePath))
                addAll(listOf("--threads", options.threads.toString()))
                addAll(listOf("--text", cleanText))
                if (isClone) {
                    addAll(listOf("--voice-ref", refFile!!.absolutePath))
                    if (options.family == SpeechFamily.MossTtsNano && refText.isNotEmpty()) {
                        addAll(listOf("--request-option", "reference_text=$refText"))
                    }
                }
                addAll(listOf("--seed", options.seed.toString()))
            }

            SpeechFamily.VoxCpm2 -> {
                if (options.mode == SpeechTaskMode.Clone) {
                    require(refFile != null) { "声音克隆模式请先选择参考音频" }
                }
                addAll(listOf("--task", "tts", "--family", options.family.wire, "--backend", backend))
                addAll(listOf("--model", options.modelPath.absolutePath))
                addAll(listOf("--threads", options.threads.toString()))
                addAll(listOf("--session-option", "voxcpm2.mem_saver=true"))
                val textArg = if (options.mode == SpeechTaskMode.Design && instruct.isNotEmpty()) {
                    "($instruct)$cleanText"
                } else {
                    cleanText
                }
                addAll(listOf("--text", textArg))
                if (options.mode == SpeechTaskMode.Clone && refFile != null) {
                    addAll(listOf("--voice-ref", refFile.absolutePath))
                    if (refText.isNotEmpty()) {
                        addAll(listOf("--reference-text", refText))
                        addAll(listOf("--request-option", "ultimate_clone=true"))
                    }
                }
                addAll(listOf("--guidance-scale", fmt(options.guidanceScale)))
                addAll(listOf("--seed", options.seed.toString()))
            }

            SpeechFamily.Qwen3Tts -> {
                val variant = options.qwenVariant?.lowercase(Locale.ROOT) ?: when {
                    options.modelPath.name.contains("customvoice", ignoreCase = true) -> "customvoice"
                    options.modelPath.name.contains("voicedesign", ignoreCase = true) -> "voicedesign"
                    else -> "base"
                }
                val task = when (variant) {
                    "voicedesign" -> "vdes"
                    "customvoice" -> "tts"
                    else -> {
                        require(refFile != null) { "Qwen3-TTS Base 为克隆专用模型，请先选择一段参考音频（或改用 CustomVoice / VoiceDesign 变体）" }
                        "clon"
                    }
                }
                addAll(listOf("--task", task, "--family", options.family.wire, "--backend", backend))
                addAll(listOf("--model", options.modelPath.absolutePath))
                addAll(listOf("--threads", options.threads.toString()))
                addAll(listOf("--session-option", "qwen3_tts.mem_saver=true"))
                addAll(listOf("--text", cleanText))
                if (options.language.isNotBlank() && !options.language.equals("auto", ignoreCase = true)) {
                    addAll(listOf("--language", options.language.trim()))
                }
                when (variant) {
                    "base" -> {
                        addAll(listOf("--voice-ref", refFile!!.absolutePath))
                        if (refText.isNotEmpty()) {
                            addAll(listOf("--reference-text", refText))
                        } else {
                            addAll(listOf("--request-option", "x_vector_only_mode=true"))
                        }
                    }
                    "customvoice" -> {
                        addAll(listOf("--request-option", "voice_id=${voiceId.ifEmpty { "vivian" }}"))
                        if (instruct.isNotEmpty()) {
                            addAll(listOf("--request-option", "instruct=$instruct"))
                        }
                    }
                    "voicedesign" -> {
                        if (instruct.isNotEmpty()) {
                            addAll(listOf("--request-option", "instruct=$instruct"))
                        }
                    }
                }
                addAll(listOf("--seed", options.seed.toString()))
            }

            SpeechFamily.GradiumPhonon -> {
                val modelArg = if (options.modelPath.isFile && File(options.modelPath.parentFile, "default-voice.safetensors").isFile) {
                    options.modelPath.parentFile!!.absolutePath
                } else {
                    options.modelPath.absolutePath
                }
                addAll(listOf("--task", "tts", "--family", options.family.wire, "--backend", backend))
                addAll(listOf("--model", modelArg))
                addAll(listOf("--threads", options.threads.toString()))
                addAll(listOf("--text", cleanText))
                addAll(listOf("--request-option", "seed=${options.seed}"))
            }

            SpeechFamily.PocketTts -> {
                val isClone = options.mode == SpeechTaskMode.Clone && refFile != null
                if (options.mode == SpeechTaskMode.Clone) {
                    require(refFile != null) { "PocketTTS 克隆模式请先选择参考音频" }
                }
                addAll(listOf("--task", if (isClone) "clon" else "tts", "--family", options.family.wire, "--backend", backend))
                addAll(listOf("--model", options.modelPath.absolutePath))
                addAll(listOf("--threads", options.threads.toString()))
                addAll(listOf("--text", cleanText))
                if (isClone) {
                    addAll(listOf("--voice-ref", refFile!!.absolutePath))
                } else if (voiceId.isNotEmpty()) {
                    addAll(listOf("--voice-id", voiceId))
                }
                addAll(listOf("--request-option", "seed=${options.seed}"))
            }
        }
        addAll(listOf("--out", options.output.absolutePath))
        add("--log")
    }
}

internal enum class SpeechStage { Loading, Reference, Synthesizing, Decoding, Done }

internal data class SpeechProgressEvent(
    val stage: SpeechStage,
    val chunkIndex: Int? = null,
    val chunkCount: Int? = null,
    val seconds: Double? = null
)

/**
 * Parses real `audio.cpp --log` `[TRACE]` / `[TIMING]` lines emitted by TTS families into honest
 * stage updates without fabricating smooth fake progress.
 */
internal class SpeechProgressParser {
    private var pending = ""
    private var totalChunks = 0
    private var currentChunk = 0

    fun feed(chunk: String): List<SpeechProgressEvent> {
        val text = pending + chunk
        val lines = text.split('\n')
        pending = lines.last()
        return lines.dropLast(1).mapNotNull(::parseLine)
    }

    fun finish(): List<SpeechProgressEvent> = parseLine(pending).let { pending = ""; listOfNotNull(it) }

    private fun parseLine(raw: String): SpeechProgressEvent? {
        val line = raw.trim()
        if (line.isEmpty()) return null
        val traceMatch = TRACE.find(line)
        if (traceMatch != null) {
            val key = traceMatch.groupValues[1]
            val value = traceMatch.groupValues[2]
            return when {
                key.endsWith(".text.chunk_count") -> {
                    totalChunks = value.toIntOrNull()?.coerceAtLeast(1) ?: 1
                    currentChunk = 0
                    SpeechProgressEvent(SpeechStage.Synthesizing, chunkIndex = 0, chunkCount = totalChunks)
                }
                key.endsWith(".text.chunk") -> {
                    currentChunk += 1
                    SpeechProgressEvent(
                        SpeechStage.Synthesizing,
                        chunkIndex = currentChunk,
                        chunkCount = totalChunks.coerceAtLeast(currentChunk)
                    )
                }
                key.contains("reference") && key.endsWith(".frames") ->
                    SpeechProgressEvent(SpeechStage.Reference)
                else -> null
            }
        }
        val timingMatch = TIMING.find(line)
        if (timingMatch != null) {
            val key = timingMatch.groupValues[1]
            val value = timingMatch.groupValues[2].toDoubleOrNull() ?: return null
            return when {
                key.contains("reference_encode_ms") || key.contains("speech_encoder.total_ms") ->
                    SpeechProgressEvent(SpeechStage.Synthesizing, seconds = value / 1000.0)
                key.endsWith(".ar.total_ms") || key.endsWith(".generate.prompt_ms") || key.contains("talker") ->
                    SpeechProgressEvent(SpeechStage.Decoding, seconds = value / 1000.0)
                key == "session.wall_ms" || key.contains("speech_decoder.total_ms") || key.contains("audiovae") ->
                    SpeechProgressEvent(SpeechStage.Done, seconds = value / 1000.0)
                else -> null
            }
        }
        return null
    }

    private companion object {
        val TIMING = Regex("""^\[TIMING[^\]]*\]\s+(\S+)\s+(\S+)""")
        val TRACE = Regex("""^\[TRACE[^\]]*\]\s+(\S+)\s+(\S+)""")
    }
}
