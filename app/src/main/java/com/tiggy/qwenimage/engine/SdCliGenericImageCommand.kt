package com.tiggy.qwenimage.engine

import java.io.File
import java.util.Locale

internal val SUPPORTED_SD_SAMPLERS = listOf("euler", "euler_a", "dpm++2m", "lcm", "heun")

internal data class SdCliGenericImageOptions(
    val modelFile: File,
    val output: File,
    val prompt: String,
    val negativePrompt: String,
    val width: Int,
    val height: Int,
    val steps: Int,
    val seed: Long,
    val cfg: Double,
    val threads: Int = 6,
    val useOpenCl: Boolean = false,
    val llmFile: File? = null,
    val vaeFile: File? = null,
    val refImage: File? = null,
    val initImage: File? = null,
    val maskImage: File? = null,
    val controlNetFile: File? = null,
    val controlImage: File? = null,
    val controlStrength: Double = 0.9,
    val cannyPreprocess: Boolean = false,
    val strength: Double = 0.75,
    val sampler: String = "euler",
    val vaeTiling: Boolean = true,
    val flashAttn: Boolean = false,
    val diskStreaming: Boolean = false,
    val maxVramGb: Float? = null
)

internal fun buildSdCliGenericImageCommand(options: SdCliGenericImageOptions): List<String> {
    require(options.prompt.isNotBlank()) { "图像提示词不能为空" }
    require(options.width in 256..1024 && options.height in 256..1024 &&
        options.width % 64 == 0 && options.height % 64 == 0) {
        "图像宽高必须为 256–1024 内的 64 倍数"
    }
    require(options.steps in 1..60) { "步数必须为 1–60" }
    require(options.seed >= 0L) { "seed 不能为负数" }
    require(options.cfg.isFinite() && options.cfg in 0.0..20.0) { "CFG 必须在 0 到 20 之间" }
    require(options.strength.isFinite() && options.strength in 0.05..1.0) { "重绘强度必须在 0.05 到 1.0 之间" }
    require(options.threads in 2..8) { "线程数必须为 2–8" }
    require(options.sampler in SUPPORTED_SD_SAMPLERS) { "不支持的采样器：${options.sampler}" }
    require(options.output.extension.equals("png", ignoreCase = true))

    fun number(value: Double) = String.format(Locale.US, "%.4f", value).trimEnd('0').trimEnd('.')

    val isModular = options.llmFile != null && options.vaeFile != null
    return buildList {
        add("sd-jni")
        add("-M"); add("img_gen")
        if (isModular) {
            add("--diffusion-model"); add(options.modelFile.absolutePath)
            add("--llm"); add(options.llmFile!!.absolutePath)
            add("--vae"); add(options.vaeFile!!.absolutePath)
        } else {
            add("--model"); add(options.modelFile.absolutePath)
        }
        if (options.useOpenCl) {
            add("--backend"); add("diffusion=GPUOpenCL,te=CPU,vae=CPU")
            add("--diffusion-fa")
        } else {
            add("--backend"); add("cpu")
            if (!options.diskStreaming) {
                add("--offload-to-cpu")
            }
            if (options.flashAttn) add("--diffusion-fa")
        }
        if (options.diskStreaming) {
            add("--params-backend"); add("disk")
            val budget = options.maxVramGb
            if (budget != null && budget.isFinite() && budget > 0f) {
                add("--max-vram"); add(number(budget.toDouble()))
            }
        }
        if (options.vaeTiling) add("--vae-tiling")
        add("--mmap")
        add("-t"); add(options.threads.toString())
        add("-p"); add(options.prompt)
        if (options.negativePrompt.isNotBlank()) {
            add("-n"); add(options.negativePrompt)
        }
        add("-W"); add(options.width.toString())
        add("-H"); add(options.height.toString())
        add("--steps"); add(options.steps.toString())
        add("--seed"); add(options.seed.toString())
        add("--cfg-scale"); add(number(options.cfg))
        add("--sampling-method"); add(options.sampler)
        options.refImage?.let {
            add("-r"); add(it.absolutePath)
        }
        if (options.refImage == null && options.initImage != null) {
            add("-i"); add(options.initImage.absolutePath)
            add("--strength"); add(number(options.strength))
            options.maskImage?.let {
                add("--mask"); add(it.absolutePath)
            }
        }
        if (options.controlNetFile != null && options.controlImage != null) {
            add("--control-net"); add(options.controlNetFile.absolutePath)
            add("--control-image"); add(options.controlImage.absolutePath)
            add("--control-strength"); add(number(options.controlStrength.coerceIn(0.05, 2.0)))
            if (options.cannyPreprocess) {
                add("--image-preprocess"); add("target=control,canny=true")
            }
        }
        add("-o"); add(options.output.absolutePath)
    }
}
