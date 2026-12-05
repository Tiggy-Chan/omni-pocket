package com.tiggy.qwenimage.ui

import android.content.Context
import androidx.annotation.StringRes
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import com.tiggy.qwenimage.ChatModelChoice
import com.tiggy.qwenimage.DecisionModelChoice
import com.tiggy.qwenimage.R
import com.tiggy.qwenimage.data.AppDomain
import com.tiggy.qwenimage.data.AppLanguage
import com.tiggy.qwenimage.data.AppLanguageManager
import com.tiggy.qwenimage.data.BenchmarkModality
import com.tiggy.qwenimage.data.CoTMode
import com.tiggy.qwenimage.data.ConversationTimeBucket
import com.tiggy.qwenimage.data.DeviceFitLevel
import com.tiggy.qwenimage.data.DeviceHardwareSnapshot
import com.tiggy.qwenimage.data.EvidenceTier
import com.tiggy.qwenimage.data.HfFileFormat
import com.tiggy.qwenimage.data.HfRepoOption
import com.tiggy.qwenimage.data.HfRepoSummary
import com.tiggy.qwenimage.data.HubCompanionNote
import com.tiggy.qwenimage.data.HubMirrorMode
import com.tiggy.qwenimage.data.HubModelType
import com.tiggy.qwenimage.data.HubProbeResult
import com.tiggy.qwenimage.data.HubSearchCategory
import com.tiggy.qwenimage.data.HubSearchSort
import com.tiggy.qwenimage.data.HubSettings
import com.tiggy.qwenimage.data.HubSplitWarning
import com.tiggy.qwenimage.data.ImageGenerationBackend
import com.tiggy.qwenimage.data.LlmModelStatus
import com.tiggy.qwenimage.data.ModelBenchmarkEntry
import com.tiggy.qwenimage.data.ModelStatus
import com.tiggy.qwenimage.data.MossModelStatus
import com.tiggy.qwenimage.data.PackagedModelStatus
import com.tiggy.qwenimage.data.QuantHintKey
import com.tiggy.qwenimage.data.QuantQualityHint
import com.tiggy.qwenimage.data.ThemeMode
import com.tiggy.qwenimage.data.formatBytesCompact
import com.tiggy.qwenimage.engine.KvCachePrecision

val LocalAppLanguage = staticCompositionLocalOf { AppLanguage.System }
val LocalLocalizedContext = staticCompositionLocalOf<Context> {
    error("LocalLocalizedContext must be provided via ProvideOmniLocalization")
}

@Composable
fun ProvideOmniLocalization(
    language: AppLanguage,
    content: @Composable () -> Unit
) {
    val base = LocalContext.current
    val localized = remember(base, language) {
        AppLanguageManager.localizedContext(base, language)
    }
    CompositionLocalProvider(
        LocalAppLanguage provides language,
        LocalLocalizedContext provides localized,
        content = content
    )
}

@Composable
fun tr(@StringRes id: Int): String = LocalLocalizedContext.current.getString(id)

@Composable
fun tr(@StringRes id: Int, vararg args: Any): String = LocalLocalizedContext.current.getString(id, *args)

@Composable
fun AppLanguage.displayLabel(): String = when (this) {
    AppLanguage.System -> {
        val resolved = AppLanguageManager.effectiveLanguage(AppLanguage.System)
        tr(R.string.lang_follow_system, resolved.nativeName)
    }
    else -> nativeName
}

@Composable
fun AppDomain.localizedTitle(): String = when (this) {
    AppDomain.Conversation -> tr(R.string.nav_chat)
    AppDomain.Decision -> tr(R.string.nav_decision)
    AppDomain.ImageStudio -> tr(R.string.nav_image)
    AppDomain.MusicStudio -> tr(R.string.nav_music)
    AppDomain.VideoStudio -> tr(R.string.nav_video)
    AppDomain.VoiceStudio -> tr(R.string.nav_voice)
    AppDomain.TranscribeStudio -> tr(R.string.nav_transcribe)
    AppDomain.OcrStudio -> tr(R.string.nav_ocr)
}

@Composable
fun AppDomain.localizedDescription(): String = when (this) {
    AppDomain.Conversation -> tr(R.string.mode_desc_chat)
    AppDomain.Decision -> tr(R.string.mode_desc_decision)
    AppDomain.ImageStudio -> tr(R.string.mode_desc_image)
    AppDomain.MusicStudio -> tr(R.string.mode_desc_music)
    AppDomain.VideoStudio -> tr(R.string.mode_desc_video)
    AppDomain.VoiceStudio -> tr(R.string.mode_desc_voice)
    AppDomain.TranscribeStudio -> tr(R.string.mode_desc_transcribe)
    AppDomain.OcrStudio -> tr(R.string.mode_desc_ocr)
}

