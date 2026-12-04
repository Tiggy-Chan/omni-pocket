package com.tiggy.qwenimage.data

enum class ImageEnhanceAction(val wire: String) {
    Upscale4x("upscale_4x"),
    RemoveBackground("remove_bg"),
    InpaintMask("inpaint"),
    ControlNetCanny("controlnet_canny")
}

data class MaskStroke(
    /** Normalized [0f..1f] coordinates relative to image bounds. */
    val points: List<Pair<Float, Float>>,
    /** Brush diameter as a fraction of min(width, height). */
    val brushFraction: Float,
    val erase: Boolean = false
)

object ImageEnhanceModelIds {
    const val BUILTIN_ESRGAN_X4 = "builtin:realesrgan_x4"
    const val BUILTIN_BIREFNET_LITE = "builtin:birefnet_lite"
}
