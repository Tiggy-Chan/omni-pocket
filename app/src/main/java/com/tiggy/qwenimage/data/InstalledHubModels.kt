package com.tiggy.qwenimage.data

import android.content.Context
import android.os.StatFs
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import kotlin.coroutines.coroutineContext

enum class HubModelType(val wire: String, val label: String) {
    GgufChat("gguf_chat", "GGUF 对话"),
    MnnChat("mnn_chat", "MNN 对话"),
    DecisionGguf("decision_gguf", "决策模型"),
    SdImage("sd_image", "图像模型"),
    VideoWan("video_wan", "视频模型"),
    MusicAudio("music_audio", "音乐模型"),
    SpeechTts("speech_tts", "语音模型"),
    SpeechAsr("speech_asr", "转写模型"),
    SpeechS2S("speech_s2s", "语音通话"),
    DocumentOcr("document_ocr", "文档 OCR"),
    ImageUpscaler("image_upscaler", "图像超分"),
    ImageMatting("image_matting", "智能抠图"),
    Embedding("embedding", "向量嵌入");

    companion object {
        fun fromWire(value: String): HubModelType? = entries.firstOrNull { it.wire == value }
    }
}

data class InstalledHubFile(
    val path: String,
    val size: Long,
    val sha256: String?,
    /** When non-null, file lives under models/hub/_companions/<sharedKey> and is shared across models. */
    val sharedKey: String? = null
) {
    fun toJson() = JSONObject().apply {
        put("path", path)
        put("size", size)
        if (!sha256.isNullOrBlank()) put("sha256", sha256)
        if (!sharedKey.isNullOrBlank()) put("sharedKey", sharedKey)
    }

    companion object {
        fun fromJson(o: JSONObject) = InstalledHubFile(
            path = o.getString("path"),
            size = o.getLong("size"),
            sha256 = o.optString("sha256").takeIf { it.isNotBlank() },
            sharedKey = o.optString("sharedKey").takeIf { it.isNotBlank() }
        )
    }
}

data class InstalledHubModel(
    val id: String,
    val name: String,
    val repo: String,
    val revision: String,
    val type: HubModelType,
    val entryFile: String,
    val files: List<InstalledHubFile>,
    val totalBytes: Long,
    val quantTag: String? = null,
    val installedAt: Long = System.currentTimeMillis(),
    val metadata: Map<String, String> = emptyMap(),
    /** Non-null when mounted zero-copy from a user-managed external shared directory. */
    val externalRoot: String? = null
) {
    val isLinkedExternal: Boolean get() = !externalRoot.isNullOrBlank()

    fun toJson() = JSONObject().apply {
        put("id", id)
        put("name", name)
        put("repo", repo)
        put("revision", revision)
        put("type", type.wire)
        put("entryFile", entryFile)
        put("totalBytes", totalBytes)
        if (!quantTag.isNullOrBlank()) put("quantTag", quantTag)
        put("installedAt", installedAt)
        if (!externalRoot.isNullOrBlank()) put("externalRoot", externalRoot)
        if (metadata.isNotEmpty()) {
            put("metadata", JSONObject().apply { metadata.forEach { (k, v) -> put(k, v) } })
        }
        put("files", JSONArray().apply { files.forEach { put(it.toJson()) } })
    }

    companion object {
        fun fromJson(o: JSONObject): InstalledHubModel? {
            val type = HubModelType.fromWire(o.optString("type")) ?: return null
            val filesArr = o.optJSONArray("files") ?: return null
            val files = (0 until filesArr.length()).map { InstalledHubFile.fromJson(filesArr.getJSONObject(it)) }
            val metaObj = o.optJSONObject("metadata")
            val metadata = buildMap {
                if (metaObj != null) {
                    val keys = metaObj.keys()
                    while (keys.hasNext()) {
                        val k = keys.next()
                        val v = metaObj.optString(k)
                        if (v.isNotBlank()) put(k, v)
                    }
                }
            }
            return InstalledHubModel(
                id = o.getString("id"),
                name = o.getString("name"),
                repo = o.getString("repo"),
                revision = o.optString("revision", "main"),
                type = type,
                entryFile = o.getString("entryFile"),
                files = files,
                totalBytes = o.optLong("totalBytes", files.sumOf { it.size }),
                quantTag = o.optString("quantTag").takeIf { it.isNotBlank() },
                installedAt = o.optLong("installedAt"),
                metadata = metadata,
                externalRoot = o.optString("externalRoot").takeIf { it.isNotBlank() }
            )
        }
    }
}