@Composable
fun ConversationTimeBucket.localizedLabel(): String = when (this) {
    ConversationTimeBucket.Pinned -> tr(R.string.sidebar_bucket_pinned)
    ConversationTimeBucket.Today -> tr(R.string.sidebar_bucket_today)
    ConversationTimeBucket.Yesterday -> tr(R.string.sidebar_bucket_yesterday)
    ConversationTimeBucket.Last7Days -> tr(R.string.sidebar_bucket_last7)
    ConversationTimeBucket.Older -> tr(R.string.sidebar_bucket_older)
}

@Composable
fun ThemeMode.localizedLabel(): String = when (this) {
    ThemeMode.System -> tr(R.string.theme_system)
    ThemeMode.Light -> tr(R.string.theme_light)
    ThemeMode.Dark -> tr(R.string.theme_dark)
}

@Composable
fun KvCachePrecision.localizedDetail(): String = when (this) {
    KvCachePrecision.Fp16 -> tr(R.string.kv_fp16_detail)
    KvCachePrecision.Q8_0 -> tr(R.string.kv_q8_detail)
    KvCachePrecision.Q4_0 -> tr(R.string.kv_q4_detail)
}

@Composable
fun CoTMode.localizedLabel(): String = when (this) {
    CoTMode.Melody -> tr(R.string.cot_melody)
    CoTMode.Full -> tr(R.string.cot_full)
    CoTMode.Off -> tr(R.string.cot_off)
}

@Composable
fun HubMirrorMode.localizedLabel(): String = when (this) {
    HubMirrorMode.Official -> "Hugging Face"
    HubMirrorMode.HfMirror -> tr(R.string.mirror_hf_mirror)
    HubMirrorMode.Custom -> tr(R.string.common_custom)
}

@Composable
fun HubSettings.localizedDisplayName(): String = when (mode) {
    HubMirrorMode.Official -> "Hugging Face"
    HubMirrorMode.HfMirror -> "HF-Mirror"
    HubMirrorMode.Custom -> customBaseUrl.removePrefix("https://").removePrefix("http://").trimEnd('/')
        .ifBlank { tr(R.string.common_custom) }
}

@Composable
fun HubSearchCategory.localizedLabel(): String = when (this) {
    HubSearchCategory.GgufChat -> tr(R.string.models_cat_gguf)
    HubSearchCategory.MnnChat -> tr(R.string.models_cat_mnn)
    HubSearchCategory.DecisionGguf -> tr(R.string.models_cat_decision)
    HubSearchCategory.SdImage -> tr(R.string.nav_image)
    HubSearchCategory.VideoWan -> tr(R.string.nav_video)
    HubSearchCategory.MusicAudio -> tr(R.string.nav_music)
    HubSearchCategory.SpeechTts -> tr(R.string.models_cat_speech)
    HubSearchCategory.SpeechAsr -> tr(R.string.models_cat_asr)
    HubSearchCategory.SpeechS2S -> tr(R.string.models_cat_s2s)
    HubSearchCategory.DocumentOcr -> tr(R.string.models_cat_ocr)
    HubSearchCategory.Embedding -> tr(R.string.models_cat_embedding)
}

@Composable
fun HubSearchCategory.localizedHint(): String = when (this) {
    HubSearchCategory.GgufChat -> tr(R.string.models_hint_gguf)
    HubSearchCategory.MnnChat -> tr(R.string.models_hint_mnn)
    HubSearchCategory.DecisionGguf -> tr(R.string.models_hint_decision)
    HubSearchCategory.SdImage -> tr(R.string.models_hint_image)
    HubSearchCategory.VideoWan -> tr(R.string.models_hint_video)
    HubSearchCategory.MusicAudio -> tr(R.string.models_hint_music)
    HubSearchCategory.SpeechTts -> tr(R.string.models_hint_speech)
    HubSearchCategory.SpeechAsr -> tr(R.string.models_hint_asr)
    HubSearchCategory.SpeechS2S -> tr(R.string.models_hint_s2s)
    HubSearchCategory.DocumentOcr -> tr(R.string.models_hint_ocr)
    HubSearchCategory.Embedding -> tr(R.string.models_hint_embedding)
}

