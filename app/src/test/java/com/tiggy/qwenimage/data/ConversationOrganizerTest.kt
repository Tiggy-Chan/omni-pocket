package com.tiggy.qwenimage.data

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class ConversationOrganizerTest {
    private val zone: ZoneId = ZoneId.of("UTC")
    private val nowMillis: Long = LocalDateTime.of(2026, 12, 5, 15, 0)
        .atZone(zone).toInstant().toEpochMilli()

    private fun ts(year: Int, month: Int, day: Int, hour: Int): Long =
        LocalDateTime.of(year, month, day, hour, 0).atZone(zone).toInstant().toEpochMilli()

    @Test
    fun groupsPinnedAndCalendarBucketsInOrder() {
        val pinnedOld = LlmConversation("p1", "重要备忘", "qwen35-0.8b", updatedAt = ts(2026, 10, 1, 10), pinned = true)
        val todayNew = LlmConversation("t1", "今天新会话", "qwen35-0.8b", updatedAt = ts(2026, 12, 5, 14))
        val todayEarlier = LlmConversation("t2", "今天早些", "qwen35-0.8b", updatedAt = ts(2026, 12, 5, 9))
        val yesterday = LlmConversation("y1", "昨天问题", "qwen35-0.8b", updatedAt = ts(2026, 12, 4, 20))
        val last7 = LlmConversation("w1", "三天前", "qwen35-0.8b", updatedAt = ts(2026, 12, 2, 12))
        val older = LlmConversation("o1", "上个月", "qwen35-0.8b", updatedAt = ts(2026, 11, 10, 8))

        val groups = ConversationOrganizer.organize(
            conversations = listOf(older, todayEarlier, pinnedOld, last7, yesterday, todayNew),
            nowMillis = nowMillis,
            zone = zone
        )

        assertEquals(
            listOf(
                ConversationTimeBucket.Pinned,
                ConversationTimeBucket.Today,
                ConversationTimeBucket.Yesterday,
                ConversationTimeBucket.Last7Days,
                ConversationTimeBucket.Older
            ),
            groups.map { it.bucket }
        )
        assertEquals(listOf("p1"), groups[0].entries.map { it.conversation.id })
        assertEquals(listOf("t1", "t2"), groups[1].entries.map { it.conversation.id })
        assertEquals(listOf("y1"), groups[2].entries.map { it.conversation.id })
        assertEquals(listOf("w1"), groups[3].entries.map { it.conversation.id })
        assertEquals(listOf("o1"), groups[4].entries.map { it.conversation.id })
    }

    @Test
    fun searchesTitleLocalizedDefaultAndMessageContentWithSnippet() {
        val byTitle = LlmConversation("c1", "Android 架构评审", "qwen35-0.8b", updatedAt = ts(2026, 12, 5, 13))
        val byBody = LlmConversation(
            id = "c2",
            title = "周末计划",
            modelId = "qwen35-0.8b",
            updatedAt = ts(2026, 12, 5, 11),
            messages = listOf(
                LlmMessage("u1", "user", "帮我对比一下 Vulkan 和 OpenCL 在移动端推理的差异"),
                LlmMessage("a1", "assistant", "在 Adreno GPU 上 Vulkan 通常对 GGUF 矩阵乘法更稳定。")
            )
        )
        val defaultTitled = LlmConversation("c3", "新对话", "qwen35-0.8b", updatedAt = ts(2026, 12, 5, 10))

        val titleHits = ConversationOrganizer.organize(listOf(byTitle, byBody, defaultTitled), query = "android", nowMillis = nowMillis, zone = zone)
        assertEquals(1, titleHits.size)
        assertEquals("c1", titleHits.single().entries.single().conversation.id)
        assertNull(titleHits.single().entries.single().matchSnippet)

        val bodyHits = ConversationOrganizer.organize(listOf(byTitle, byBody, defaultTitled), query = "adreno", nowMillis = nowMillis, zone = zone)
        assertEquals(1, bodyHits.size)
        val hit = bodyHits.single().entries.single()
        assertEquals("c2", hit.conversation.id)
        assertNotNull(hit.matchSnippet)
        assertTrue(hit.matchSnippet!!.contains("Adreno"))

        val localizedHits = ConversationOrganizer.organize(
            listOf(byTitle, byBody, defaultTitled),
            query = "new chat",
            defaultNewChatTitle = "New chat",
            nowMillis = nowMillis,
            zone = zone
        )
        assertEquals(listOf("c3"), localizedHits.single().entries.map { it.conversation.id })

        val emptyHits = ConversationOrganizer.organize(listOf(byTitle, byBody), query = "nonexistent-keyword", nowMillis = nowMillis, zone = zone)
        assertTrue(emptyHits.isEmpty())
    }
}
