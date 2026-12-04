package com.tiggy.qwenimage.engine

import ai.onnxruntime.OnnxTensor
import ai.onnxruntime.OrtEnvironment
import ai.onnxruntime.OrtSession
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.net.Uri
import com.tiggy.qwenimage.data.MaskStroke
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.nio.FloatBuffer
import java.util.Locale
import kotlin.math.exp

internal data class SdCliUpscaleOptions(
    val upscalerModelFile: File,
    val inputImageFile: File,
    val outputImageFile: File,
    val tileSize: Int = 128,
    val repeats: Int = 1,
    val threads: Int = 6,
    val useOpenCl: Boolean = false
)

internal fun buildSdCliUpscaleCommand(options: SdCliUpscaleOptions): List<String> {
    require(options.tileSize in 32..512) { "分块大小必须在 32–512 之间" }
    require(options.repeats in 1..2) { "放大次数仅支持 1–2 次" }
    require(options.threads in 2..8) { "线程数必须在 2–8 之间" }
    require(options.outputImageFile.extension.equals("png", ignoreCase = true)) { "输出必须为 PNG" }
    return listOf(
        "sd-jni",
        "-M", "upscale",
        "--upscale-model", options.upscalerModelFile.absolutePath,
        "-i", options.inputImageFile.absolutePath,
        "-o", options.outputImageFile.absolutePath,
        "--upscale-tile-size", options.tileSize.toString(),
        "--upscale-repeats", options.repeats.toString(),
        "--backend", if (options.useOpenCl) "upscaler=GPUOpenCL" else "cpu",
        "-t", options.threads.toString()
    )
}

data class ImageEnhanceResult(
    val outputFile: File,
    val width: Int,
    val height: Int,
    val elapsedSec: Float,
    val summary: String
)

/**
 * Offline Image Enhancement & Editing engine:
 * - 4x Super-Resolution via `libsd_jni.so` (`stable-diffusion.cpp` Real-ESRGAN, isolated `:engine` process)
 * - Hair-level Background Removal / Matting via ONNX Runtime (`BiRefNet-lite` / `RMBG-1.4` / `MODNet`)
 * - Finger-painted binary Inpaint Mask rasterizer for `stable-diffusion.cpp --mask`
 */
class ImageEnhanceEngine(private val context: Context) {
    private val workerClient = InferenceWorkerClient(context)
    private val runMutex = Mutex()
    private val outputDir: File get() = File(context.getExternalFilesDir(null) ?: context.filesDir, "outputs").apply { mkdirs() }
    private val workDir: File get() = File(context.cacheDir, "omni_img_enhance").apply { mkdirs() }

    fun cancelActive() {
        workerClient.cancel()
    }

    /** Copies any image URI or file into a clean PNG (capped to [maxInputSide] for ESRGAN memory safety). */
    suspend fun stageInputPng(uri: Uri, maxInputSide: Int = 1024): File = withContext(Dispatchers.IO) {
        val raw = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
            ?: throw IllegalStateException("无法读取所选图片")
        stageBitmapPng(raw, maxInputSide)
    }

    suspend fun stageInputFilePng(file: File, maxInputSide: Int = 1024): File = withContext(Dispatchers.IO) {
        val raw = BitmapFactory.decodeFile(file.absolutePath)
            ?: throw IllegalStateException("无法解码图片：${file.name}")
        stageBitmapPng(raw, maxInputSide)
    }

    private fun stageBitmapPng(raw: Bitmap, maxInputSide: Int): File {
        val dest = File(workDir, "in_${System.currentTimeMillis()}.png")
        try {
            val bmp = if (raw.width > maxInputSide || raw.height > maxInputSide) {
                val scale = maxInputSide.toFloat() / maxOf(raw.width, raw.height).toFloat()
                Bitmap.createScaledBitmap(
                    raw,
                    (raw.width * scale).toInt().coerceAtLeast(32),
                    (raw.height * scale).toInt().coerceAtLeast(32),
                    true
                )
            } else raw
            FileOutputStream(dest).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
            if (bmp !== raw) bmp.recycle()
        } finally {
            raw.recycle()
        }
        return dest
    }