@Composable
fun HubSearchCategory.localizedEmptyMessage(): String = when (this) {
    HubSearchCategory.GgufChat -> tr(R.string.hub_empty_gguf)
    HubSearchCategory.MnnChat -> tr(R.string.hub_empty_mnn)
    HubSearchCategory.DecisionGguf -> tr(R.string.hub_empty_decision)
    HubSearchCategory.SdImage -> tr(R.string.hub_empty_image)
    HubSearchCategory.VideoWan -> tr(R.string.hub_empty_video)
    HubSearchCategory.MusicAudio -> tr(R.string.hub_empty_music)
    HubSearchCategory.SpeechTts -> tr(R.string.hub_empty_speech)
    HubSearchCategory.SpeechAsr -> tr(R.string.hub_empty_asr)
    HubSearchCategory.SpeechS2S -> tr(R.string.hub_empty_s2s)
    HubSearchCategory.DocumentOcr -> tr(R.string.hub_empty_ocr)
    HubSearchCategory.Embedding -> tr(R.string.hub_empty_embedding)
}

@Composable
fun HubModelType.localizedLabel(): String = when (this) {
    HubModelType.GgufChat -> tr(R.string.models_cat_gguf)
    HubModelType.MnnChat -> tr(R.string.models_cat_mnn)
    HubModelType.DecisionGguf -> tr(R.string.models_cat_decision)
    HubModelType.SdImage -> tr(R.string.nav_image)
    HubModelType.VideoWan -> tr(R.string.nav_video)
    HubModelType.MusicAudio -> tr(R.string.nav_music)
    HubModelType.SpeechTts -> tr(R.string.models_cat_speech)
    HubModelType.SpeechAsr -> tr(R.string.models_cat_asr)
    HubModelType.SpeechS2S -> tr(R.string.models_cat_s2s)
    HubModelType.DocumentOcr -> tr(R.string.models_cat_ocr)
    HubModelType.ImageUpscaler -> tr(R.string.models_cat_upscaler)
    HubModelType.ImageMatting -> tr(R.string.models_cat_matting)
    HubModelType.Embedding -> tr(R.string.models_cat_embedding)
}

@Composable
fun BenchmarkModality.localizedLabel(): String = when (this) {
    BenchmarkModality.Chat -> tr(R.string.nav_chat)
    BenchmarkModality.Decision -> tr(R.string.nav_decision)
    BenchmarkModality.Image -> tr(R.string.nav_image)
    BenchmarkModality.Music -> tr(R.string.nav_music)
    BenchmarkModality.Video -> tr(R.string.nav_video)
    BenchmarkModality.Speech -> tr(R.string.nav_voice)
    BenchmarkModality.Transcribe -> tr(R.string.nav_transcribe)
}

@Composable
fun EvidenceTier.localizedLabel(): String = when (this) {
    EvidenceTier.PublicLeaderboard -> tr(R.string.evidence_leaderboard)
    EvidenceTier.OfficialReport -> tr(R.string.evidence_official)
    EvidenceTier.EdgeReference -> tr(R.string.evidence_edge)
}

@Composable
fun DeviceFitLevel.localizedLabel(): String = when (this) {
    DeviceFitLevel.Smooth -> tr(R.string.fit_smooth)
    DeviceFitLevel.Usable -> tr(R.string.fit_usable)
    DeviceFitLevel.Tight -> tr(R.string.fit_tight)
    DeviceFitLevel.LikelyOom -> tr(R.string.fit_oom)
}

@Composable
fun DeviceHardwareSnapshot.localizedSummary(): String {
    val accel = buildList {
        if (hasVulkan) add("Vulkan")
        if (hasOpenCl) add("OpenCL")
    }.ifEmpty { listOf("CPU") }.joinToString(" / ")
    val ramGb = kotlin.math.round(totalRamGb).toInt().coerceAtLeast(1)
    return tr(R.string.hardware_summary_fmt, ramGb, cpuCores, accel)
}