data class ExternalScanResult(
    val scannedDirs: Int,
    val mountedModels: Int,
    val newlyAdded: Int,
    val removedStale: Int
)

/** Manages custom models downloaded from Hugging Face / hf-mirror and zero-copy mounted external models. */
class InstalledHubModelsRepository(private val context: Context) {
    private val storageConfig: ModelStorageConfig = ModelStorageConfig.get(context)
    private val modelsBase: File get() = storageConfig.activeModelsRoot()
    private val legacyModelsBase: File get() = storageConfig.defaultModelsRoot()
    val root: File get() = File(modelsBase, "hub")
    private val legacyRoot: File get() = File(legacyModelsBase, "hub")
    val companionsDir: File get() = File(root, "_companions")
    private val legacyCompanionsDir: File get() = File(legacyRoot, "_companions")
    private val registryFile: File get() = File(root, "registry.json")
    private val legacyRegistryFile: File get() = File(legacyRoot, "registry.json")
    private val lock = Any()
    private val _models = MutableStateFlow<List<InstalledHubModel>>(emptyList())
    val models: StateFlow<List<InstalledHubModel>> = _models.asStateFlow()

    init {
        refresh()
    }

    fun refresh(): List<InstalledHubModel> = synchronized(lock) {
        val loaded = readAllRegistries().filter { isPresent(it) }
        _models.value = loaded
        loaded
    }

    fun listByType(type: HubModelType): List<InstalledHubModel> = _models.value.filter { it.type == type }

    fun find(id: String): InstalledHubModel? = _models.value.firstOrNull { it.id == id }

    fun modelDir(id: String): File {
        require(id.matches(Regex("[A-Za-z0-9_.-]{1,120}"))) { "模型 ID 无效" }
        val inActive = File(root, id)
        if (inActive.isDirectory) return inActive
        val inLegacy = File(legacyRoot, id)
        if (inLegacy.isDirectory) return inLegacy
        return inActive
    }

    fun modelBaseDir(model: InstalledHubModel): File =
        model.externalRoot?.takeIf { it.isNotBlank() }?.let(::File) ?: modelDir(model.id)

    fun entryFile(model: InstalledHubModel): File = safeChild(modelBaseDir(model), model.entryFile)

    /** Resolves a companion file stored in active/legacy _companions/, built-in folders, or linked shared dirs. */
    fun companionFile(sharedKey: String): File {
        require(ModelManifest.validPath(sharedKey)) { "非法共享组件路径：$sharedKey" }
        val inCompanions = safeChild(companionsDir, sharedKey)
        if (inCompanions.isFile) return inCompanions
        val inLegacyCompanions = safeChild(legacyCompanionsDir, sharedKey)
        if (inLegacyCompanions.isFile) return inLegacyCompanions
        val builtInFallback = builtInCompanionFallback(sharedKey)
        if (builtInFallback != null && builtInFallback.isFile) return builtInFallback
        val baseName = sharedKey.substringAfterLast('/')
        for (dir in storageConfig.activeLinkedDirectories()) {
            findFileByNameShallow(dir, baseName, maxDepth = 2)?.let { return it }
        }
        return inCompanions
    }

    fun resolveFile(model: InstalledHubModel, file: InstalledHubFile): File =
        if (!file.sharedKey.isNullOrBlank()) companionFile(file.sharedKey)
        else safeChild(modelBaseDir(model), file.path)

    /** Resolves an optional metadata companion key (e.g. "llmCompanion", "vaeCompanion", "t5Companion", "taeCompanion"). */
    fun resolveCompanionByMeta(model: InstalledHubModel, metaKey: String): File? {
        val sharedKey = model.metadata[metaKey]?.takeIf { it.isNotBlank() } ?: return null
        return companionFile(sharedKey).takeIf { it.isFile }
    }