    /** Runs 4x Real-ESRGAN super-resolution inside the isolated `:engine` process via `libsd_jni.so`. */
    suspend fun upscaleEsrgan(
        inputPng: File,
        upscalerModelFile: File,
        tileSize: Int = 128,
        threads: Int = 6,
        onUpdate: (EngineUpdate) -> Unit
    ): ImageEnhanceResult = runMutex.withLock {
        withContext(Dispatchers.IO) {
            check(upscalerModelFile.isFile && upscalerModelFile.length() > 1_000_000L) {
                "超分模型尚未下载：${upscalerModelFile.name}"
            }
            check(inputPng.isFile) { "输入图片不存在" }
            val outFile = File(outputDir, "upscale4x_${System.currentTimeMillis()}.png")
            // ESRGAN CONV_2D/UPSCALE ops must run on CPU in ggml (OpenCL aborts on Adreno).
            val args = buildSdCliUpscaleCommand(
                SdCliUpscaleOptions(
                    upscalerModelFile = upscalerModelFile,
                    inputImageFile = inputPng,
                    outputImageFile = outFile,
                    tileSize = tileSize,
                    repeats = 1,
                    threads = threads,
                    useOpenCl = false
                )
            )
            val openClCacheDir = File(context.cacheDir, "opencl-kernels").apply { mkdirs() }.absolutePath
            val startedMs = System.currentTimeMillis()
            val tailLock = Any()
            var outputTail = ""
            onUpdate(EngineUpdate(0.12f, "正在加载 Real-ESRGAN 4× 超分模型…", "启动离线超分"))

            val exit = workerClient.run(
                jobId = "upscale-${startedMs % 100000}",
                engine = InferenceWorkerProtocol.ENGINE_SD,
                args = args,
                openClCacheDir = openClCacheDir,
                workDir = workDir.absolutePath
            ) { chunk ->
                synchronized(tailLock) {
                    outputTail = (outputTail + chunk).takeLast(4_000)
                    chunk.lineSequence().forEach { line ->
                        val lower = line.lowercase(Locale.ROOT)
                        when {
                            lower.contains("tile") || lower.contains("upscal") ->
                                onUpdate(EngineUpdate(0.55f, "正在分块超分重建细节…", line))
                            lower.contains("save") || lower.contains("wrote") ->
                                onUpdate(EngineUpdate(0.92f, "正在写入高清成图…", line))
                        }
                    }
                }
            }
            val elapsed = ((System.currentTimeMillis() - startedMs) / 1000f).coerceAtLeast(0.1f)
            if (exit != 0 || !outFile.isFile || outFile.length() < 100L) {
                val diag = outputTail.lines().filter { it.isNotBlank() }.takeLast(8).joinToString("\n")
                    .ifBlank { "退出码 $exit" }
                throw IllegalStateException("图像超分失败：$diag")
            }
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(outFile.absolutePath, bounds)
            val w = bounds.outWidth.coerceAtLeast(1)
            val h = bounds.outHeight.coerceAtLeast(1)
            onUpdate(EngineUpdate(1f, "4× 超分完成（${w}×${h}）", "用时 ${String.format(Locale.US, "%.1f", elapsed)}s"))
            ImageEnhanceResult(
                outputFile = outFile,
                width = w,
                height = h,
                elapsedSec = elapsed,
                summary = "Real-ESRGAN 4× · ${w}×${h} · ${String.format(Locale.US, "%.1f", elapsed)}s"
            )
        }
    }

