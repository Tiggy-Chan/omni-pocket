package com.tiggy.qwenimage.data

import java.time.Instant
import java.time.ZoneId

enum class ConversationTimeBucket {
    Pinned,
    Today,
    Yesterday,
    Last7Days,
    Older
}

data class ConversationListEntry(
    val conversation: LlmConversation,
    val matchSnippet: String? = null
)

data class ConversationGroup(
    val bucket: ConversationTimeBucket,
    val entries: List<ConversationListEntry>
)

/**
 * Organizes chat conversations for the sidebar: live title/message filtering with compact match
 * snippets, pinned-first ordering, and local-calendar time buckets.
 */
object ConversationOrganizer {
    private const val SNIPPET_BEFORE = 14
    private const val SNIPPET_AFTER = 38

    fun organize(
        conversations: List<LlmConversation>,
        query: String = "",
        defaultNewChatTitle: String = "新对话",
        nowMillis: Long = System.currentTimeMillis(),
        zone: ZoneId = ZoneId.systemDefault()
    ): List<ConversationGroup> {
        val needle = query.trim()
        val matched = conversations.mapNotNull { conversation ->
            matchConversation(conversation, needle, defaultNewChatTitle)
        }.sortedWith(
            compareByDescending<ConversationListEntry> { it.conversation.pinned }
                .thenByDescending { it.conversation.updatedAt }
        )
        if (matched.isEmpty()) return emptyList()

        val today = Instant.ofEpochMilli(nowMillis).atZone(zone).toLocalDate()
        val startOfToday = today.atStartOfDay(zone).toInstant().toEpochMilli()
        val startOfYesterday = today.minusDays(1).atStartOfDay(zone).toInstant().toEpochMilli()
        val startOfLast7Days = today.minusDays(6).atStartOfDay(zone).toInstant().toEpochMilli()

        val buckets = linkedMapOf<ConversationTimeBucket, MutableList<ConversationListEntry>>()
        matched.forEach { entry ->
            val bucket = when {
                entry.conversation.pinned -> ConversationTimeBucket.Pinned
                entry.conversation.updatedAt >= startOfToday -> ConversationTimeBucket.Today
                entry.conversation.updatedAt >= startOfYesterday -> ConversationTimeBucket.Yesterday
                entry.conversation.updatedAt >= startOfLast7Days -> ConversationTimeBucket.Last7Days
                else -> ConversationTimeBucket.Older
            }
            buckets.getOrPut(bucket) { mutableListOf() }.add(entry)
        }
        return ConversationTimeBucket.entries.mapNotNull { bucket ->
            buckets[bucket]?.takeIf { it.isNotEmpty() }?.let { ConversationGroup(bucket, it) }
        }
    }

    private fun matchConversation(
        conversation: LlmConversation,
        needle: String,
        defaultNewChatTitle: String
    ): ConversationListEntry? {
        if (needle.isEmpty()) return ConversationListEntry(conversation)
        val displayTitle = if (conversation.title == "新对话") defaultNewChatTitle else conversation.title
        val titleMatches = displayTitle.contains(needle, ignoreCase = true) ||
            conversation.title.contains(needle, ignoreCase = true)
        val matchedMessage = conversation.messages.asReversed().firstOrNull { msg ->
            msg.content.contains(needle, ignoreCase = true)
        }
        if (!titleMatches && matchedMessage == null) return null
        val snippet = if (!titleMatches && matchedMessage != null) {
            extractSnippet(matchedMessage.content, needle)
        } else {
            null
        }
        return ConversationListEntry(conversation, snippet)
    }

    internal fun extractSnippet(content: String, needle: String): String {
        val compact = content.replace(Regex("\\s+"), " ").trim()
        if (compact.isEmpty()) return ""
        val idx = compact.indexOf(needle, ignoreCase = true)
        if (idx < 0) return compact.take(SNIPPET_BEFORE + SNIPPET_AFTER)
        val start = (idx - SNIPPET_BEFORE).coerceAtLeast(0)
        val end = (idx + needle.length + SNIPPET_AFTER).coerceAtMost(compact.length)
        val prefix = if (start > 0) "…" else ""
        val suffix = if (end < compact.length) "…" else ""
        return prefix + compact.substring(start, end).trim() + suffix
    }
}