    /** Resolves an optional multimodal vision projector (`mmproj*.gguf`) attached to a GGUF chat model. */
    fun mmprojFile(model: InstalledHubModel): File? {
        val baseDir = runCatching { modelBaseDir(model) }.getOrNull()
        val metaPath = model.metadata["mmprojFile"]?.takeIf { it.isNotBlank() }
        if (metaPath != null) {
            val matched = model.files.firstOrNull { it.path == metaPath || it.sharedKey == metaPath }
            if (matched != null) {
                runCatching { resolveFile(model, matched) }.getOrNull()?.takeIf { it.isFile }?.let { return it }
            }
            if (baseDir != null) {
                runCatching { safeChild(baseDir, metaPath) }.getOrNull()?.takeIf { it.isFile }?.let { return it }
            }
            runCatching { companionFile(metaPath) }.getOrNull()?.takeIf { it.isFile }?.let { return it }
        }
        // Fallback: detect any companion or local mmproj file already inside this model directory.
        model.files.firstOrNull {
            it.path.lowercase(java.util.Locale.ROOT).contains("mmproj") && it.path.endsWith(".gguf", ignoreCase = true)
        }?.let { f ->
            runCatching { resolveFile(model, f) }.getOrNull()?.takeIf { it.isFile }?.let { return it }
        }
        return baseDir?.listFiles()?.firstOrNull {
            it.isFile && it.name.lowercase(java.util.Locale.ROOT).contains("mmproj") && it.name.endsWith(".gguf", ignoreCase = true)
        }
    }

    fun hasVisionMmproj(model: InstalledHubModel): Boolean = mmprojFile(model) != null

    /** Updates an installed GGUF chat model to bind a newly copied local mmproj file inside its directory. */
    fun bindMmprojToModel(modelId: String, mmprojFileName: String, fileSize: Long): InstalledHubModel = synchronized(lock) {
        val existing = readAllRegistries()
        val current = existing.firstOrNull { it.id == modelId }
            ?: error("目标对话模型不存在")
        require(ModelManifest.validPath(mmprojFileName)) { "非法 mmproj 文件名：$mmprojFileName" }
        val filteredFiles = current.files.filterNot {
            it.path == mmprojFileName || it.path == current.metadata["mmprojFile"]
        }
        val nextFiles = filteredFiles + InstalledHubFile(path = mmprojFileName, size = fileSize, sha256 = null)
        val updated = current.copy(
            files = nextFiles,
            totalBytes = nextFiles.sumOf { it.size },
            installedAt = System.currentTimeMillis(),
            metadata = current.metadata + ("mmprojFile" to mmprojFileName)
        )
        val nextActive = readRegistryFrom(registryFile).filterNot { it.id == modelId } + updated
        writeRegistryTo(registryFile, nextActive)
        if (!sameFilePath(registryFile, legacyRegistryFile)) {
            val legacy = readRegistryFrom(legacyRegistryFile)
            if (legacy.any { it.id == modelId }) {
                writeRegistryTo(legacyRegistryFile, legacy.map { if (it.id == modelId) updated else it })
            }
        }
        _models.value = readAllRegistries().filter { isPresent(it) }
        updated
    }

    fun isPresent(model: InstalledHubModel): Boolean {
        val dir = runCatching { modelBaseDir(model) }.getOrNull() ?: return false
        if (!dir.isDirectory) return false
        return model.files.all { file ->
            val target = runCatching {
                if (!file.sharedKey.isNullOrBlank()) companionFile(file.sharedKey)
                else safeChild(dir, file.path)
            }.getOrNull() ?: return@all false
            target.isFile && (file.size <= 0L || model.isLinkedExternal || target.length() == file.size)
        }
    }

