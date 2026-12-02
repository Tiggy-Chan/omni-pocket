package com.tiggy.qwenimage.data

import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ModelStorageConfigTest {
    @Test
    fun resolvesPrimaryExternalTreeDocumentIds() {
        assertEquals(
            "/storage/emulated/0/Download/OmniPocket",
            ModelStorageConfig.resolveDocumentTreeIdToPath("primary:Download/OmniPocket", "/storage/emulated/0")
        )
        assertEquals(
            "/storage/emulated/0",
            ModelStorageConfig.resolveDocumentTreeIdToPath("primary:", "/storage/emulated/0")
        )
        assertEquals(
            "/storage/emulated/0/Documents/Models",
            ModelStorageConfig.resolveDocumentTreeIdToPath("home:Models", "/storage/emulated/0")
        )
        assertEquals(
            "/storage/1234-ABCD/AI/GGUF",
            ModelStorageConfig.resolveDocumentTreeIdToPath("1234-ABCD:AI/GGUF", "/storage/emulated/0")
        )
    }

    @Test
    fun rejectsTraversalAndInvalidDocumentIds() {
        assertNull(ModelStorageConfig.resolveDocumentTreeIdToPath("primary:Download/../etc", "/storage/emulated/0"))
        assertNull(ModelStorageConfig.resolveDocumentTreeIdToPath("no-colon-id", "/storage/emulated/0"))
        assertNull(ModelStorageConfig.sanitizeAbsolutePath("/"))
        assertNull(ModelStorageConfig.sanitizeAbsolutePath("relative/path"))
        assertNull(ModelStorageConfig.sanitizeAbsolutePath("/storage/emulated/0/../root"))
    }

    @Test
    fun compactsDisplayPathCleanly() {
        assertEquals(
            "内部存储/Download/OmniPocket/models",
            ModelStorageConfig.compactDisplayPath("/storage/emulated/0/Download/OmniPocket/models")
        )
    }

    @Test
    fun installedHubModelRoundTripsExternalRoot() {
        val linked = InstalledHubModel(
            id = "ext-gguf-chat-qwen-1234",
            name = "Qwen3-4B · Q4_K_M",
            repo = InstalledHubModelsRepository.EXTERNAL_LINK_REPO_TAG,
            revision = "linked",
            type = HubModelType.GgufChat,
            entryFile = "Qwen3-4B-Q4_K_M.gguf",
            files = listOf(InstalledHubFile("Qwen3-4B-Q4_K_M.gguf", 2_500_000_000L, null)),
            totalBytes = 2_500_000_000L,
            quantTag = "Q4_K_M",
            externalRoot = "/storage/emulated/0/Download/Models"
        )
        assertTrue(linked.isLinkedExternal)
        val parsed = InstalledHubModel.fromJson(JSONObject(linked.toJson().toString()))!!
        assertTrue(parsed.isLinkedExternal)
        assertEquals("/storage/emulated/0/Download/Models", parsed.externalRoot)

        val managed = linked.copy(id = "hub-1", externalRoot = null)
        assertFalse(managed.isLinkedExternal)
        val parsedManaged = InstalledHubModel.fromJson(JSONObject(managed.toJson().toString()))!!
        assertFalse(parsedManaged.isLinkedExternal)
        assertNull(parsedManaged.externalRoot)
    }
}
