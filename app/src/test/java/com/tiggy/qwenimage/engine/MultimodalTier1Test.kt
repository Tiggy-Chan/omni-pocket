package com.tiggy.qwenimage.engine

import com.tiggy.qwenimage.data.AsrFamily
import com.tiggy.qwenimage.data.AsrLanguage
import com.tiggy.qwenimage.data.AsrRecord
import com.tiggy.qwenimage.data.AsrSegment
import com.tiggy.qwenimage.data.AsrSettings
import com.tiggy.qwenimage.data.BenchmarkModality
import com.tiggy.qwenimage.data.GgufHeaderParser
import com.tiggy.qwenimage.data.HubModelType
import com.tiggy.qwenimage.data.HubSearchCategory
import com.tiggy.qwenimage.data.HuggingFaceHubClient
import com.tiggy.qwenimage.data.LiveBoardSource
import com.tiggy.qwenimage.data.LiveImageTrack
import com.tiggy.qwenimage.data.LiveLeaderboardClient
import com.tiggy.qwenimage.data.LiveSpeechTrack
import com.tiggy.qwenimage.data.OcrModelFlavor
import com.tiggy.qwenimage.data.OcrPromptBuilder
import com.tiggy.qwenimage.data.OcrTaskMode
import com.tiggy.qwenimage.data.PackagedModelManifest
import com.tiggy.qwenimage.data.SpeechComputeBackend
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class MultimodalTier1Test {

    @Test
    fun buildAsrCommandsMatchAudioCppContract() {
        val model = File("/tmp/sensevoice-small-q8-audiocpp-v1.gguf")
        val audio = File("/tmp/input.wav")
        val txtOut = File("/tmp/out.txt")

        val senseArgs = buildAudioCppAsrCommand(
            AudioCppAsrOptions(
                modelFile = model,
                audioFile = audio,
                textOutFile = txtOut,
                family = AsrFamily.SenseVoice,
                language = AsrLanguage.Chinese,
                backend = SpeechComputeBackend.Auto,
                threads = 6,
                enableItn = true,
                chunkSeconds = 30
            )
        )
        assertTrue(senseArgs.contains("sense_asr"))
        assertTrue(senseArgs.contains("cpu")) // SenseVoice Auto defaults to CPU
        assertTrue(senseArgs.contains("audio_chunk_mode=fixed"))
        assertTrue(senseArgs.contains("enable_itn=true"))
        assertTrue(senseArgs.contains("language=zh"))

        val segOut = File("/tmp/segments.json")
        val turnsOut = File("/tmp/turns.json")
        val mossArgs = buildAudioCppAsrCommand(
            AudioCppAsrOptions(
                modelFile = File("/tmp/moss-transcribe-diarize-q4_k.gguf"),
                audioFile = audio,
                textOutFile = txtOut,
                segmentsOutFile = segOut,
                turnsOutFile = turnsOut,
                family = AsrFamily.MossTranscribeDiarize,
                backend = SpeechComputeBackend.Auto
            )
        )
        assertTrue(mossArgs.contains("moss_transcribe_diarize"))
        assertTrue(mossArgs.contains("vulkan"))
        assertTrue(mossArgs.contains("--segments-out"))
        assertTrue(mossArgs.contains("--turns-out"))

        val s2sArgs = buildAudioCppS2sCommand(
            AudioCppS2sOptions(
                modelFile = File("/tmp/LFM3-Audio-2B-Q4_K_M.gguf"),
                audioFile = audio,
                replyWavFile = File("/tmp/reply.wav"),
                replyTextFile = txtOut,
                family = AsrFamily.Lfm3Audio,
                backend = SpeechComputeBackend.Cpu
            )
        )
        assertTrue(s2sArgs.contains("--task") && s2sArgs.contains("s2s"))
        assertTrue(s2sArgs.contains("lfm3_audio"))
        assertTrue(s2sArgs.contains("--out"))
    }

    @Test
    fun cleanAsrAndParseDiarizationSrtMarkdown() {
        val cleanedSense = cleanAsrTranscript("<|zh|><|NEUTRAL|><|Speech|><|withitn|>今天开会决定下周发布新版本。", AsrFamily.SenseVoice)
        assertEquals("今天开会决定下周发布新版本。", cleanedSense)

        val cleanedMing = cleanAsrTranscript("zh\t你好，世界。", AsrFamily.Ming3Audio)
        assertEquals("你好，世界。", cleanedMing)

        val turnsJson = """
            {"turns":[
              {"start":0.0,"end":3.25,"speaker":"SPEAKER_00","text":"大家好，我们开始评审。"},
              {"start":3.5,"end":7.0,"speaker":"SPEAKER_01","text":"好的，第一项是离线转写。"}
            ]}
        """.trimIndent()
        val segs = parseAsrSegmentsJson(turnsJson)
        assertEquals(2, segs.size)
        assertEquals("SPEAKER_00", segs[0].speaker)

        val rec = AsrRecord(
            id = "r1",
            title = "周会录音",
            audioPath = "/tmp/a.wav",
            durationSec = 7.0f,
            modelId = AsrSettings.BUILTIN_SENSEVOICE_ID,
            modelName = "MOSS-Transcribe",
            family = AsrFamily.MossTranscribeDiarize,
            language = "auto",
            text = "大家好",
            segments = segs,
            elapsedSec = 1.5f
        )
        val srt = rec.toSrt()
        assertTrue(srt.contains("00:00:00,000 --> 00:00:03,250"))
        assertTrue(srt.contains("[SPEAKER_00] 大家好，我们开始评审。"))
        val md = rec.toMarkdown()
        assertTrue(md.contains("**[00:03 SPEAKER_01]**"))
    }

    @Test
    fun ocrPromptsAndOutputCleaningWork() {
        assertEquals("OCR:", OcrPromptBuilder.buildPrompt(OcrTaskMode.DocumentMarkdown, OcrModelFlavor.PaddleOcrVl))
        assertEquals("Table Recognition:", OcrPromptBuilder.buildPrompt(OcrTaskMode.TableExtract, OcrModelFlavor.PaddleOcrVl))
        assertEquals("Formula Recognition:", OcrPromptBuilder.buildPrompt(OcrTaskMode.FormulaLatex, OcrModelFlavor.PaddleOcrVl))
        assertTrue(OcrPromptBuilder.buildPrompt(OcrTaskMode.DocumentMarkdown, OcrModelFlavor.DeepSeekOcr).contains("markdown"))

        val cleaned = OcrEngine.cleanOcrOutput("<|ref|>Title<|/ref|><|det|>[[10,20,300,60]]<|/det|>\n\n\nBody text")
        assertEquals("Title\n\nBody text", cleaned)
    }

    @Test
    fun imageEnhanceUpscaleInpaintAndControlNetCommandsAreValid() {
        val upArgs = buildSdCliUpscaleCommand(
            SdCliUpscaleOptions(
                upscalerModelFile = File("/tmp/RealESRGAN_x4plus.safetensors"),
                inputImageFile = File("/tmp/in.png"),
                outputImageFile = File("/tmp/out.png"),
                tileSize = 128,
                repeats = 1,
                threads = 6
            )
        )
        assertEquals("sd-jni", upArgs[0])
        assertTrue(upArgs.contains("upscale"))
        assertTrue(upArgs.contains("--upscale-model"))
        assertTrue(upArgs.contains("--upscale-tile-size"))

        val editArgs = buildSdCliGenericImageCommand(
            SdCliGenericImageOptions(
                modelFile = File("/tmp/sd15.safetensors"),
                output = File("/tmp/edited.png"),
                prompt = "a red ceramic mug on oak table",
                negativePrompt = "blurry",
                width = 512,
                height = 512,
                steps = 12,
                seed = 42L,
                cfg = 7.0,
                initImage = File("/tmp/src.png"),
                maskImage = File("/tmp/mask.png"),
                controlNetFile = File("/tmp/control_canny.safetensors"),
                controlImage = File("/tmp/ctrl.png"),
                controlStrength = 0.85,
                cannyPreprocess = true,
                strength = 0.7
            )
        )
        assertTrue(editArgs.contains("--mask"))
        assertTrue(editArgs.contains("--control-net"))
        assertTrue(editArgs.contains("--control-image"))
        assertTrue(editArgs.contains("--control-strength"))
        assertTrue(editArgs.contains("target=control,canny=true"))
    }

    @Test
    fun ggufClassifierAndHubExtractorsRecognizeAllNewModalities() {
        assertEquals(HubModelType.SpeechAsr, GgufHeaderParser.classifyFile("sensevoice-small-q8-audiocpp-v1.gguf").suggestedType)
        assertEquals(HubModelType.SpeechAsr, GgufHeaderParser.classifyFile("qwen3-asr-0.6b-q8_0.gguf").suggestedType)
        assertEquals(HubModelType.SpeechAsr, GgufHeaderParser.classifyFile("moss-transcribe-diarize-q4_k.gguf").suggestedType)
        assertEquals(HubModelType.SpeechS2S, GgufHeaderParser.classifyFile("LFM3-Audio-2B-Q4_K_M.gguf").suggestedType)
        assertEquals(HubModelType.DocumentOcr, GgufHeaderParser.classifyFile("PaddleOCR-VL-1.8-GGUF.gguf").suggestedType)
        assertEquals(HubModelType.DocumentOcr, GgufHeaderParser.classifyFile("deepseek-ocr-2-Q4_K_M.gguf").suggestedType)
        assertEquals(HubModelType.ImageUpscaler, GgufHeaderParser.classifyFile("RealESRGAN_x4plus.safetensors").suggestedType)
        assertEquals(HubModelType.ImageMatting, GgufHeaderParser.classifyFile("birefnet_lite_fp16.onnx").suggestedType)

        // Verify LFM3-Audio S2S automatic mmproj pairing from HF tree
        val lfmTree = """
            [
              {"type":"file","path":"LFM3-Audio-2B-Q4_K_M.gguf","size":1099626016},
              {"type":"file","path":"mmproj-LFM3-Audio-2B-Q8_0.gguf","size":303811840}
            ]
        """.trimIndent()
        val s2sOpts = HuggingFaceHubClient.parseRepoTree("LiquidAI/LFM3-Audio-2B-GGUF", "main", lfmTree, HubSearchCategory.SpeechS2S)
        assertEquals(1, s2sOpts.size)
        assertEquals(2, s2sOpts[0].files.size)
        assertEquals("lfm3_audio", s2sOpts[0].metadata["family"])

        // Verify PaddleOCR-VL automatic mmproj pairing from HF tree
        val ocrTree = """
            [
              {"type":"file","path":"PaddleOCR-VL-1.8-GGUF.gguf","size":935768736},
              {"type":"file","path":"PaddleOCR-VL-1.8-GGUF-mmproj.gguf","size":881770560}
            ]
        """.trimIndent()
        val ocrOpts = HuggingFaceHubClient.parseRepoTree("PaddlePaddle/PaddleOCR-VL-1.8-GGUF", "main", ocrTree, HubSearchCategory.DocumentOcr)
        assertEquals(1, ocrOpts.size)
        assertEquals(2, ocrOpts[0].files.size)
        assertEquals("paddleocr_vl", ocrOpts[0].metadata["ocrFlavor"])
    }

    @Test
    fun liveLeaderboardParsesAaSttS2sAndImageEditing() {
        val sttHtml = """
            {"host":{"name":"Alibaba"},"model":{"id":"m1","name":"Qwen3-ASR 1.7B","openWeights":true,"creator":{"name":"Alibaba"}},"hostsUrl":"/speech-to-text/models/qwen","performance":{"medianSpeedFactor":142.5},"aaWerIndex":0.0312}
            {"host":{"name":"Microsoft AI"},"model":{"id":"m2","name":"MAI-Transcribe-2.5","openWeights":null,"creator":{"name":"Microsoft AI"}},"hostsUrl":"/speech-to-text/models/azure","performance":{"medianSpeedFactor":312.7},"aaWerIndex":0.0195}
        """.trimIndent()
        val sttEntries = LiveLeaderboardClient.parseAaSttLeaderboard(sttHtml)
        assertEquals(2, sttEntries.size)
        assertEquals("MAI-Transcribe-2.5", sttEntries[0].name) // Lower WER ranks #1
        assertEquals("WER 1.95%", sttEntries[0].primaryMetricLabel)
        assertFalse(sttEntries[0].openWeights)
        assertEquals("Qwen3-ASR 1.7B", sttEntries[1].name)
        assertTrue(sttEntries[1].openWeights)

        val s2sHtml = """
            {"id":"s1","modelKey":"qwen3-omni","name":"Qwen3-Omni","creatorName":"Alibaba","sliceKey":"overall","elo":1085.4,"appearances":820,"taskCompletionRate":0.89,"rank":2}
            {"id":"s2","modelKey":"cartesia","name":"Cartesia Managed Agents","creatorName":"Cartesia","sliceKey":"overall","elo":1112.9,"appearances":1093,"taskCompletionRate":0.92,"rank":1}
        """.trimIndent()
        val s2sEntries = LiveLeaderboardClient.parseAaS2sLeaderboard(s2sHtml)
        assertEquals(2, s2sEntries.size)
        assertEquals("Cartesia Managed Agents", s2sEntries[0].name)
        assertEquals("ELO 1113", s2sEntries[0].primaryMetricLabel)
        assertTrue(s2sEntries[1].openWeights)

        assertTrue(
            LiveLeaderboardClient.sourcePageUrl(
                LiveBoardSource.ArtificialAnalysis,
                BenchmarkModality.Image,
                imageTrack = LiveImageTrack.ImageEditing
            ).endsWith("/image/leaderboard/editing")
        )
        assertTrue(
            LiveLeaderboardClient.sourcePageUrl(
                LiveBoardSource.ArtificialAnalysis,
                BenchmarkModality.Speech,
                speechTrack = LiveSpeechTrack.SpeechToSpeech
            ).endsWith("/speech-to-speech")
        )
        assertTrue(
            LiveLeaderboardClient.sourcePageUrl(
                LiveBoardSource.ArtificialAnalysis,
                BenchmarkModality.Transcribe
            ).endsWith("/speech-to-text")
        )
    }

    @Test
    fun allFiveNewBuiltInManifestsArePinnedAndValid() {
        val names = listOf(
            "sensevoice_asr.json",
            "paddleocr_vl.json",
            "lfm3_audio.json",
            "realesrgan_x4.json",
            "birefnet_lite.json"
        )
        for (name in names) {
            val file = listOf(
                File("src/main/assets/$name"),
                File("app/src/main/assets/$name")
            ).first { it.isFile }
            val manifest = PackagedModelManifest.fromJson(JSONObject(file.readText()))
            assertTrue("$name has artifacts", manifest.artifacts.isNotEmpty())
            manifest.artifacts.forEach { art ->
                assertTrue("${art.path} size > 0", art.size > 0L)
                assertTrue("${art.path} valid sha256", art.sha256.matches(Regex("[0-9a-f]{64}")))
                assertTrue("${art.path} https url", art.url.startsWith("https://"))
            }
        }
    }
}