    private fun builtInCompanionFallback(sharedKey: String): File? {
        val rel = when (sharedKey) {
            "umt5-xxl-encoder-Q3_K_S.gguf" -> "wan22_turbo/umt5-xxl-encoder-Q3_K_S.gguf"
            "taew2_2.safetensors" -> "wan22_turbo/taew2_2.safetensors"
            else -> return null
        }
        for (base in storageConfig.allManagedModelsRoots()) {
            val f = File(base, rel)
            if (f.isFile) return f
        }
        return null
    }

    suspend fun downloadOption(
        option: HfRepoOption,
        hubSettings: HubSettings,
        onProgress: (file: String, downloaded: Long, total: Long) -> Unit
    ): InstalledHubModel = withContext(Dispatchers.IO) {
        require(option.splitWarning == null) { option.splitWarning ?: "暂不支持该文件" }
        require(option.files.isNotEmpty()) { "没有可下载的文件" }
        check(root.isDirectory || root.mkdirs()) { "无法创建模型目录" }
        check(companionsDir.isDirectory || companionsDir.mkdirs()) { "无法创建共享组件目录" }
        val staging = File(root, ".${option.id}.downloading")
        check(staging.isDirectory || staging.mkdirs()) { "无法创建暂存目录" }
        val opContext = coroutineContext

        onProgress("检查本地已有文件…", 0L, option.totalBytes.coerceAtLeast(1L))
        val remaining = option.files.sumOf { file ->
            val existingCompanion = file.sharedCompanionKey?.let { key ->
                companionFile(key).takeIf { it.isFile && (file.size <= 0L || it.length() == file.size) }
            }
            if (existingCompanion != null) return@sumOf 0L
            val target = if (file.sharedCompanionKey != null) safeChild(companionsDir, file.sharedCompanionKey)
            else safeChild(staging, file.path)
            val part = File(target.path + ".part")
            when {
                target.isFile && (file.size <= 0L || target.length() == file.size) -> 0L
                part.isFile && (file.size <= 0L || part.length() <= file.size) -> (file.size - part.length()).coerceAtLeast(0L)
                else -> file.size.coerceAtLeast(0L)
            }
        }
        val available = StatFs(staging.path).availableBytes
        check(available >= remaining + RESERVE_BYTES) {
            "空间不足，请至少预留 ${String.format(java.util.Locale.US, "%.2f", (remaining + RESERVE_BYTES) / 1_000_000_000.0)} GB 可用空间"
        }

        val total = option.totalBytes.coerceAtLeast(1L)
        var completed = 0L
        val installedFiles = mutableListOf<InstalledHubFile>()

        for (file in option.files) {
            opContext.ensureActive()
            val sharedKey = file.sharedCompanionKey
            val expectedSize = file.size.takeIf { it > 0L }

            if (sharedKey != null) {
                val reused = builtInCompanionFallback(sharedKey)?.takeIf {
                    it.isFile && (expectedSize == null || it.length() == expectedSize)
                }
                val companionTarget = safeChild(companionsDir, sharedKey)
                val readyFile = when {
                    reused != null -> reused
                    companionTarget.isFile && (expectedSize == null || companionTarget.length() == expectedSize) -> companionTarget
                    else -> null
                }
                if (readyFile != null) {
                    val actualSize = readyFile.length()
                    installedFiles += InstalledHubFile(file.path, actualSize, file.sha256, sharedKey)
                    completed += actualSize
                    onProgress("复用组件 ${sharedKey.substringAfterLast('/')}", completed, total.coerceAtLeast(completed))
                    continue
                }
                companionTarget.parentFile?.let { check(it.isDirectory || it.mkdirs()) { "无法创建组件子目录" } }
                val part = File(companionTarget.path + ".part")
                val srcRepo = file.sourceRepo ?: option.repo
                val srcRev = file.sourceRevision ?: option.revision
                val url = HubUrlRewriter.resolveFileUrl(srcRepo, srcRev, file.path, hubSettings)
                val finalBytes = ResumableHttpDownloader.download(
                    url = url,
                    part = part,
                    expectedSize = expectedSize,
                    operation = opContext,
                    hubSettings = hubSettings
                ) { done, _ ->
                    onProgress(sharedKey.substringAfterLast('/'), completed + done, total)
                }
                if (file.sha256 != null) {
                    onProgress("校验 ${sharedKey.substringAfterLast('/')}", completed + finalBytes, total)
                    val actualHash = ResumableHttpDownloader.sha256(part, opContext)
                    if (actualHash != file.sha256) {
                        part.delete()
                        error("${sharedKey} SHA-256 校验失败，请重试")
                    }
                }
                if (companionTarget.exists()) check(companionTarget.delete()) { "无法覆盖旧组件" }
                check(part.renameTo(companionTarget)) { "无法保存 $sharedKey" }
                val actualSize = companionTarget.length()
                installedFiles += InstalledHubFile(file.path, actualSize, file.sha256, sharedKey)
                completed += actualSize
                onProgress(sharedKey.substringAfterLast('/'), completed, total.coerceAtLeast(completed))
                continue
            }

            val target = safeChild(staging, file.path)
            target.parentFile?.let { check(it.isDirectory || it.mkdirs()) { "无法创建子目录" } }
            val alreadyGood = target.isFile && (expectedSize == null || target.length() == expectedSize) &&
                (file.sha256 == null || ResumableHttpDownloader.sha256(target, opContext) == file.sha256)
            if (!alreadyGood) {
                val part = File(target.path + ".part")
                val srcRepo = file.sourceRepo ?: option.repo
                val srcRev = file.sourceRevision ?: option.revision
                val url = HubUrlRewriter.resolveFileUrl(srcRepo, srcRev, file.path, hubSettings)
                val finalBytes = ResumableHttpDownloader.download(
                    url = url,
                    part = part,
                    expectedSize = expectedSize,
                    operation = opContext,
                    hubSettings = hubSettings
                ) { done, _ ->
                    onProgress(file.path.substringAfterLast('/'), completed + done, total)
                }
                if (file.sha256 != null) {
                    onProgress("校验 ${file.path.substringAfterLast('/')}", completed + finalBytes, total)
                    val actualHash = ResumableHttpDownloader.sha256(part, opContext)
                    if (actualHash != file.sha256) {
                        part.delete()
                        error("${file.path} SHA-256 校验失败，请重试")
                    }
                }
                if (target.exists()) check(target.delete()) { "无法覆盖旧文件" }
                check(part.renameTo(target)) { "无法保存 ${file.path}" }
            }
            val actualSize = target.length()
            installedFiles += InstalledHubFile(file.path, actualSize, file.sha256)
            completed += actualSize
            onProgress(file.path.substringAfterLast('/'), completed, total.coerceAtLeast(completed))
        }

        val displayName = when (option.type) {
            HubModelType.MnnChat -> option.repo.substringAfter('/')
            HubModelType.MusicAudio, HubModelType.SpeechTts -> option.label.take(80)
            else -> "${option.repo.substringAfter('/')} · ${option.quantTag ?: option.entryFile.substringAfterLast('/')}"
        }
        val record = InstalledHubModel(
            id = option.id,
            name = displayName.take(80),
            repo = option.repo,
            revision = option.revision,
            type = option.type,
            entryFile = option.entryFile,
            files = installedFiles,
            totalBytes = installedFiles.sumOf { it.size },
            quantTag = option.quantTag,
            installedAt = System.currentTimeMillis(),
            metadata = option.metadata
        )
        commitStagedModel(staging, record)
    }

