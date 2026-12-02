package com.tiggy.qwenimage.data

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.DocumentsContract
import android.provider.Settings
import androidx.core.content.ContextCompat
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import java.io.File

enum class ModelStorageMode(val wire: String) {
    /** App-private external storage (`Android/data/<pkg>/files/models`) — zero permissions required. */
    Private("private"),

    /** Public shared folder (`/sdcard/Download/OmniPocket/models`) — survives uninstall & easy to share. */
    SharedDownload("shared_download"),

    /** User-chosen POSIX directory under shared storage. */
    Custom("custom");

    companion object {
        fun fromWire(raw: String?): ModelStorageMode =
            entries.firstOrNull { it.wire.equals(raw, ignoreCase = true) } ?: Private
    }
}

data class ModelStorageSettings(
    val mode: ModelStorageMode = ModelStorageMode.Private,
    val customPath: String = "",
    /** Additional external directories scanned in zero-copy mode (e.g. Nightmare / IRIDIS / Download folders). */
    val linkedDirs: List<String> = emptyList()
)

/**
 * Centralized model storage root resolver & zero-copy external shared directory registry.
 *
 * Keeps app-private storage as the zero-permission default while allowing power users to:
 * 1. Relocate newly downloaded models into `/sdcard/Download/OmniPocket/models` or any custom folder.
 * 2. Mount existing external model directories (shared with IRIDIS / Nightmare / Local Dream) without copying.
 */
class ModelStorageConfig private constructor(context: Context) {
    private val appContext = context.applicationContext
    private val prefs = appContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
    private val _settings = MutableStateFlow(loadSettings())
    val settings: StateFlow<ModelStorageSettings> = _settings.asStateFlow()

    fun current(): ModelStorageSettings = _settings.value

    fun update(transform: (ModelStorageSettings) -> ModelStorageSettings): ModelStorageSettings {
        val next = transform(_settings.value).let { s ->
            s.copy(
                customPath = sanitizeAbsolutePath(s.customPath).orEmpty(),
                linkedDirs = s.linkedDirs.mapNotNull(::sanitizeAbsolutePath).distinct().take(MAX_LINKED_DIRS)
            )
        }
        saveSettings(next)
        _settings.value = next
        return next
    }

    fun defaultModelsRoot(): File =
        File(appContext.getExternalFilesDir(null) ?: appContext.filesDir, "models")

