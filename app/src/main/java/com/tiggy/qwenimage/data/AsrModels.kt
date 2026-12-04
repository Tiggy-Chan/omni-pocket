package com.tiggy.qwenimage.data

import org.json.JSONArray
import org.json.JSONObject
import java.util.Locale

enum class SpeechComputeBackend(val wire: String) {
    Auto("auto"),
    Vulkan("vulkan"),
    Cpu("cpu");

    companion object {
        fun fromWire(value: String?): SpeechComputeBackend =
            entries.firstOrNull { it.wire.equals(value?.trim(), ignoreCase = true) } ?: Auto
    }
}

enum class AsrFamily(
    val wire: String,
    val displayName: String,
    val supportsDiarization: Boolean = false,
    val supportsLanguageHint: Boolean = true,
    val supportsItn: Boolean = false
) {
    SenseVoice("sense_asr", "SenseVoice-Small", supportsDiarization = false, supportsLanguageHint = true, supportsItn = true),
    Qwen3Asr("qwen3_asr", "Qwen3-ASR", supportsDiarization = false, supportsLanguageHint = true),
    MossTranscribeDiarize("moss_transcribe_diarize", "MOSS-Transcribe-Diarize", supportsDiarization = true, supportsLanguageHint = false),
    ParakeetTdt("parakeet_tdt", "Parakeet-TDT", supportsDiarization = false, supportsLanguageHint = false),
    NemotronAsr("nemotron_asr", "Nemotron 3.5 ASR", supportsDiarization = false, supportsLanguageHint = true),
    FunAsrNano("fun_asr_nano", "Fun-ASR-Nano", supportsDiarization = false, supportsLanguageHint = true),
    Lfm3Audio("lfm3_audio", "LFM3-Audio 2B", supportsDiarization = false, supportsLanguageHint = true),
    Ming3Audio("ming3_audio", "Ming-3.0-Audio", supportsDiarization = false, supportsLanguageHint = false);

    companion object {
        fun fromWire(value: String?): AsrFamily? =
            entries.firstOrNull { it.wire.equals(value?.trim(), ignoreCase = true) }

        fun detectFromName(rawName: String): AsrFamily? {
            val lower = rawName.lowercase(Locale.ROOT)
            return when {
                lower.contains("sensevoice") || lower.contains("sense_asr") || lower.contains("sense-asr") -> SenseVoice
                lower.contains("qwen3-asr") || lower.contains("qwen3_asr") || lower.contains("qwencleo") -> Qwen3Asr
                lower.contains("moss-transcribe") || lower.contains("moss_transcribe") -> MossTranscribeDiarize
                lower.contains("parakeet") || lower.contains("orukeet") -> ParakeetTdt
                lower.contains("nemotron") && (lower.contains("asr") || lower.contains("transcribe")) -> NemotronAsr
                lower.contains("fun-asr") || lower.contains("fun_asr") -> FunAsrNano
                lower.contains("lfm3-audio") || lower.contains("lfm3_audio") -> Lfm3Audio
                lower.contains("ming-3.0-audio") || lower.contains("ming3_audio") || lower.contains("ming3-audio") -> Ming3Audio
                else -> null
            }
        }
    }
}

enum class AsrLanguage(val code: String, val labelZh: String, val labelEn: String) {
    Auto("auto", "自动检测", "Auto"),
    Chinese("zh", "中文", "Chinese"),
    English("en", "英文", "English"),
    Cantonese("yue", "粤语", "Cantonese"),
    Japanese("ja", "日语", "Japanese"),
    Korean("ko", "韩语", "Korean"),
    German("de", "德语", "German"),
    French("fr", "法语", "French"),
    Spanish("es", "西班牙语", "Spanish");

    companion object {
        fun fromCode(code: String?): AsrLanguage =
            entries.firstOrNull { it.code.equals(code, ignoreCase = true) } ?: Auto
    }
}

data class AsrSettings(
    val selectedModelId: String = BUILTIN_SENSEVOICE_ID,
    val language: AsrLanguage = AsrLanguage.Auto,
    val backend: SpeechComputeBackend = SpeechComputeBackend.Auto,
    val threads: Int = 6,
    val enableItn: Boolean = true,
    val chunkSeconds: Int = 30
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("selectedModelId", selectedModelId)
        put("language", language.code)
        put("backend", backend.wire)
        put("threads", threads)
        put("enableItn", enableItn)
        put("chunkSeconds", chunkSeconds)
    }

    companion object {
        const val BUILTIN_SENSEVOICE_ID = "builtin:sensevoice_asr"
        const val BUILTIN_LFM3_AUDIO_ID = "builtin:lfm3_audio"

        fun fromJson(o: JSONObject?): AsrSettings {
            if (o == null) return AsrSettings()
            return AsrSettings(
                selectedModelId = o.optString("selectedModelId", BUILTIN_SENSEVOICE_ID).ifBlank { BUILTIN_SENSEVOICE_ID },
                language = AsrLanguage.fromCode(o.optString("language", "auto")),
                backend = SpeechComputeBackend.fromWire(o.optString("backend", "auto")),
                threads = o.optInt("threads", 6).coerceIn(2, 8),
                enableItn = o.optBoolean("enableItn", true),
                chunkSeconds = o.optInt("chunkSeconds", 30).coerceIn(10, 60)
            )
        }
    }
}