    internal fun commitStagedModel(staging: File, record: InstalledHubModel): InstalledHubModel {
        val targetDir = File(root, record.id)
        val backupDir = File(root, ".${record.id}.backup")
        if (backupDir.exists()) backupDir.deleteRecursively()
        if (targetDir.exists()) check(targetDir.renameTo(backupDir)) { "无法备份旧模型" }
        if (!staging.renameTo(targetDir)) {
            if (backupDir.exists()) backupDir.renameTo(targetDir)
            error("无法启用已导入/下载的模型")
        }
        backupDir.deleteRecursively()
        synchronized(lock) {
            val next = readRegistryFrom(registryFile).filterNot { it.id == record.id } + record
            writeRegistryTo(registryFile, next)
            _models.value = readAllRegistries().filter { isPresent(it) }
        }
        return record
    }

    /**
     * Scans all configured external shared folders and mounts compatible `.gguf` / `.safetensors` /
     * `.ckpt` / MNN directories zero-copy (without duplicating gigabytes of weights).
     */
    suspend fun scanAndMountLinkedDirectories(): ExternalScanResult = withContext(Dispatchers.IO) {
        val linkedDirs = storageConfig.activeLinkedDirectories()
        val managedCanonicals = storageConfig.allManagedModelsRoots().mapNotNull {
            runCatching { it.canonicalPath }.getOrNull()
        }
        val discovered = mutableListOf<InstalledHubModel>()
        val seenIds = mutableSetOf<String>()

        for (dir in linkedDirs) {
            coroutineContext.ensureActive()
            scanExternalDir(dir, managedCanonicals, discovered, seenIds, depth = 0)
        }

        synchronized(lock) {
            val existing = readRegistryFrom(registryFile)
            val kept = existing.filterNot { it.isLinkedExternal }
            val prevLinkedIds = existing.filter { it.isLinkedExternal }.map { it.id }.toSet()
            val nextLinkedIds = discovered.map { it.id }.toSet()
            val newlyAdded = (nextLinkedIds - prevLinkedIds).size
            val removedStale = (prevLinkedIds - nextLinkedIds).size
            val next = kept + discovered
            writeRegistryTo(registryFile, next)
            if (!sameFilePath(registryFile, legacyRegistryFile)) {
                val legacy = readRegistryFrom(legacyRegistryFile)
                if (legacy.any { it.isLinkedExternal }) {
                    writeRegistryTo(legacyRegistryFile, legacy.filterNot { it.isLinkedExternal })
                }
            }
            _models.value = readAllRegistries().filter { isPresent(it) }
            ExternalScanResult(
                scannedDirs = linkedDirs.size,
                mountedModels = discovered.size,
                newlyAdded = newlyAdded,
                removedStale = removedStale
            )
        }
    }

