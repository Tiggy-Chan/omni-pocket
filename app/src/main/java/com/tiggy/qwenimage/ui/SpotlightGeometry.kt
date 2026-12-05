package com.tiggy.qwenimage.ui

import kotlin.math.abs

/**
 * Pure geometry and navigation helpers for the interactive on-screen spotlight walkthrough.
 * Kept free of Android/Compose framework dependencies for deterministic JVM unit testing.
 */
data class SpotlightBox(
    val left: Float,
    val top: Float,
    val right: Float,
    val bottom: Float
) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top
    val centerX: Float get() = (left + right) * 0.5f
    val centerY: Float get() = (top + bottom) * 0.5f
}

enum class SpotlightAnchor {
    MenuButton,
    ChatModelHeader,
    ChatVoiceCall,
    ChatSystemPrompt,
    ChatDeepThinking,
    ChatComposer,
    ChatComposerTools,
    ChatComposerModelChip,
    SidebarTopControls,
    SidebarModeSwitcher,
    SidebarConversations,
    SidebarBottomDock,
    WorkspaceModeTitle,
    ImageEnhanceAction,
    OcrControls,
    KnowledgeBaseAdd,
    ModelsOverview,
    ModelsMirrorAction,
    SettingsTabs,
    SettingsGuideReplay
}

enum class SpotlightDestination {
    Chat,
    Sidebar,
    SidebarModesExpanded,
    Image,
    Ocr,
    KnowledgeBase,
    Models,
    Settings
}

data class SpotlightStepSpec(
    val anchor: SpotlightAnchor,
    val destination: SpotlightDestination,
    val maxCutoutHeightDp: Float? = null,
    val cornerRadiusDp: Float = 14f
)

data class SpotlightCardPosition(
    val x: Float,
    val y: Float,
    val placedBelow: Boolean
)

object SpotlightGeometry {
    val DefaultSteps: List<SpotlightStepSpec> = listOf(
        // 1-8: Chat workspace controls
        SpotlightStepSpec(SpotlightAnchor.MenuButton, SpotlightDestination.Chat, cornerRadiusDp = 22f),
        SpotlightStepSpec(SpotlightAnchor.ChatModelHeader, SpotlightDestination.Chat, cornerRadiusDp = 12f),
        SpotlightStepSpec(SpotlightAnchor.ChatVoiceCall, SpotlightDestination.Chat, cornerRadiusDp = 14f),
        SpotlightStepSpec(SpotlightAnchor.ChatSystemPrompt, SpotlightDestination.Chat, cornerRadiusDp = 14f),
        SpotlightStepSpec(SpotlightAnchor.ChatDeepThinking, SpotlightDestination.Chat, cornerRadiusDp = 14f),
        SpotlightStepSpec(SpotlightAnchor.ChatComposer, SpotlightDestination.Chat, cornerRadiusDp = 22f),
        SpotlightStepSpec(SpotlightAnchor.ChatComposerTools, SpotlightDestination.Chat, cornerRadiusDp = 12f),
        SpotlightStepSpec(SpotlightAnchor.ChatComposerModelChip, SpotlightDestination.Chat, cornerRadiusDp = 12f),
        // 9-12: Compact sidebar navigation & dialog management
        SpotlightStepSpec(SpotlightAnchor.SidebarTopControls, SpotlightDestination.Sidebar, cornerRadiusDp = 14f),
        SpotlightStepSpec(SpotlightAnchor.SidebarModeSwitcher, SpotlightDestination.SidebarModesExpanded, cornerRadiusDp = 14f),
        SpotlightStepSpec(
            SpotlightAnchor.SidebarConversations,
            SpotlightDestination.Sidebar,
            maxCutoutHeightDp = 212f,
            cornerRadiusDp = 14f
        ),
        SpotlightStepSpec(SpotlightAnchor.SidebarBottomDock, SpotlightDestination.Sidebar, cornerRadiusDp = 14f),
        // 13-15: Multimodal studios highlights
        SpotlightStepSpec(SpotlightAnchor.WorkspaceModeTitle, SpotlightDestination.Image, cornerRadiusDp = 12f),
        SpotlightStepSpec(SpotlightAnchor.ImageEnhanceAction, SpotlightDestination.Image, cornerRadiusDp = 14f),
        SpotlightStepSpec(SpotlightAnchor.OcrControls, SpotlightDestination.Ocr, cornerRadiusDp = 22f),
        // 16-18: Local RAG Knowledge Base & Models Hub
        SpotlightStepSpec(SpotlightAnchor.KnowledgeBaseAdd, SpotlightDestination.KnowledgeBase, cornerRadiusDp = 16f),
        SpotlightStepSpec(SpotlightAnchor.ModelsOverview, SpotlightDestination.Models, cornerRadiusDp = 14f),
        SpotlightStepSpec(SpotlightAnchor.ModelsMirrorAction, SpotlightDestination.Models, cornerRadiusDp = 12f),
        // 19-20: Settings tabs & permanent replay entry
        SpotlightStepSpec(SpotlightAnchor.SettingsTabs, SpotlightDestination.Settings, cornerRadiusDp = 12f),
        SpotlightStepSpec(SpotlightAnchor.SettingsGuideReplay, SpotlightDestination.Settings, cornerRadiusDp = 14f)
    )

