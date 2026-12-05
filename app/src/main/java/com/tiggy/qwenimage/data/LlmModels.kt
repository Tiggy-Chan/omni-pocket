package com.tiggy.qwenimage.data

import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class LlmModelArtifact(val path: String, val size: Long, val sha256: String, val url: String)

enum class LlmModelKind(val json: String) {
    Chat("chat"),
    Decision("decision")
}

enum class LlmModelEngine(val json: String) {
    Mnn("mnn"),
    LlamaGguf("llama_gguf")
}

data class LlmModelSpec(
    val id: String,
    val name: String,
    val repo: String,
    val revision: String,
    val artifacts: List<LlmModelArtifact>,
    val kind: LlmModelKind = LlmModelKind.Chat,
    val localOnly: Boolean = kind == LlmModelKind.Decision,
    val family: String = "qwen3_5",
    val engine: LlmModelEngine = LlmModelEngine.Mnn
) {
    val totalBytes: Long get() = artifacts.sumOf { it.size }
    val isGgufChat: Boolean get() = kind == LlmModelKind.Chat && engine == LlmModelEngine.LlamaGguf
    val ggufEntryFile: String?
        get() = artifacts.firstOrNull {
            it.path.endsWith(".gguf", ignoreCase = true) && !it.path.startsWith("mmproj", ignoreCase = true)
        }?.path
    val ggufMmprojFile: String?
        get() = artifacts.firstOrNull {
            it.path.endsWith(".gguf", ignoreCase = true) && it.path.startsWith("mmproj", ignoreCase = true)
        }?.path

    fun toJson() = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("family", family)
        if (engine != LlmModelEngine.Mnn) put("engine", engine.json)
        put("kind", kind.json)
        put("repo", repo)
        put("revision", revision)
        put("localOnly", localOnly)
        put("files", JSONArray().apply {
            artifacts.forEach { artifact ->
                put(JSONObject().put("path", artifact.path).put("size", artifact.size)
                    .put("sha256", artifact.sha256).put("url", artifact.url))
            }
        })
    }

    companion object {
        val REQUIRED_FILES = listOf(
            "config.json", "llm_config.json", "llm.mnn", "llm.mnn.weight",
            "tokenizer.txt", "visual.mnn", "visual.mnn.weight"
        )
        const val DECISION_WEIGHTS = "elephant-1.Q4_K_M.gguf"
        val DECISION_REQUIRED_FILES = listOf(
            "config.json", "llm_config.json", "decision.json", "provenance.json", DECISION_WEIGHTS
        )
        private val SUPPORTED_FAMILIES = setOf("qwen3_5", "inkling2")

        fun fromJson(json: JSONObject): LlmModelSpec {
            val kind = when (json.optString("kind", LlmModelKind.Chat.json)) {
                LlmModelKind.Chat.json -> LlmModelKind.Chat
                LlmModelKind.Decision.json -> LlmModelKind.Decision
                else -> throw IllegalArgumentException("不支持的模型类型")
            }
            val engine = when (json.optString("engine", LlmModelEngine.Mnn.json)) {
                LlmModelEngine.Mnn.json -> LlmModelEngine.Mnn
                LlmModelEngine.LlamaGguf.json -> LlmModelEngine.LlamaGguf
                else -> throw IllegalArgumentException("不支持的模型引擎")
            }
            val id = json.getString("id")
            val idValid = when (kind) {
                LlmModelKind.Chat -> when (engine) {
                    LlmModelEngine.Mnn -> id.matches(Regex("qwen35-(0\\.8b|2b|4b)"))
                    LlmModelEngine.LlamaGguf -> id.matches(Regex("inkling2-mini"))
                }
                LlmModelKind.Decision -> id == "elephant-1"
            }
            require(idValid) { "模型 ID 与类型不匹配" }
            val family = json.optString("family", "qwen3_5")
            require(family in SUPPORTED_FAMILIES) { "不支持的模型架构：$family" }
            val name = json.getString("name")
            val repo = json.getString("repo")
            val revision = json.getString("revision")
            val localOnly = json.optBoolean("localOnly", kind == LlmModelKind.Decision)
            require(localOnly == (kind == LlmModelKind.Decision)) { "模型本地导入属性无效" }
            require(name.isNotBlank() && name.length <= 80) { "模型名称无效" }
            require(repo.matches(Regex("[A-Za-z0-9_.-]+/[A-Za-z0-9_.-]+"))) { "模型来源无效" }
            require(revision.matches(Regex("[0-9a-f]{40}"))) { "模型必须固定到完整提交哈希" }
            val files = json.getJSONArray("files")
            val isGgufBuiltInChat = kind == LlmModelKind.Chat && engine == LlmModelEngine.LlamaGguf
            val requiredFiles = if (kind == LlmModelKind.Decision) DECISION_REQUIRED_FILES else REQUIRED_FILES
            if (isGgufBuiltInChat) {
                require(files.length() in 1..2) { "内置 GGUF 模型文件数量错误" }
            } else {
                require(files.length() == requiredFiles.size) { "LLM 清单文件数量错误" }
            }
            val artifacts = (0 until files.length()).map { index ->
                val file = files.getJSONObject(index)
                val path = file.getString("path")
                val sha256 = file.getString("sha256").lowercase()
                val url = file.getString("url")
                if (isGgufBuiltInChat) {
                    require(path.matches(Regex("[A-Za-z0-9._-]+\\.gguf")) && !path.contains("..")) {
                        "未知 GGUF 模型文件：$path"
                    }
                } else {
                    require(path in requiredFiles) { "未知 LLM 文件：$path" }
                }
                require(file.getLong("size") > 0 && sha256.matches(Regex("[0-9a-f]{64}"))) {
                    "模型文件缺少有效大小或 SHA-256"
                }
                val expectedUrl = if (localOnly) "" else "https://huggingface.co/$repo/resolve/$revision/$path"
                require(url == expectedUrl) { "模型 URL 与固定来源不一致" }
                LlmModelArtifact(path, file.getLong("size"), sha256, url)
            }
            if (isGgufBuiltInChat) {
                val weights = artifacts.count { !it.path.startsWith("mmproj", ignoreCase = true) }
                require(weights == 1) { "内置 GGUF 模型必须包含单个主权重文件" }
                require(artifacts.map { it.path }.distinct().size == artifacts.size) { "GGUF 文件重复" }
            } else {
                require(artifacts.map { it.path }.toSet() == requiredFiles.toSet()) { "LLM 文件不完整" }
            }
            return LlmModelSpec(id, name, repo, revision, artifacts, kind, localOnly, family, engine)
        }
    }
}