    private fun scanExternalDir(
        dir: File,
        managedCanonicals: List<String>,
        out: MutableList<InstalledHubModel>,
        seenIds: MutableSet<String>,
        depth: Int
    ) {
        if (depth > 3 || !dir.isDirectory || !dir.canRead()) return
        val canonical = runCatching { dir.canonicalPath }.getOrNull() ?: return
        if (managedCanonicals.any { canonical == it || canonical.startsWith("$it${File.separator}") }) return

        val children = dir.listFiles()?.filterNot { it.name.startsWith(".") }.orEmpty()
        val regularFiles = children.filter { it.isFile }
        val namesLower = regularFiles.associateBy { it.name.lowercase(java.util.Locale.ROOT) }

        // 1. Check if this folder is an MNN LLM model package
        val mnnCfg = namesLower["config.json"] ?: namesLower["llm_config.json"]
        val hasMnnGraph = regularFiles.any { it.name.endsWith(".mnn", ignoreCase = true) }
        val hasMnnWeight = regularFiles.any { it.name.endsWith(".mnn.weight", ignoreCase = true) }
        if (mnnCfg != null && hasMnnGraph && hasMnnWeight) {
            val id = makeExternalModelId("mnn", canonical)
            if (seenIds.add(id)) {
                val mnnFiles = regularFiles.map { InstalledHubFile(it.name, it.length(), sha256 = null) }
                out += InstalledHubModel(
                    id = id,
                    name = dir.name.take(80),
                    repo = EXTERNAL_LINK_REPO_TAG,
                    revision = "linked",
                    type = HubModelType.MnnChat,
                    entryFile = mnnCfg.name,
                    files = mnnFiles,
                    totalBytes = mnnFiles.sumOf { it.size },
                    quantTag = GgufHeaderParser.extractQuantTag(dir.name) ?: "MNN",
                    installedAt = mnnCfg.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis(),
                    externalRoot = canonical
                )
            }
            return
        }

        // 2. Scan single-file GGUF / safetensors / ckpt weights in this directory
        val siblingMmproj = regularFiles.firstOrNull {
            val low = it.name.lowercase(java.util.Locale.ROOT)
            low.contains("mmproj") && low.endsWith(".gguf")
        }
        for (file in regularFiles) {
            val lower = file.name.lowercase(java.util.Locale.ROOT)
            val ext = lower.substringAfterLast('.', "")
            if (ext !in setOf("gguf", "safetensors", "ckpt", "pth", "onnx")) continue
            if (lower.endsWith(".part") || lower.endsWith(".importing")) continue
            if (lower.contains("mmproj") || lower.contains("imatrix")) continue
            if (SPLIT_PART_REGEX.containsMatchIn(file.name)) continue
            if (file.length() < MIN_EXTERNAL_MODEL_BYTES) continue

            val header = if (ext == "gguf") {
                runCatching { file.inputStream().use { GgufHeaderParser.parse(it) } }.getOrNull()
            } else null
            if (ext == "gguf" && header == null) continue

            val classified = GgufHeaderParser.classifyFile(file.name, header)
            if (classified.isMmproj || classified.companionSharedKey != null) continue

            val id = makeExternalModelId(classified.suggestedType.wire, file.canonicalPath)
            if (!seenIds.add(id)) continue

            val pairMmproj = if (classified.suggestedType in setOf(
                    HubModelType.GgufChat,
                    HubModelType.DocumentOcr,
                    HubModelType.SpeechS2S
                )
            ) siblingMmproj else null
            val pairPhononVoice = if (classified.suggestedType == HubModelType.SpeechTts &&
                classified.metadata["family"] == SpeechFamily.GradiumPhonon.wire
            ) {
                namesLower["default-voice.safetensors"]
            } else null
            val files = buildList {
                add(InstalledHubFile(file.name, file.length(), sha256 = null))
                if (pairMmproj != null) {
                    add(InstalledHubFile(pairMmproj.name, pairMmproj.length(), sha256 = null))
                }
                if (pairPhononVoice != null) {
                    add(InstalledHubFile(pairPhononVoice.name, pairPhononVoice.length(), sha256 = null))
                }
            }
            val meta = buildMap {
                putAll(classified.metadata)
                if (pairMmproj != null) put("mmprojFile", pairMmproj.name)
            }
            out += InstalledHubModel(
                id = id,
                name = classified.displayName.take(80),
                repo = EXTERNAL_LINK_REPO_TAG,
                revision = "linked",
                type = classified.suggestedType,
                entryFile = file.name,
                files = files,
                totalBytes = files.sumOf { it.size },
                quantTag = classified.quantTag,
                installedAt = file.lastModified().takeIf { it > 0L } ?: System.currentTimeMillis(),
                metadata = meta,
                externalRoot = canonical
            )
        }

        // 3. Recurse into subdirectories
        children.filter { it.isDirectory }.forEach { sub ->
            scanExternalDir(sub, managedCanonicals, out, seenIds, depth + 1)
        }
    }