@Composable
fun QuantQualityHint.localizedNote(): String = when (key) {
    QuantHintKey.Lossless -> tr(R.string.quant_note_lossless)
    QuantHintKey.Q8 -> tr(R.string.quant_note_q8)
    QuantHintKey.Q6 -> tr(R.string.quant_note_q6)
    QuantHintKey.Q5High -> tr(R.string.quant_note_q5_high)
    QuantHintKey.Q5 -> tr(R.string.quant_note_q5)
    QuantHintKey.Q4SweetSpot -> tr(R.string.quant_note_q4_sweet)
    QuantHintKey.Q4Compact -> tr(R.string.quant_note_q4_compact)
    QuantHintKey.Q4Fast -> tr(R.string.quant_note_q4_fast)
    QuantHintKey.Q3Balanced -> tr(R.string.quant_note_q3_balanced)
    QuantHintKey.Q3Compact -> tr(R.string.quant_note_q3_compact)
    QuantHintKey.Q2Fallback -> tr(R.string.quant_note_q2_fallback)
}

@Composable
fun HfRepoOption.localizedLabel(): String =
    if (format == HfFileFormat.MnnBundle) tr(R.string.hub_mnn_bundle_fmt, repo.substringAfter('/'))
    else label

@Composable
fun HubSearchSort.localizedLabel(): String = when (this) {
    HubSearchSort.Downloads -> tr(R.string.hub_sort_downloads)
    HubSearchSort.Likes -> tr(R.string.hub_sort_likes)
    HubSearchSort.LastModified -> tr(R.string.hub_sort_recent)
}

@Composable
fun HfRepoOption.localizedCompanionSummary(): String? = when (companionNoteKey) {
    HubCompanionNote.ZImageShared -> tr(R.string.hub_comp_zimage)
    HubCompanionNote.Flux2Shared -> tr(R.string.hub_comp_flux2)
    HubCompanionNote.Flux2Klein9BShared -> tr(R.string.hub_comp_flux2_9b)
    HubCompanionNote.Flux3KleinShared -> tr(R.string.hub_comp_flux3_klein)
    HubCompanionNote.ErnieImageShared -> tr(R.string.hub_comp_ernie_image)
    HubCompanionNote.WanShared -> tr(R.string.hub_comp_wan, companionNoteArg.orEmpty())
    HubCompanionNote.MiniMaxH3PiShared -> tr(R.string.hub_comp_minimax_h3)
    HubCompanionNote.Yue2Sidecars -> tr(R.string.hub_comp_yue2, companionNoteArg.orEmpty())
    HubCompanionNote.SelfContainedAudioGguf -> tr(R.string.hub_comp_audio_single)
    HubCompanionNote.PhononDefaultVoice -> tr(R.string.hub_comp_phonon_voice, companionNoteArg ?: "default-voice.safetensors")
    HubCompanionNote.DecisionBlockBidir -> tr(R.string.hub_comp_dec_bidir)
    HubCompanionNote.DecisionCausal -> tr(R.string.hub_comp_dec_causal)
    null -> companionSummary
}

@Composable
fun HfRepoOption.localizedSplitWarning(): String? = when (splitWarningKey) {
    HubSplitWarning.SplitGguf -> tr(R.string.hub_split_gguf)
    HubSplitWarning.WanMoE14B -> tr(R.string.hub_wan_moe14b)
    HubSplitWarning.MiniMaxH3Unpruned -> tr(R.string.hub_minimax_h3_unpruned)
    null -> splitWarning
}