data class AsrSegment(
    val startSec: Float,
    val endSec: Float,
    val text: String,
    val speaker: String? = null
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("startSec", startSec.toDouble())
        put("endSec", endSec.toDouble())
        put("text", text)
        if (!speaker.isNullOrBlank()) put("speaker", speaker)
    }

    companion object {
        fun fromJson(o: JSONObject): AsrSegment = AsrSegment(
            startSec = o.optDouble("startSec", 0.0).toFloat(),
            endSec = o.optDouble("endSec", 0.0).toFloat(),
            text = o.optString("text"),
            speaker = o.optString("speaker").takeIf { it.isNotBlank() }
        )
    }
}

data class AsrRecord(
    val id: String,
    val title: String,
    val audioPath: String,
    val durationSec: Float,
    val modelId: String,
    val modelName: String,
    val family: AsrFamily,
    val language: String,
    val text: String,
    val segments: List<AsrSegment> = emptyList(),
    val elapsedSec: Float = 0f,
    val createdAtMs: Long = System.currentTimeMillis()
) {
    fun toSrt(): String {
        val segs = if (segments.isNotEmpty()) {
            segments
        } else {
            val end = durationSec.coerceAtLeast(1f)
            listOf(AsrSegment(0f, end, text))
        }
        return buildString {
            segs.forEachIndexed { idx, seg ->
                append(idx + 1).append('\n')
                append(formatSrtTime(seg.startSec)).append(" --> ").append(formatSrtTime(seg.endSec)).append('\n')
                if (!seg.speaker.isNullOrBlank()) append("[").append(seg.speaker).append("] ")
                append(seg.text.trim()).append("\n\n")
            }
        }.trimEnd() + "\n"
    }

    fun toMarkdown(): String = buildString {
        append("# ").append(title.ifBlank { "语音转写记录" }).append("\n\n")
        append("- 模型：").append(modelName).append('\n')
        if (durationSec > 0f) {
            append("- 时长：").append(String.format(Locale.US, "%.1fs", durationSec)).append('\n')
        }
        if (elapsedSec > 0f) {
            append("- 耗时：").append(String.format(Locale.US, "%.1fs", elapsedSec)).append('\n')
        }
        append("\n## 转写全文\n\n")
        if (segments.isNotEmpty()) {
            segments.forEach { seg ->
                val ts = formatClock(seg.startSec)
                if (!seg.speaker.isNullOrBlank()) {
                    append("**[").append(ts).append(" ").append(seg.speaker).append("]** ")
                } else {
                    append("`").append(ts).append("` ")
                }
                append(seg.text.trim()).append("\n\n")
            }
        } else {
            append(text.trim()).append('\n')
        }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("audioPath", audioPath)
        put("durationSec", durationSec.toDouble())
        put("modelId", modelId)
        put("modelName", modelName)
        put("family", family.wire)
        put("language", language)
        put("text", text)
        put("elapsedSec", elapsedSec.toDouble())
        put("createdAtMs", createdAtMs)
        put("segments", JSONArray().apply { segments.forEach { put(it.toJson()) } })
    }

    companion object {
        fun fromJson(o: JSONObject): AsrRecord? {
            val id = o.optString("id").takeIf { it.isNotBlank() } ?: return null
            val segArr = o.optJSONArray("segments")
            val segments = buildList {
                if (segArr != null) {
                    for (i in 0 until segArr.length()) {
                        segArr.optJSONObject(i)?.let { add(AsrSegment.fromJson(it)) }
                    }
                }
            }
            return AsrRecord(
                id = id,
                title = o.optString("title", "录音转写"),
                audioPath = o.optString("audioPath"),
                durationSec = o.optDouble("durationSec", 0.0).toFloat(),
                modelId = o.optString("modelId", AsrSettings.BUILTIN_SENSEVOICE_ID),
                modelName = o.optString("modelName", "SenseVoice-Small"),
                family = AsrFamily.fromWire(o.optString("family")) ?: AsrFamily.SenseVoice,
                language = o.optString("language", "auto"),
                text = o.optString("text"),
                segments = segments,
                elapsedSec = o.optDouble("elapsedSec", 0.0).toFloat(),
                createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis())
            )
        }

        private fun formatSrtTime(sec: Float): String {
            val totalMs = (sec.coerceAtLeast(0f) * 1000f).toLong()
            val h = totalMs / 3_600_000
            val m = (totalMs % 3_600_000) / 60_000
            val s = (totalMs % 60_000) / 1_000
            val ms = totalMs % 1_000
            return String.format(Locale.US, "%02d:%02d:%02d,%03d", h, m, s, ms)
        }

        private fun formatClock(sec: Float): String {
            val total = sec.coerceAtLeast(0f).toInt()
            val m = total / 60
            val s = total % 60
            return String.format(Locale.US, "%02d:%02d", m, s)
        }
    }
}

data class AsrJob(
    val id: String,
    val label: String,
    val progress: Float,
    val stage: String,
    val startedAtMs: Long = System.currentTimeMillis()
)