    fun delete(id: String) {
        synchronized(lock) {
            val existingAll = readAllRegistries()
            val removed = existingAll.firstOrNull { it.id == id }
            if (removed?.isLinkedExternal != true) {
                for (hubDir in listOf(root, legacyRoot).distinctBy { runCatching { it.canonicalPath }.getOrDefault(it.absolutePath) }) {
                    val dir = File(hubDir, id)
                    if (dir.exists()) check(dir.deleteRecursively()) { "无法删除模型文件" }
                    File(hubDir, ".$id.downloading").deleteRecursively()
                }
            }
            val activeNext = readRegistryFrom(registryFile).filterNot { it.id == id }
            writeRegistryTo(registryFile, activeNext)
            if (!sameFilePath(registryFile, legacyRegistryFile)) {
                val legacyExisting = readRegistryFrom(legacyRegistryFile)
                if (legacyExisting.any { it.id == id }) {
                    writeRegistryTo(legacyRegistryFile, legacyExisting.filterNot { it.id == id })
                }
            }
            val remainingAll = readAllRegistries()
            // Clean up any shared companion files no longer referenced by remaining managed hub models.
            if (removed != null && !removed.isLinkedExternal) {
                val stillUsed = remainingAll.flatMap { m -> m.files.mapNotNull { it.sharedKey } }.toSet()
                removed.files.mapNotNull { it.sharedKey }.filterNot { it in stillUsed }.forEach { orphan ->
                    runCatching { safeChild(companionsDir, orphan).delete() }
                    runCatching { safeChild(legacyCompanionsDir, orphan).delete() }
                }
            }
            _models.value = remainingAll.filter { isPresent(it) }
        }
    }