    /**
     * Runs offline hair-level background removal / subject matting via ONNX Runtime
     * (`BiRefNet-lite` / `RMBG-1.4` / `MODNet`) and outputs a transparent ARGB_8888 PNG.
     */
    suspend fun removeBackground(
        inputImageFile: File,
        onnxModelFile: File,
        threads: Int = 4,
        onUpdate: (EngineUpdate) -> Unit
    ): ImageEnhanceResult = runMutex.withLock {
        withContext(Dispatchers.IO) {
            check(onnxModelFile.isFile && onnxModelFile.length() > 1_000_000L) {
                "抠图模型尚未下载：${onnxModelFile.name}"
            }
            val srcBitmap = BitmapFactory.decodeFile(inputImageFile.absolutePath)
                ?: throw IllegalStateException("无法读取图片：${inputImageFile.name}")

            val startedMs = System.currentTimeMillis()
            val lowerName = onnxModelFile.name.lowercase(Locale.ROOT)
            val isModnet = lowerName.contains("modnet")
            val isRmbg = lowerName.contains("rmbg")
            val targetSize = if (isModnet) 512 else 1024
            val mean = when {
                isRmbg || isModnet -> floatArrayOf(0.5f, 0.5f, 0.5f)
                else -> floatArrayOf(0.485f, 0.456f, 0.406f) // BiRefNet ImageNet normalization
            }
            val std = when {
                isRmbg -> floatArrayOf(1.0f, 1.0f, 1.0f)
                isModnet -> floatArrayOf(0.5f, 0.5f, 0.5f)
                else -> floatArrayOf(0.229f, 0.224f, 0.225f)
            }

            try {
                onUpdate(EngineUpdate(0.15f, "正在加载离线抠图模型…", onnxModelFile.name))
                val env = OrtEnvironment.getEnvironment()
                val opts = OrtSession.SessionOptions().apply {
                    setIntraOpNumThreads(threads.coerceIn(2, 6))
                    setOptimizationLevel(OrtSession.SessionOptions.OptLevel.ALL_OPT)
                }

                val resized = Bitmap.createScaledBitmap(srcBitmap, targetSize, targetSize, true)
                val pixels = IntArray(targetSize * targetSize)
                resized.getPixels(pixels, 0, targetSize, 0, 0, targetSize, targetSize)
                resized.recycle()

                val planeSize = targetSize * targetSize
                val inputFloats = FloatArray(3 * planeSize)
                for (i in 0 until planeSize) {
                    val px = pixels[i]
                    val r = ((px ushr 16) and 0xFF) / 255f
                    val g = ((px ushr 8) and 0xFF) / 255f
                    val b = (px and 0xFF) / 255f
                    inputFloats[i] = (r - mean[0]) / std[0]
                    inputFloats[planeSize + i] = (g - mean[1]) / std[1]
                    inputFloats[2 * planeSize + i] = (b - mean[2]) / std[2]
                }

                onUpdate(EngineUpdate(0.45f, "正在分割主体边缘与发丝…", "${targetSize}×${targetSize} ONNX 推理"))
                val maskFloats: FloatArray
                var maskH = targetSize
                var maskW = targetSize

                env.createSession(onnxModelFile.absolutePath, opts).use { session ->
                    val inputName = session.inputNames.first()
                    val shape = longArrayOf(1L, 3L, targetSize.toLong(), targetSize.toLong())
                    OnnxTensor.createTensor(env, FloatBuffer.wrap(inputFloats), shape).use { inputTensor ->
                        session.run(mapOf(inputName to inputTensor)).use { outputs ->
                            val outTensor = outputs[outputs.size() - 1] as OnnxTensor
                            val outShape = outTensor.info.shape
                            if (outShape.size >= 2) {
                                maskH = outShape[outShape.size - 2].toInt().coerceAtLeast(1)
                                maskW = outShape[outShape.size - 1].toInt().coerceAtLeast(1)
                            }
                            val fb = outTensor.floatBuffer
                            maskFloats = FloatArray(maskH * maskW)
                            val count = minOf(fb.remaining(), maskFloats.size)
                            fb.get(maskFloats, 0, count)
                        }
                    }
                }
                opts.close()

                onUpdate(EngineUpdate(0.82f, "正在合成透明背景 PNG…", "Alpha 融合"))
                // Convert model logits / probabilities to [0..255] alpha mask bitmap.
                val needsSigmoid = !isRmbg && !isModnet && maskFloats.any { it < -0.05f || it > 1.05f }
                var minV = Float.POSITIVE_INFINITY
                var maxV = Float.NEGATIVE_INFINITY
                val prob = FloatArray(maskFloats.size) { idx ->
                    val v = if (needsSigmoid) (1.0 / (1.0 + exp(-maskFloats[idx].toDouble()))).toFloat() else maskFloats[idx]
                    if (v < minV) minV = v
                    if (v > maxV) maxV = v
                    v
                }
                val span = (maxV - minV).takeIf { it > 1e-4f } ?: 1f
                val alphaPixels = IntArray(maskW * maskH) { idx ->
                    val norm = if (needsSigmoid || isModnet) {
                        prob[idx].coerceIn(0f, 1f)
                    } else {
                        ((prob[idx] - minV) / span).coerceIn(0f, 1f)
                    }
                    val a = (norm * 255f + 0.5f).toInt().coerceIn(0, 255)
                    (a shl 24) or 0x00FFFFFF
                }
                val smallMask = Bitmap.createBitmap(alphaPixels, maskW, maskH, Bitmap.Config.ARGB_8888)
                val fullMask = if (maskW != srcBitmap.width || maskH != srcBitmap.height) {
                    Bitmap.createScaledBitmap(smallMask, srcBitmap.width, srcBitmap.height, true).also {
                        smallMask.recycle()
                    }
                } else smallMask

                val w = srcBitmap.width
                val h = srcBitmap.height
                val srcPx = IntArray(w * h)
                val maskPx = IntArray(w * h)
                srcBitmap.getPixels(srcPx, 0, w, 0, 0, w, h)
                fullMask.getPixels(maskPx, 0, w, 0, 0, w, h)
                fullMask.recycle()

                for (i in srcPx.indices) {
                    val alpha = (maskPx[i] ushr 24) and 0xFF
                    srcPx[i] = (alpha shl 24) or (srcPx[i] and 0x00FFFFFF)
                }
                val resultBmp = Bitmap.createBitmap(srcPx, w, h, Bitmap.Config.ARGB_8888)
                val outFile = File(outputDir, "cutout_${System.currentTimeMillis()}.png")
                FileOutputStream(outFile).use { resultBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
                resultBmp.recycle()

                val elapsed = ((System.currentTimeMillis() - startedMs) / 1000f).coerceAtLeast(0.1f)
                onUpdate(EngineUpdate(1f, "智能抠图完成（${w}×${h} 透明 PNG）", "用时 ${String.format(Locale.US, "%.1f", elapsed)}s"))
                ImageEnhanceResult(
                    outputFile = outFile,
                    width = w,
                    height = h,
                    elapsedSec = elapsed,
                    summary = "智能抠图 · ${w}×${h} 透明 PNG · ${String.format(Locale.US, "%.1f", elapsed)}s"
                )
            } finally {
                srcBitmap.recycle()
            }
        }
    }

    companion object {
        /**
         * Rasterizes user finger-painted [strokes] into a grayscale PNG mask compatible with
         * `stable-diffusion.cpp --mask` (white = regenerate region, black = preserve original).
         */
        fun renderInpaintMaskPng(
            width: Int,
            height: Int,
            strokes: List<MaskStroke>,
            invert: Boolean,
            destFile: File
        ): File {
            val w = width.coerceIn(64, 2048)
            val h = height.coerceIn(64, 2048)
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bitmap)
            canvas.drawColor(if (invert) Color.WHITE else Color.BLACK)
            val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                style = Paint.Style.STROKE
                strokeCap = Paint.Cap.ROUND
                strokeJoin = Paint.Join.ROUND
            }
            val minSide = minOf(w, h).toFloat()
            for (stroke in strokes) {
                if (stroke.points.isEmpty()) continue
                val drawWhite = if (invert) stroke.erase else !stroke.erase
                paint.color = if (drawWhite) Color.WHITE else Color.BLACK
                paint.strokeWidth = (stroke.brushFraction * minSide).coerceAtLeast(6f)
                if (stroke.points.size == 1) {
                    val (nx, ny) = stroke.points[0]
                    paint.style = Paint.Style.FILL
                    canvas.drawCircle(nx * w, ny * h, paint.strokeWidth / 2f, paint)
                    paint.style = Paint.Style.STROKE
                } else {
                    val path = Path()
                    val (x0, y0) = stroke.points.first()
                    path.moveTo(x0 * w, y0 * h)
                    for (idx in 1 until stroke.points.size) {
                        val (nx, ny) = stroke.points[idx]
                        path.lineTo(nx * w, ny * h)
                    }
                    canvas.drawPath(path, paint)
                }
            }
            destFile.parentFile?.mkdirs()
            FileOutputStream(destFile).use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
            bitmap.recycle()
            return destFile
        }
    }
}