    fun isUsable(box: SpotlightBox, viewW: Float, viewH: Float): Boolean {
        if (box.width < 8f || box.height < 8f || viewW <= 0f || viewH <= 0f) return false
        val visibleW = (minOf(box.right, viewW) - maxOf(box.left, 0f)).coerceAtLeast(0f)
        val visibleH = (minOf(box.bottom, viewH) - maxOf(box.top, 0f)).coerceAtLeast(0f)
        val totalArea = box.width * box.height
        return totalArea > 0f && (visibleW * visibleH) >= 0.35f * totalArea
    }

    fun expandCutout(
        box: SpotlightBox,
        padPx: Float,
        viewW: Float,
        viewH: Float,
        maxHeightPx: Float? = null,
        edgeInsetPx: Float = 0f
    ): SpotlightBox {
        val inset = edgeInsetPx.coerceIn(0f, minOf(viewW, viewH) * 0.25f)
        val minX = inset
        val minY = inset
        val maxX = (viewW - inset).coerceAtLeast(minX)
        val maxY = (viewH - inset).coerceAtLeast(minY)

        val left = (box.left - padPx).coerceIn(minX, maxX)
        val top = (box.top - padPx).coerceIn(minY, maxY)
        val right = (box.right + padPx).coerceIn(left, maxX)
        val rawBottom = (box.bottom + padPx).coerceIn(top, maxY)
        val bottom = if (maxHeightPx != null && maxHeightPx > 0f) {
            minOf(rawBottom, (top + maxHeightPx).coerceAtMost(maxY))
        } else {
            rawBottom
        }
        return SpotlightBox(left, top, right, bottom)
    }

    fun hasSettled(a: SpotlightBox, b: SpotlightBox, tolerancePx: Float = 2f): Boolean =
        abs(a.left - b.left) <= tolerancePx &&
            abs(a.top - b.top) <= tolerancePx &&
            abs(a.right - b.right) <= tolerancePx &&
            abs(a.bottom - b.bottom) <= tolerancePx

    fun placeCard(
        cutout: SpotlightBox,
        cardW: Float,
        cardH: Float,
        safeLeft: Float,
        safeTop: Float,
        safeRight: Float,
        safeBottom: Float,
        gapPx: Float,
        centerHorizontally: Boolean = false
    ): SpotlightCardPosition {
        val maxX = (safeRight - cardW).coerceAtLeast(safeLeft)
        val desiredX = if (centerHorizontally) {
            (safeLeft + safeRight - cardW) * 0.5f
        } else {
            cutout.centerX - cardW * 0.5f
        }
        val x = desiredX.coerceIn(safeLeft, maxX)

        val belowY = cutout.bottom + gapPx
        val aboveY = cutout.top - gapPx - cardH
        val fitsBelow = belowY + cardH <= safeBottom
        val fitsAbove = aboveY >= safeTop
        val inUpperHalf = cutout.centerY < (safeTop + safeBottom) * 0.5f

        val placeBelow = when {
            inUpperHalf && fitsBelow -> true
            !inUpperHalf && fitsAbove -> false
            fitsBelow -> true
            fitsAbove -> false
            else -> (safeBottom - cutout.bottom) >= (cutout.top - safeTop)
        }
        val rawY = if (placeBelow) belowY else aboveY
        val maxY = (safeBottom - cardH).coerceAtLeast(safeTop)
        val y = rawY.coerceIn(safeTop, maxY)
        return SpotlightCardPosition(x = x, y = y, placedBelow = placeBelow)
    }

    fun nextIndex(current: Int, count: Int): Int? =
        if (current + 1 < count) (current + 1).coerceAtLeast(0) else null

    fun prevIndex(current: Int): Int? =
        if (current > 0) current - 1 else null

    fun skipMissingIndex(current: Int, direction: Int, count: Int): Int? {
        val candidate = current + if (direction >= 0) 1 else -1
        return when {
            candidate in 0 until count -> candidate
            direction < 0 && current + 1 in 0 until count -> current + 1
            else -> null
        }
    }
}