data class LlmModelStatus(
    val spec: LlmModelSpec,
    val directory: File,
    val present: Int,
    val ready: Boolean,
    val message: String
)

object LlmCatalog {
    fun parse(text: String): List<LlmModelSpec> {
        val json = JSONObject(text)
        require(json.getInt("schemaVersion") == 1) { "不支持的 LLM 清单版本" }
        val models = json.getJSONArray("models")
        require(models.length() in 1..8) { "LLM 清单数量异常" }
        return (0 until models.length()).map { LlmModelSpec.fromJson(models.getJSONObject(it)) }.also {
            require(it.map(LlmModelSpec::id).distinct().size == it.size) { "LLM 清单出现重复模型" }
        }
    }

    fun manifest(spec: LlmModelSpec) = JSONObject().put("schemaVersion", 1)
        .put("models", JSONArray().put(spec.toJson())).toString()
}

enum class LlmMessageStatus { Complete, Streaming, Cancelled, Interrupted, MaxTokens, Failed }

data class LlmCitation(
    val docName: String,
    val chunkIndex: Int,
    val snippet: String,
    val score: Float
) {
    fun toJson() = JSONObject().apply {
        put("docName", docName)
        put("chunkIndex", chunkIndex)
        put("snippet", snippet.take(400))
        put("score", score.toDouble())
    }

    companion object {
        fun fromJson(json: JSONObject) = LlmCitation(
            docName = json.optString("docName"),
            chunkIndex = json.optInt("chunkIndex"),
            snippet = json.optString("snippet"),
            score = json.optDouble("score", 0.0).toFloat()
        )
    }
}

data class LlmMessage(
    val id: String,
    val role: String,
    val content: String,
    val reasoning: String = "",
    val status: LlmMessageStatus = LlmMessageStatus.Complete,
    val createdAt: Long = System.currentTimeMillis(),
    val citations: List<LlmCitation> = emptyList(),
    val imagePath: String? = null
) {
    init { require(role == "user" || role == "assistant") { "不支持的对话角色" } }

    fun contextContent(): String = if (role == "assistant") content else content

    fun toJson() = JSONObject().apply {
        put("id", id); put("role", role); put("content", content); put("reasoning", reasoning)
        put("status", status.name); put("createdAt", createdAt)
        if (citations.isNotEmpty()) {
            put("citations", JSONArray().apply { citations.forEach { put(it.toJson()) } })
        }
        if (!imagePath.isNullOrBlank()) {
            put("imagePath", imagePath)
        }
    }

    companion object {
        fun fromJson(json: JSONObject) = LlmMessage(
            id = json.getString("id"), role = json.getString("role"), content = json.getString("content"),
            reasoning = json.optString("reasoning"),
            status = runCatching { LlmMessageStatus.valueOf(json.optString("status")) }
                .getOrDefault(LlmMessageStatus.Complete),
            createdAt = json.optLong("createdAt"),
            citations = json.optJSONArray("citations")?.let { arr ->
                (0 until arr.length()).map { LlmCitation.fromJson(arr.getJSONObject(it)) }
            }.orEmpty(),
            imagePath = json.optString("imagePath").takeIf { it.isNotBlank() }
        )
    }
}

