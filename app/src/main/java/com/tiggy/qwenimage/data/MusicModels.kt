package com.tiggy.qwenimage.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.util.UUID

enum class AppDomain(val title: String, val subtitle: String) {
    Conversation("对话", "Qwen3.5 本机"),
    Decision("决策", "Elephant-1 本机"),
    ImageStudio("图像", "Qwen / MOSS 本机"),
    MusicStudio("音乐", "YuE2 本机"),
    VideoStudio("视频", "Wan2.2 本机"),
    VoiceStudio("语音", "Ming-3.0 本机"),
    TranscribeStudio("转写", "SenseVoice / Qwen3-ASR 本机"),
    OcrStudio("扫描", "PaddleOCR-VL 本机")
}

enum class MusicStudioTab(val label: String) {
    Compose("创作"),
    Playlist("曲库"),
    Score("乐谱")
}

enum class CoTMode(val tag: String, val label: String, val description: String) {
    Melody("melody", "旋律", "先规划旋律"),
    Full("full", "旋律与和声", "规划旋律及和弦"),
    Off("off", "直接生成", "跳过符号规划")
}

data class MusicSettings(
    val title: String = "",
    val style: String = "",
    val lyrics: String = "",
    val bpm: Int = 112,
    val cotMode: CoTMode = CoTMode.Melody,
    val seed: Long = 42L,
    val targetDurationSec: Int = 30,
    val odeSteps: Int = 8,
    val guidanceScale: Float = 1.0f,
    val useVulkan: Boolean = false,
    val threads: Int = 6,
    /** Empty selects built-in YuE2-3B; otherwise a Hub MusicAudio model ID (YuE2 / ACE-Step / HeartMuLa / Stable Audio 3). */
    val modelId: String = ""
) {
    fun validate() {
        require(style.isNotBlank()) { "请输入音乐风格描述 (Style)" }
        require(bpm in 50..220) { "BPM 范围应在 50 至 220 之间" }
        require(odeSteps in 4..32) { "ODE 步数必须在 4 至 32 之间" }
        require(targetDurationSec in 10..240) { "时长必须在 10 至 240 秒之间" }
        require(threads in 2..8) { "线程数必须在 2 至 8 之间" }
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("title", title)
        put("style", style)
        put("lyrics", lyrics)
        put("bpm", bpm)
        put("cotMode", cotMode.name)
        put("seed", seed)
        put("targetDurationSec", targetDurationSec)
        put("odeSteps", odeSteps)
        put("guidanceScale", guidanceScale.toDouble())
        put("useVulkan", useVulkan)
        put("threads", threads)
        put("modelId", modelId)
    }

    companion object {
        fun fromJson(o: JSONObject): MusicSettings = MusicSettings(
            title = o.optString("title", ""),
            style = o.optString("style", ""),
            lyrics = o.optString("lyrics", ""),
            bpm = o.optInt("bpm", 112).coerceIn(50, 220),
            cotMode = runCatching { CoTMode.valueOf(o.optString("cotMode")) }.getOrDefault(CoTMode.Melody),
            seed = o.optLong("seed", 42L),
            targetDurationSec = o.optInt("targetDurationSec", 30).coerceIn(10, 240),
            odeSteps = o.optInt("odeSteps", 8).coerceIn(4, 32),
            guidanceScale = o.optDouble("guidanceScale", 1.0).toFloat(),
            useVulkan = o.optBoolean("useVulkan", false),
            threads = o.optInt("threads", 6).coerceIn(2, 8),
            modelId = o.optString("modelId", "")
        )
    }
}

data class MusicTrack(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val style: String,
    val lyrics: String,
    val cotMode: CoTMode,
    val abcScore: String? = null,
    val audioPath: String,
    val durationSec: Float,
    val sampleRate: Int = 0,
    val bpm: Int = 112,
    val createdAt: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("style", style)
        put("lyrics", lyrics)
        put("cotMode", cotMode.name)
        put("abcScore", abcScore ?: "")
        put("audioPath", audioPath)
        put("durationSec", durationSec.toDouble())
        put("sampleRate", sampleRate)
        put("bpm", bpm)
        put("createdAt", createdAt)
    }

    companion object {
        fun fromJson(o: JSONObject): MusicTrack = MusicTrack(
            id = o.optString("id", UUID.randomUUID().toString()),
            title = o.optString("title", "未命名曲目"),
            style = o.optString("style", ""),
            lyrics = o.optString("lyrics", ""),
            cotMode = runCatching { CoTMode.valueOf(o.optString("cotMode")) }.getOrDefault(CoTMode.Melody),
            abcScore = o.optString("abcScore").takeIf { it.isNotBlank() },
            audioPath = o.optString("audioPath", ""),
            durationSec = o.optDouble("durationSec", 0.0).toFloat(),
            sampleRate = o.optInt("sampleRate", 0),
            bpm = o.optInt("bpm", 112),
            createdAt = o.optLong("createdAt", System.currentTimeMillis())
        )
    }
}

data class MusicJob(
    val id: String = UUID.randomUUID().toString(),
    val title: String,
    val settings: MusicSettings,
    val state: String = "queued", // queued, planning, generating, synthesizing, decoding, completed, failed
    val progress: Float = 0f,
    val stageDescription: String = "等待就绪",
    val liveLogs: List<String> = emptyList(),
    val abcScore: String? = null,
    val resultAudioPath: String? = null,
    val error: String? = null,
    val createdAt: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("settings", settings.toJson())
        put("state", state)
        put("progress", progress.toDouble())
        put("stageDescription", stageDescription)
        put("liveLogs", JSONArray(liveLogs))
        put("abcScore", abcScore ?: "")
        put("resultAudioPath", resultAudioPath ?: "")
        put("error", error ?: "")
        put("createdAt", createdAt)
    }

    companion object {
        fun fromJson(o: JSONObject): MusicJob = MusicJob(
            id = o.optString("id", UUID.randomUUID().toString()),
            title = o.optString("title", "未命名任务"),
            settings = MusicSettings.fromJson(o.optJSONObject("settings") ?: JSONObject()),
            state = o.optString("state", "queued"),
            progress = o.optDouble("progress", 0.0).toFloat(),
            stageDescription = o.optString("stageDescription", ""),
            liveLogs = runCatching {
                val arr = o.optJSONArray("liveLogs") ?: JSONArray()
                (0 until arr.length()).map { arr.getString(it) }
            }.getOrDefault(emptyList()),
            abcScore = o.optString("abcScore").takeIf { it.isNotBlank() },
            resultAudioPath = o.optString("resultAudioPath").takeIf { it.isNotBlank() },
            error = o.optString("error").takeIf { it.isNotBlank() },
            createdAt = o.optLong("createdAt", System.currentTimeMillis())
        )
    }
}