    fun sharedDownloadModelsRoot(): File =
        File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "OmniPocket/models")

    fun hasExternalStoragePermission(): Boolean = hasAllFilesAccess(appContext)

    /**
     * Resolves the active models root directory for writes/downloads.
     * Falls back safely to app-private storage if external storage permission has not been granted.
     */
    fun activeModelsRoot(): File {
        val cur = _settings.value
        if (cur.mode == ModelStorageMode.Private || !hasExternalStoragePermission()) {
            return defaultModelsRoot()
        }
        val target = when (cur.mode) {
            ModelStorageMode.Private -> defaultModelsRoot()
            ModelStorageMode.SharedDownload -> sharedDownloadModelsRoot()
            ModelStorageMode.Custom -> cur.customPath.takeIf { it.isNotBlank() }?.let(::File)
                ?: sharedDownloadModelsRoot()
        }
        if (target.isDirectory || target.mkdirs()) {
            return target
        }
        return defaultModelsRoot()
    }

    /**
     * Resolves a built-in modality subdirectory (e.g. `llm`, `wan22_turbo`, `yue2`, `moss_image`,
     * `qwen_image21_uc_q4km`) for reads: prefers active root when present, otherwise falls back
     * to app-private storage so models downloaded before switching directories stay immediately usable.
     */
    fun resolveModalityDirForRead(subPath: String): File {
        val active = File(activeModelsRoot(), subPath)
        val legacy = File(defaultModelsRoot(), subPath)
        if (active.canonicalPathEquals(legacy)) return active
        if (hasRegularFiles(active)) return active
        if (hasRegularFiles(legacy)) return legacy
        return active
    }

    /** Resolves a built-in modality subdirectory for new downloads (always targets active root). */
    fun resolveModalityDirForWrite(subPath: String): File = File(activeModelsRoot(), subPath)

    /** All roots that may currently hold Omni Pocket model files (active first, then legacy if different). */
    fun allManagedModelsRoots(): List<File> {
        val active = activeModelsRoot()
        val legacy = defaultModelsRoot()
        return if (active.canonicalPathEquals(legacy)) listOf(active) else listOf(active, legacy)
    }

    fun activeLinkedDirectories(): List<File> {
        if (!hasExternalStoragePermission()) return emptyList()
        return _settings.value.linkedDirs
            .map(::File)
            .filter { it.isDirectory && it.canRead() }
    }

    fun activeRootDisplayPath(): String = compactDisplayPath(activeModelsRoot().absolutePath)

    private fun loadSettings(): ModelStorageSettings {
        val mode = ModelStorageMode.fromWire(prefs.getString(KEY_MODE, null))
        val custom = sanitizeAbsolutePath(prefs.getString(KEY_CUSTOM_PATH, null)).orEmpty()
        val linked = runCatching {
            val raw = prefs.getString(KEY_LINKED_DIRS, null).orEmpty()
            if (raw.isBlank()) emptyList()
            else {
                val arr = JSONArray(raw)
                (0 until arr.length()).mapNotNull { sanitizeAbsolutePath(arr.optString(it)) }.distinct()
            }
        }.getOrDefault(emptyList())
        return ModelStorageSettings(mode = mode, customPath = custom, linkedDirs = linked)
    }

    private fun saveSettings(settings: ModelStorageSettings) {
        val linkedJson = JSONArray().apply { settings.linkedDirs.forEach { put(it) } }.toString()
        prefs.edit()
            .putString(KEY_MODE, settings.mode.wire)
            .putString(KEY_CUSTOM_PATH, settings.customPath)
            .putString(KEY_LINKED_DIRS, linkedJson)
            .apply()
    }

    companion object {
        private const val PREFS_NAME = "omni-model-storage"
        private const val KEY_MODE = "mode"
        private const val KEY_CUSTOM_PATH = "custom_path"
        private const val KEY_LINKED_DIRS = "linked_dirs"
        private const val MAX_LINKED_DIRS = 12

        @Volatile private var instance: ModelStorageConfig? = null

        fun get(context: Context): ModelStorageConfig =
            instance ?: synchronized(this) {
                instance ?: ModelStorageConfig(context.applicationContext).also { instance = it }
            }

        fun hasAllFilesAccess(context: Context): Boolean {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Environment.isExternalStorageManager()
            } else {
                ContextCompat.checkSelfPermission(context, Manifest.permission.READ_EXTERNAL_STORAGE) ==
                    PackageManager.PERMISSION_GRANTED
            }
        }

        fun buildAllFilesPermissionIntent(context: Context): Intent {
            return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) {
                Intent(
                    Settings.ACTION_MANAGE_APP_ALL_FILES_ACCESS_PERMISSION,
                    Uri.parse("package:${context.packageName}")
                )
            } else {
                Intent(
                    Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                    Uri.parse("package:${context.packageName}")
                )
            }
        }

        fun resolveTreeUriToPosixPath(treeUri: Uri): String? {
            val docId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull()
                ?: return null
            val primaryRoot = Environment.getExternalStorageDirectory().absolutePath
            return resolveDocumentTreeIdToPath(docId, primaryRoot)
        }

        /** Pure helper for converting Android ExternalStorageProvider tree document IDs to POSIX paths. */
        internal fun resolveDocumentTreeIdToPath(treeDocId: String, primaryStorageRoot: String): String? {
            val trimmed = treeDocId.trim()
            if (trimmed.isEmpty()) return null
            val sep = trimmed.indexOf(':')
            if (sep <= 0) return null
            val volume = trimmed.substring(0, sep)
            val relative = trimmed.substring(sep + 1).trim('/')
            if (relative.split('/').any { it == ".." }) return null
            val base = when {
                volume.equals("primary", ignoreCase = true) -> primaryStorageRoot.trimEnd('/')
                volume.equals("home", ignoreCase = true) -> "${primaryStorageRoot.trimEnd('/')}/Documents"
                volume.matches(Regex("[A-Za-z0-9_-]{2,32}")) -> "/storage/$volume"
                else -> return null
            }
            val combined = if (relative.isEmpty()) base else "$base/$relative"
            return sanitizeAbsolutePath(combined)
        }

        internal fun sanitizeAbsolutePath(raw: String?): String? {
            val trimmed = raw?.trim().orEmpty()
            if (trimmed.isEmpty() || !trimmed.startsWith("/")) return null
            val normalized = trimmed.replace(Regex("/+"), "/").trimEnd('/').ifEmpty { "/" }
            val segments = normalized.split('/')
            if (segments.any { it == ".." }) return null
            if (normalized == "/") return null
            return normalized
        }

        internal fun compactDisplayPath(absolutePath: String): String {
            return absolutePath
                .replace("/storage/emulated/0/", "内部存储/")
                .replace("/sdcard/", "内部存储/")
        }

        private fun File.canonicalPathEquals(other: File): Boolean =
            runCatching { canonicalPath == other.canonicalPath }.getOrDefault(absolutePath == other.absolutePath)

        private fun hasRegularFiles(dir: File): Boolean {
            if (!dir.isDirectory) return false
            return dir.listFiles().orEmpty().any { child ->
                (child.isFile && !child.name.startsWith(".")) ||
                    (child.isDirectory && !child.name.startsWith(".") && child.listFiles().orEmpty().isNotEmpty())
            }
        }
    }
}