data class SystemPromptPreset(
    val id: String,
    val prompt: String
)

data class LlmConversation(
    val id: String,
    val title: String,
    val modelId: String,
    val thinking: Boolean = false,
    val messages: List<LlmMessage> = emptyList(),
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
    /** Optional per-conversation system prompt overriding the global default in Settings. */
    val systemPrompt: String? = null,
    val pinned: Boolean = false
) {
    init {
        require(id.matches(Regex("[A-Za-z0-9_-]{1,128}"))) { "会话 ID 无效" }
        require(title.length <= 120 && modelId.matches(Regex("[A-Za-z0-9_.:-]{1,120}"))) { "会话信息无效" }
        require(systemPrompt == null || systemPrompt.length <= MAX_SYSTEM_PROMPT_CHARS) { "系统提示词过长" }
        require(messages.size <= 500 && messages.all { it.content.length + it.reasoning.length <= 1_000_000 }) {
            "会话内容超出存储上限"
        }
    }

    fun effectiveSystemPrompt(globalSystemPrompt: String = SYSTEM_PROMPT): String =
        systemPrompt?.trim()?.takeIf { it.isNotBlank() }
            ?: globalSystemPrompt.trim().ifBlank { SYSTEM_PROMPT }

    fun modelMessages(globalSystemPrompt: String = SYSTEM_PROMPT): List<Pair<String, String>> = buildList {
        add("system" to effectiveSystemPrompt(globalSystemPrompt))
        val usable = messages.filter { it.status != LlmMessageStatus.Failed && it.content.isNotBlank() }
        usable.forEachIndexed { index, message ->
            if (message.role == "user") {
                val answer = usable.getOrNull(index + 1)
                if (answer?.role == "assistant") {
                    add("user" to message.content)
                    add("assistant" to answer.contextContent())
                } else if (index == usable.lastIndex) {
                    add("user" to message.content)
                }
            }
        }
    }

    fun toJson() = JSONObject().apply {
        put("id", id); put("title", title); put("modelId", modelId); put("thinking", thinking)
        put("createdAt", createdAt); put("updatedAt", updatedAt)
        if (!systemPrompt.isNullOrBlank()) put("systemPrompt", systemPrompt)
        if (pinned) put("pinned", true)
        put("messages", JSONArray().apply { messages.forEach { put(it.toJson()) } })
    }

    companion object {
        const val MAX_SYSTEM_PROMPT_CHARS = 4_000
        const val SYSTEM_PROMPT = "You are a helpful assistant. Answer in the user's language. Be accurate and concise."

        val PRESETS: List<SystemPromptPreset> = listOf(
            SystemPromptPreset("default", SYSTEM_PROMPT),
            SystemPromptPreset(
                "concise",
                "请用用户的语言直接给出结论和关键要点，避免客套话和冗余铺垫。"
            ),
            SystemPromptPreset(
                "translator",
                "你是专业翻译与文字润色助手。请准确自然地在中文、英文及其他语言之间互译，保留原意、语气与专业术语，不要擅自扩写。"
            ),
            SystemPromptPreset(
                "coding",
                "你是严谨的软件工程助手。先简明说明思路，再给出清晰、可维护的代码实现，并指出关键边界条件或潜在风险。"
            ),
            SystemPromptPreset(
                "analyst",
                "请结构化拆解问题，清楚区分确定事实与推测假设，客观对比各方案的利弊与权衡。"
            )
        )

        fun fromJson(json: JSONObject) = LlmConversation(
            id = json.getString("id"), title = json.optString("title", "新对话"),
            modelId = json.getString("modelId"), thinking = json.optBoolean("thinking"),
            messages = (json.optJSONArray("messages") ?: JSONArray()).let { array ->
                (0 until array.length()).map { LlmMessage.fromJson(array.getJSONObject(it)) }
            },
            createdAt = json.optLong("createdAt"), updatedAt = json.optLong("updatedAt"),
            systemPrompt = json.optString("systemPrompt").takeIf { it.isNotBlank() }?.take(MAX_SYSTEM_PROMPT_CHARS),
            pinned = json.optBoolean("pinned", false)
        )
    }
}

fun splitReasoning(raw: String, thinking: Boolean = false): Pair<String, String> {
    val marker = raw.indexOf("<think>")
    if (marker < 0 && !thinking) return raw to ""
    val tagStart = if (marker >= 0) marker else 0
    val reasoningStart = if (marker >= 0) marker + 7 else 0
    val end = raw.indexOf("</think>", reasoningStart)
    val reasoning = raw.substring(reasoningStart, if (end >= 0) end else raw.length).trim()
    val content = if (end >= 0) raw.removeRange(tagStart, end + 8) else raw.substring(0, tagStart)
    return content.trim() to reasoning
}
