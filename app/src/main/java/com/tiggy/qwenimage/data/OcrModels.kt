package com.tiggy.qwenimage.data

import org.json.JSONObject
import java.util.Locale

enum class OcrTaskMode(val wire: String) {
    DocumentMarkdown("markdown"),
    TableExtract("table"),
    FormulaLatex("formula"),
    ChartParse("chart"),
    PlainText("plain");

    companion object {
        fun fromWire(value: String?): OcrTaskMode =
            entries.firstOrNull { it.wire.equals(value, ignoreCase = true) } ?: DocumentMarkdown
    }
}

enum class OcrModelFlavor(val wire: String) {
    PaddleOcrVl("paddleocr_vl"),
    DeepSeekOcr("deepseek_ocr"),
    GeneralVlm("general_vlm");

    companion object {
        fun detect(nameOrPath: String): OcrModelFlavor {
            val lower = nameOrPath.lowercase(Locale.ROOT)
            return when {
                lower.contains("paddleocr") -> PaddleOcrVl
                lower.contains("deepseek-ocr") || lower.contains("deepseek_ocr") -> DeepSeekOcr
                else -> GeneralVlm
            }
        }
    }
}

object OcrPromptBuilder {
    fun buildPrompt(mode: OcrTaskMode, flavor: OcrModelFlavor): String = when (flavor) {
        OcrModelFlavor.PaddleOcrVl -> when (mode) {
            OcrTaskMode.DocumentMarkdown -> "OCR:"
            OcrTaskMode.TableExtract -> "Table Recognition:"
            OcrTaskMode.FormulaLatex -> "Formula Recognition:"
            OcrTaskMode.ChartParse -> "Chart Recognition:"
            OcrTaskMode.PlainText -> "OCR:"
        }
        OcrModelFlavor.DeepSeekOcr -> when (mode) {
            OcrTaskMode.DocumentMarkdown -> "<|grounding|>Convert the document to markdown."
            OcrTaskMode.TableExtract -> "<|grounding|>Extract all tables in this image as Markdown tables."
            OcrTaskMode.FormulaLatex -> "Extract all mathematical formulas in LaTeX format."
            OcrTaskMode.ChartParse -> "Parse the figure and convert its data to structured Markdown."
            OcrTaskMode.PlainText -> "Free OCR."
        }
        OcrModelFlavor.GeneralVlm -> when (mode) {
            OcrTaskMode.DocumentMarkdown -> "请精准识别图片中的全部文字、标题层级、列表、表格与数学公式，直接输出整洁的 Markdown 文档，不要添加额外解释。"
            OcrTaskMode.TableExtract -> "请精准提取图片中的所有表格，直接输出标准 Markdown 表格，保留全部数字与表头。"
            OcrTaskMode.FormulaLatex -> "请精准识别图片中的数学公式与推导过程，使用 LaTeX 语法（$...$ / $$...$$）直接输出。"
            OcrTaskMode.ChartParse -> "请解析图片中的图表标题、坐标轴、图例与关键数据点，输出结构化 Markdown 摘要与数据表。"
            OcrTaskMode.PlainText -> "请逐行准确提取图片中的全部纯文本内容，保持原段落顺序，不要编造或省略。"
        }
    }
}

data class OcrRecord(
    val id: String,
    val title: String,
    val sourceImagePath: String,
    val mode: OcrTaskMode,
    val modelId: String,
    val modelName: String,
    val content: String,
    val elapsedSec: Float = 0f,
    val createdAtMs: Long = System.currentTimeMillis()
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("id", id)
        put("title", title)
        put("sourceImagePath", sourceImagePath)
        put("mode", mode.wire)
        put("modelId", modelId)
        put("modelName", modelName)
        put("content", content)
        put("elapsedSec", elapsedSec.toDouble())
        put("createdAtMs", createdAtMs)
    }

    companion object {
        const val BUILTIN_PADDLEOCR_ID = "builtin:paddleocr_vl"

        fun fromJson(o: JSONObject): OcrRecord? {
            val id = o.optString("id").takeIf { it.isNotBlank() } ?: return null
            return OcrRecord(
                id = id,
                title = o.optString("title", "文档扫描"),
                sourceImagePath = o.optString("sourceImagePath"),
                mode = OcrTaskMode.fromWire(o.optString("mode")),
                modelId = o.optString("modelId", BUILTIN_PADDLEOCR_ID),
                modelName = o.optString("modelName", "PaddleOCR-VL 1.8"),
                content = o.optString("content"),
                elapsedSec = o.optDouble("elapsedSec", 0.0).toFloat(),
                createdAtMs = o.optLong("createdAtMs", System.currentTimeMillis())
            )
        }
    }
}

data class OcrJob(
    val id: String,
    val label: String,
    val progress: Float,
    val stage: String,
    val startedAtMs: Long = System.currentTimeMillis()
)