@Composable
fun HfRepoSummary.localizedSummary(): String {
    val resId = when (summaryKey) {
        "curated_qwen35_4b" -> R.string.curated_qwen35_4b
        "curated_qwen35_9b" -> R.string.curated_qwen35_9b
        "curated_gemma4_e4b" -> R.string.curated_gemma4_e4b
        "curated_gemma4_e2b" -> R.string.curated_gemma4_e2b
        "curated_qwen3_06b" -> R.string.curated_qwen3_06b
        "curated_minicpm5_1b" -> R.string.curated_minicpm5_1b
        "curated_qwen3_17b" -> R.string.curated_qwen3_17b
        "curated_qwen3_4b" -> R.string.curated_qwen3_4b
        "curated_qwen25_3b" -> R.string.curated_qwen25_3b
        "curated_gemma3_4b" -> R.string.curated_gemma3_4b
        "curated_gemma3_1b" -> R.string.curated_gemma3_1b
        "curated_dsr1_15b" -> R.string.curated_dsr1_15b
        "curated_llama32_3b" -> R.string.curated_llama32_3b
        "curated_mnn_qwen35_4b" -> R.string.curated_mnn_qwen35_4b
        "curated_mnn_qwen35_2b" -> R.string.curated_mnn_qwen35_2b
        "curated_mnn_qwen35_08b" -> R.string.curated_mnn_qwen35_08b
        "curated_mnn_minicpm5_1b" -> R.string.curated_mnn_minicpm5_1b
        "curated_mnn_qwen3_17b" -> R.string.curated_mnn_qwen3_17b
        "curated_mnn_qwen3_4b" -> R.string.curated_mnn_qwen3_4b
        "curated_mnn_dsr1_15b" -> R.string.curated_mnn_dsr1_15b
        "curated_mnn_qwen25_3b" -> R.string.curated_mnn_qwen25_3b
        "curated_onejev_08b" -> R.string.curated_onejev_08b
        "curated_onejev_4b" -> R.string.curated_onejev_4b
        "curated_onejev_9b" -> R.string.curated_onejev_9b
        "curated_elephant_1" -> R.string.curated_elephant_1
        "curated_elephant_mirror" -> R.string.curated_elephant_mirror
        "curated_flux3_klein" -> R.string.curated_flux3_klein
        "curated_ernie_image" -> R.string.curated_ernie_image
        "curated_zimage" -> R.string.curated_zimage
        "curated_flux2" -> R.string.curated_flux2
        "curated_flux2_9b" -> R.string.curated_flux2_9b
        "curated_sdxl_turbo" -> R.string.curated_sdxl_turbo
        "curated_sd_turbo" -> R.string.curated_sd_turbo
        "curated_dreamshaper" -> R.string.curated_dreamshaper
        "curated_sd15" -> R.string.curated_sd15
        "curated_wan22_turbo" -> R.string.curated_wan22_turbo
        "curated_minimax_h3_unsloth" -> R.string.curated_minimax_h3_unsloth
        "curated_minimax_h3_abiray" -> R.string.curated_minimax_h3_abiray
        "curated_wan22_qs" -> R.string.curated_wan22_qs
        "curated_wan22_unsloth" -> R.string.curated_wan22_unsloth
        "curated_wan21_13b" -> R.string.curated_wan21_13b
        "curated_wan21_offgrid" -> R.string.curated_wan21_offgrid
        "curated_audiocpp" -> R.string.curated_audiocpp
        "curated_yue2" -> R.string.curated_yue2
        "curated_ming3_tts" -> R.string.curated_ming3_tts
        "curated_audiocpp_tts" -> R.string.curated_audiocpp_tts
        "curated_phonon_31m" -> R.string.curated_phonon_31m
        "curated_bge_small_zh" -> R.string.curated_bge_small_zh
        "curated_qwen3_emb_06b" -> R.string.curated_qwen3_emb_06b
        else -> null
    }
    return if (resId != null) tr(resId) else summary
}

@Composable
fun ModelBenchmarkEntry.localizedStrengths(): String {
    val resId = when (id) {
        "qwen3.5-9b" -> R.string.bench_str_qwen35_9b
        "gemma-4-e4b" -> R.string.bench_str_gemma4_e4b
        "qwen3-4b" -> R.string.bench_str_qwen3_4b
        "qwen3.5-4b" -> R.string.bench_str_qwen35_4b
        "gemma-4-e2b" -> R.string.bench_str_gemma4_e2b
        "deepseek-r1-distill-qwen-1.5b" -> R.string.bench_str_dsr1_15b
        "qwen3.5-2b" -> R.string.bench_str_qwen35_2b
        "phi-4-mini" -> R.string.bench_str_phi4_mini
        "qwen3-1.7b" -> R.string.bench_str_qwen3_17b
        "gemma-3-4b" -> R.string.bench_str_gemma3_4b
        "qwen2.5-3b" -> R.string.bench_str_qwen25_3b
        "llama-3.2-3b" -> R.string.bench_str_llama32_3b
        "qwen3.5-0.8b" -> R.string.bench_str_qwen35_08b
        "qwen3-0.6b" -> R.string.bench_str_qwen3_06b
        "gemma-3-1b" -> R.string.bench_str_gemma3_1b
        "elephant-1-9b" -> R.string.bench_str_elephant1
        "onejev-1.6-4b" -> R.string.bench_str_onejev4b
        "onejev-1.6-0.8b" -> R.string.bench_str_onejev08b
        "qwen-image-2.1" -> R.string.bench_str_qwen_img
        "flux3-image-klein" -> R.string.bench_str_flux3_klein
        "ernie-image-turbo" -> R.string.bench_str_ernie_image
        "z-image-turbo" -> R.string.bench_str_zimage
        "flux2-klein-9b" -> R.string.bench_str_flux2_9b
        "flux2-klein-4b" -> R.string.bench_str_flux2
        "moss-image" -> R.string.bench_str_moss
        "sdxl-turbo" -> R.string.bench_str_sdxl_turbo
        "sd-turbo-15" -> R.string.bench_str_sd15
        "ace-step-1.5" -> R.string.bench_str_acestep
        "yue2-3b" -> R.string.bench_str_yue2
        "heartmula-3b" -> R.string.bench_str_heartmula
        "stable-audio-3-small" -> R.string.bench_str_stable_audio
        "minimax-h3-pih3" -> R.string.bench_str_minimax_h3
        "wan2.2-ti2v-5b" -> R.string.bench_str_wan22
        "wan2.1-t2v-1.3b" -> R.string.bench_str_wan21
        "ming-3.0-tts-0.5b" -> R.string.bench_str_ming3_tts
        "breeze-tts-2" -> R.string.bench_str_breeze_tts2
        "gradium-phonon-31m" -> R.string.bench_str_phonon31m
        "moss-tts-nano-100m" -> R.string.bench_str_moss_nano
        "voxcpm2" -> R.string.bench_str_voxcpm2
        "qwen3-tts-12hz" -> R.string.bench_str_qwen3_tts
        else -> null
    }
    return if (resId != null) tr(resId) else strengths
}