    private fun readAllRegistries(): List<InstalledHubModel> {
        val active = readRegistryFrom(registryFile)
        if (sameFilePath(registryFile, legacyRegistryFile)) return active
        val activeIds = active.map { it.id }.toSet()
        val legacy = readRegistryFrom(legacyRegistryFile).filterNot { it.id in activeIds }
        return active + legacy
    }

    private fun readRegistryFrom(file: File): List<InstalledHubModel> = runCatching {
        if (!file.isFile) return emptyList()
        val json = JSONObject(file.readText())
        val array = json.optJSONArray("models") ?: return emptyList()
        (0 until array.length()).mapNotNull { InstalledHubModel.fromJson(array.getJSONObject(it)) }
    }.getOrDefault(emptyList())

    private fun writeRegistryTo(file: File, models: List<InstalledHubModel>) {
        val parent = file.parentFile ?: return
        if (!parent.isDirectory) parent.mkdirs()
        val json = JSONObject()
            .put("schemaVersion", 1)
            .put("models", JSONArray().apply { models.forEach { put(it.toJson()) } })
        val tmp = File(parent, "${file.name}.tmp")
        tmp.writeText(json.toString(2))
        if (file.exists()) file.delete()
        check(tmp.renameTo(file)) { "无法保存自定义模型索引" }
    }

    private fun sameFilePath(a: File, b: File): Boolean =
        runCatching { a.canonicalPath == b.canonicalPath }.getOrDefault(a.absolutePath == b.absolutePath)

    private fun findFileByNameShallow(dir: File, targetName: String, maxDepth: Int): File? {
        if (maxDepth < 0 || !dir.isDirectory) return null
        val children = dir.listFiles().orEmpty()
        children.firstOrNull { it.isFile && it.name.equals(targetName, ignoreCase = true) }?.let { return it }
        if (maxDepth == 0) return null
        for (sub in children) {
            if (sub.isDirectory && !sub.name.startsWith(".")) {
                findFileByNameShallow(sub, targetName, maxDepth - 1)?.let { return it }
            }
        }
        return null
    }

    private fun makeExternalModelId(prefix: String, canonicalPath: String): String {
        val base = File(canonicalPath).nameWithoutExtension
            .lowercase(java.util.Locale.ROOT)
            .replace(Regex("[^a-z0-9_.-]+"), "-")
            .trim('-', '.')
            .ifBlank { "model" }
            .take(64)
        val hash = Integer.toHexString(canonicalPath.hashCode())
        return "ext-$prefix-$base-$hash".take(116)
    }

    private fun safeChild(base: File, relative: String): File {
        require(ModelManifest.validPath(relative)) { "非法路径：$relative" }
        val target = File(base, relative).canonicalFile
        require(target.path.startsWith(base.canonicalPath + File.separator)) { "越界路径：$relative" }
        return target
    }

    companion object {
        private const val RESERVE_BYTES = 512L * 1024 * 1024
        private const val MIN_EXTERNAL_MODEL_BYTES = 50L * 1024 * 1024
        private val SPLIT_PART_REGEX = Regex("-(?!00001-of-)\\d{5}-of-\\d{5}\\.gguf$", RegexOption.IGNORE_CASE)
        const val EXTERNAL_LINK_REPO_TAG = "linked"

        @Volatile private var instance: InstalledHubModelsRepository? = null

        fun get(context: Context): InstalledHubModelsRepository =
            instance ?: synchronized(this) {
                instance ?: InstalledHubModelsRepository(context.applicationContext).also { instance = it }
            }
    }
}