@Composable
fun LlmModelStatus.localizedStatus(): String = when {
    ready -> tr(R.string.models_verified_size, formatBytesCompact(spec.totalBytes))
    present == spec.artifacts.size -> "${tr(R.string.status_needs_verify)} · ${formatBytesCompact(spec.totalBytes)}"
    present > 0 -> "${tr(R.string.status_files_progress, present, spec.artifacts.size)} · ${formatBytesCompact(spec.totalBytes)}"
    else -> "${tr(R.string.common_not_downloaded)} · ${formatBytesCompact(spec.totalBytes)}"
}

@Composable
fun MossModelStatus.localizedStatus(): String = when {
    ready -> tr(R.string.status_ready_local)
    total > 0 && present > 0 -> tr(R.string.status_files_need_verify, present, total)
    else -> tr(R.string.status_moss_prompt)
}

@Composable
fun ModelStatus.localizedStatus(): String = when {
    ready -> tr(R.string.status_ready_local)
    total > 0 && present > 0 -> tr(R.string.status_files_need_verify, present, total)
    else -> tr(R.string.status_qwen_prompt)
}

@Composable
fun PackagedModelStatus.localizedStatus(): String {
    val stateText = when {
        verified -> tr(R.string.models_verified_size, formatBytesCompact(totalBytes))
        ready -> "${tr(R.string.status_complete_verify_hint)} · ${formatBytesCompact(totalBytes)}"
        present > 0 -> "${tr(R.string.status_files_progress, present, total)} · ${formatBytesCompact(totalBytes)}"
        else -> "${tr(R.string.common_not_downloaded)} · ${formatBytesCompact(totalBytes)}"
    }
    return stateText
}

@Composable
fun ChatModelChoice.localizedDetail(): String = when {
    ready -> tr(R.string.status_ready_backend_size, backend.label, formatBytesCompact(totalBytes))
    !builtIn -> tr(R.string.status_missing_file)
    else -> "${tr(R.string.common_not_downloaded)} · ${formatBytesCompact(totalBytes)}"
}

@Composable
fun DecisionModelChoice.localizedDetail(): String {
    val sizeStr = formatBytesCompact(totalBytes)
    val tag = if (builtIn) "GGUF" else "llama.cpp"
    return when {
        ready -> tr(R.string.status_ready_backend_size, tag, sizeStr)
        !builtIn -> tr(R.string.status_missing_file)
        else -> "${tr(R.string.common_not_downloaded)} · $sizeStr"
    }
}

@Composable
fun ImageGenerationBackend.localizedDisplayName(): String = when (this) {
    ImageGenerationBackend.QwenLocal -> tr(R.string.image_backend_qwen_local)
    ImageGenerationBackend.MossLocal -> tr(R.string.image_backend_moss_local)
    ImageGenerationBackend.CustomSd -> tr(R.string.image_backend_custom_sd_local)
}

@Composable
fun HubProbeResult.localizedMessage(): String = when {
    reachable -> tr(R.string.hub_probe_ok_fmt, latencyMs)
    httpCode != null -> tr(R.string.hub_probe_http_fmt, httpCode)
    else -> tr(R.string.hub_probe_fail_fmt, errorDetail ?: message)
}
