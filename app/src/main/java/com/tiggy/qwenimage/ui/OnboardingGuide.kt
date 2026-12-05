package com.tiggy.qwenimage.ui

import androidx.activity.compose.BackHandler
import androidx.annotation.StringRes
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.VectorConverter
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.animateIntOffsetAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.relocation.BringIntoViewRequester
import androidx.compose.foundation.relocation.bringIntoViewRequester
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.tiggy.qwenimage.R
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlin.math.roundToInt

/**
 * Coordinates the interactive on-screen spotlight walkthrough across Omni Pocket's live UI.
 * Real controls attach [Modifier.spotlightAnchor] so bounds are measured in-place without
 * introducing extra recompositions during layout passes.
 */
class SpotlightController(
    val steps: List<SpotlightStepSpec> = SpotlightGeometry.DefaultSteps
) {
    var active by mutableStateOf(false)
        private set
    var stepIndex by mutableIntStateOf(0)
        private set
    var travelDirection by mutableIntStateOf(1)
        private set
    var openedFromSettings by mutableStateOf(false)
        private set

    var onFinished: (openedFromSettings: Boolean) -> Unit = {}

    val currentStep: SpotlightStepSpec?
        get() = if (active) steps.getOrNull(stepIndex) else null

    private val anchors = HashMap<SpotlightAnchor, Pair<Any, Rect>>()

    fun register(anchor: SpotlightAnchor, token: Any, boundsInRoot: Rect) {
        anchors[anchor] = token to boundsInRoot
    }

    fun unregister(anchor: SpotlightAnchor, token: Any) {
        if (anchors[anchor]?.first === token) anchors.remove(anchor)
    }

    fun boundsOf(anchor: SpotlightAnchor): Rect? = anchors[anchor]?.second

    fun start(fromSettings: Boolean = false) {
        openedFromSettings = fromSettings
        travelDirection = 1
        stepIndex = 0
        active = true
    }

    fun next() {
        travelDirection = 1
        val nextIdx = SpotlightGeometry.nextIndex(stepIndex, steps.size)
        if (nextIdx != null) stepIndex = nextIdx else finish()
    }

    fun back() {
        travelDirection = -1
        val prevIdx = SpotlightGeometry.prevIndex(stepIndex)
        if (prevIdx != null) stepIndex = prevIdx else finish()
    }

    fun skipMissing() {
        val nextIdx = SpotlightGeometry.skipMissingIndex(stepIndex, travelDirection, steps.size)
        if (nextIdx != null) {
            stepIndex = nextIdx
        } else {
            finish()
        }
    }

    fun finish() {
        if (!active) return
        val fromSettings = openedFromSettings
        active = false
        openedFromSettings = false
        onFinished(fromSettings)
    }
}

val LocalSpotlightController = staticCompositionLocalOf<SpotlightController?> { null }

/**
 * Registers a live UI node as a spotlight target and requests bring-into-view when active.
 */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun Modifier.spotlightAnchor(anchor: SpotlightAnchor): Modifier {
    val controller = LocalSpotlightController.current ?: return this
    val token = remember { Any() }
    DisposableEffect(controller, anchor) {
        onDispose { controller.unregister(anchor, token) }
    }
    val requester = remember { BringIntoViewRequester() }
    val sizeHolder = remember { IntArray(2) }
    val isCurrent = controller.currentStep?.anchor == anchor
    val extraMarginPx = with(LocalDensity.current) { 96.dp.toPx() }
    LaunchedEffect(isCurrent) {
        if (!isCurrent) return@LaunchedEffect
        delay(120L)
        try {
            requester.bringIntoView(
                Rect(
                    left = 0f,
                    top = -extraMarginPx,
                    right = sizeHolder[0].toFloat(),
                    bottom = sizeHolder[1].toFloat() + extraMarginPx
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (_: Throwable) {
        }
    }
    return this
        .bringIntoViewRequester(requester)
        .onGloballyPositioned { coords ->
            sizeHolder[0] = coords.size.width
            sizeHolder[1] = coords.size.height
            controller.register(anchor, token, coords.boundsInRoot())
        }
}

@StringRes
private fun SpotlightAnchor.titleRes(): Int = when (this) {
    SpotlightAnchor.MenuButton -> R.string.tour_menu_title
    SpotlightAnchor.ChatModelHeader -> R.string.tour_chat_model_title
    SpotlightAnchor.ChatVoiceCall -> R.string.tour_chat_call_title
    SpotlightAnchor.ChatSystemPrompt -> R.string.tour_chat_prompt_title
    SpotlightAnchor.ChatDeepThinking -> R.string.tour_chat_think_title
    SpotlightAnchor.ChatComposer -> R.string.tour_chat_composer_title
    SpotlightAnchor.ChatComposerTools -> R.string.tour_chat_tools_title
    SpotlightAnchor.ChatComposerModelChip -> R.string.tour_chat_model_chip_title
    SpotlightAnchor.SidebarTopControls -> R.string.tour_sidebar_top_title
    SpotlightAnchor.SidebarModeSwitcher -> R.string.tour_sidebar_modes_title
    SpotlightAnchor.SidebarConversations -> R.string.tour_sidebar_chats_title
    SpotlightAnchor.SidebarBottomDock -> R.string.tour_sidebar_dock_title
    SpotlightAnchor.WorkspaceModeTitle -> R.string.tour_workspace_title_title
    SpotlightAnchor.ImageEnhanceAction -> R.string.tour_image_enhance_title
    SpotlightAnchor.OcrControls -> R.string.tour_ocr_controls_title
    SpotlightAnchor.KnowledgeBaseAdd -> R.string.tour_kb_add_title
    SpotlightAnchor.ModelsOverview -> R.string.tour_models_title
    SpotlightAnchor.ModelsMirrorAction -> R.string.tour_models_mirror_title
    SpotlightAnchor.SettingsTabs -> R.string.tour_settings_tabs_title
    SpotlightAnchor.SettingsGuideReplay -> R.string.tour_settings_replay_title
}

@StringRes
private fun SpotlightAnchor.bodyRes(): Int = when (this) {
    SpotlightAnchor.MenuButton -> R.string.tour_menu_body
    SpotlightAnchor.ChatModelHeader -> R.string.tour_chat_model_body
    SpotlightAnchor.ChatVoiceCall -> R.string.tour_chat_call_body
    SpotlightAnchor.ChatSystemPrompt -> R.string.tour_chat_prompt_body
    SpotlightAnchor.ChatDeepThinking -> R.string.tour_chat_think_body
    SpotlightAnchor.ChatComposer -> R.string.tour_chat_composer_body
    SpotlightAnchor.ChatComposerTools -> R.string.tour_chat_tools_body
    SpotlightAnchor.ChatComposerModelChip -> R.string.tour_chat_model_chip_body
    SpotlightAnchor.SidebarTopControls -> R.string.tour_sidebar_top_body
    SpotlightAnchor.SidebarModeSwitcher -> R.string.tour_sidebar_modes_body
    SpotlightAnchor.SidebarConversations -> R.string.tour_sidebar_chats_body
    SpotlightAnchor.SidebarBottomDock -> R.string.tour_sidebar_dock_body
    SpotlightAnchor.WorkspaceModeTitle -> R.string.tour_workspace_title_body
    SpotlightAnchor.ImageEnhanceAction -> R.string.tour_image_enhance_body
    SpotlightAnchor.OcrControls -> R.string.tour_ocr_controls_body
    SpotlightAnchor.KnowledgeBaseAdd -> R.string.tour_kb_add_body
    SpotlightAnchor.ModelsOverview -> R.string.tour_models_body
    SpotlightAnchor.ModelsMirrorAction -> R.string.tour_models_mirror_body
    SpotlightAnchor.SettingsTabs -> R.string.tour_settings_tabs_body
    SpotlightAnchor.SettingsGuideReplay -> R.string.tour_settings_replay_body
}

/**
 * Top-level spotlight overlay rendered inside the main edge-to-edge Activity window so coordinates
 * match every screen, drawer, and toolbar pixel-for-pixel.
 */
@Composable
fun SpotlightGuideOverlay(
    controller: SpotlightController,
    onPrepareDestination: suspend (SpotlightDestination) -> Unit
) {
    val step = controller.currentStep ?: return
    val density = LocalDensity.current
    val layoutDir = LocalLayoutDirection.current
    val focusManager = LocalFocusManager.current
    val palette = LocalOmniPalette.current
    val safeInsets = WindowInsets.safeDrawing

    var overlayOrigin by remember { mutableStateOf(Offset.Zero) }
    var viewportSize by remember { mutableStateOf(IntSize.Zero) }
    var cardSize by remember { mutableStateOf(IntSize.Zero) }
    var settledCutout by remember { mutableStateOf<SpotlightBox?>(null) }

    val cutoutAnim = remember { Animatable(Rect.Zero, Rect.VectorConverter) }
    val cornerRadiusPx by animateFloatAsState(
        targetValue = with(density) { step.cornerRadiusDp.dp.toPx() },
        animationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow),
        label = "spotlight-corner"
    )
    val padPx = with(density) { 5.dp.toPx() }
    val edgeInsetPx = with(density) { 5.dp.toPx() }
    val cardGapPx = with(density) { 14.dp.toPx() }
    val cardMarginPx = with(density) { 16.dp.toPx() }
    val compactPhoneThresholdPx = with(density) { 600.dp.toPx() }

    BackHandler(enabled = controller.active) {
        if (controller.stepIndex > 0) controller.back() else controller.finish()
    }

    LaunchedEffect(controller.active, controller.stepIndex, viewportSize) {
        if (!controller.active) return@LaunchedEffect
        focusManager.clearFocus(force = true)
        onPrepareDestination(step.destination)
        if (viewportSize.width <= 0 || viewportSize.height <= 0) return@LaunchedEffect

        val viewW = viewportSize.width.toFloat()
        val viewH = viewportSize.height.toFloat()
        val maxHeightPx = step.maxCutoutHeightDp?.let { with(density) { it.dp.toPx() } }

        var previous: SpotlightBox? = null
        var stableTicks = 0
        var elapsed = 0L
        val pollMs = 45L
        val timeoutMs = 1_300L
        while (isActive && elapsed <= timeoutMs) {
            val raw = controller.boundsOf(step.anchor)
            if (raw != null) {
                val local = SpotlightBox(
                    left = raw.left - overlayOrigin.x,
                    top = raw.top - overlayOrigin.y,
                    right = raw.right - overlayOrigin.x,
                    bottom = raw.bottom - overlayOrigin.y
                )
                if (SpotlightGeometry.isUsable(local, viewW, viewH)) {
                    val expanded = SpotlightGeometry.expandCutout(local, padPx, viewW, viewH, maxHeightPx, edgeInsetPx)
                    if (previous != null && SpotlightGeometry.hasSettled(previous, expanded)) {
                        stableTicks++
                    } else {
                        stableTicks = 0
                    }
                    previous = expanded
                    if (stableTicks >= 2) {
                        settledCutout = expanded
                        val targetRect = Rect(expanded.left, expanded.top, expanded.right, expanded.bottom)
                        if (cutoutAnim.value == Rect.Zero) {
                            cutoutAnim.snapTo(targetRect)
                        } else {
                            cutoutAnim.animateTo(
                                targetValue = targetRect,
                                animationSpec = spring(dampingRatio = 0.88f, stiffness = Spring.StiffnessMediumLow)
                            )
                        }
                        return@LaunchedEffect
                    }
                }
            }
            delay(pollMs)
            elapsed += pollMs
        }
        // Fallback: if measured once use it, otherwise gracefully skip missing target (e.g. wide tablet menu).
        val last = previous
        if (last != null) {
            settledCutout = last
            val targetRect = Rect(last.left, last.top, last.right, last.bottom)
            if (cutoutAnim.value == Rect.Zero) cutoutAnim.snapTo(targetRect) else cutoutAnim.animateTo(targetRect)
        } else {
            controller.skipMissing()
        }
    }

    val scrimColor = Color.Black.copy(alpha = if (palette.dark) 0.70f else 0.56f)
    val accentColor = OmniColors.Accent

    Box(
        modifier = Modifier
            .fillMaxSize()
            .onGloballyPositioned { coords ->
                overlayOrigin = coords.positionInRoot()
            }
            .onSizeChanged { viewportSize = it }
            .pointerInput(Unit) {
                awaitPointerEventScope {
                    while (true) {
                        val event = awaitPointerEvent(PointerEventPass.Main)
                        event.changes.forEach { it.consume() }
                    }
                }
            }
    ) {
        val cutout = cutoutAnim.value
        val hasCutout = settledCutout != null && cutout.width > 4f && cutout.height > 4f

        // Full-screen dim scrim with animated rounded spotlight cutout + crisp hairline highlight ring
        Canvas(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer(compositingStrategy = CompositingStrategy.Offscreen)
        ) {
            drawRect(scrimColor)
            if (hasCutout) {
                val radius = CornerRadius(cornerRadiusPx, cornerRadiusPx)
                val topLeft = Offset(cutout.left, cutout.top)
                val size = Size(cutout.width, cutout.height)
                drawRoundRect(
                    color = Color.Transparent,
                    topLeft = topLeft,
                    size = size,
                    cornerRadius = radius,
                    blendMode = BlendMode.Clear
                )
                val outerExpand = 3.dp.toPx()
                drawRoundRect(
                    color = accentColor.copy(alpha = 0.24f),
                    topLeft = Offset(cutout.left - outerExpand, cutout.top - outerExpand),
                    size = Size(cutout.width + outerExpand * 2f, cutout.height + outerExpand * 2f),
                    cornerRadius = CornerRadius(cornerRadiusPx + outerExpand, cornerRadiusPx + outerExpand),
                    style = Stroke(width = 3.dp.toPx())
                )
                drawRoundRect(
                    color = accentColor,
                    topLeft = topLeft,
                    size = size,
                    cornerRadius = radius,
                    style = Stroke(width = 1.75.dp.toPx())
                )
            }
        }

        // Floating explanation card automatically placed above or below the highlighted UI control
        if (hasCutout && viewportSize.width > 0 && viewportSize.height > 0) {
            val safeLeft = safeInsets.getLeft(density, layoutDir).toFloat() + cardMarginPx
            val safeTop = safeInsets.getTop(density).toFloat() + cardMarginPx
            val safeRight = viewportSize.width.toFloat() - safeInsets.getRight(density, layoutDir).toFloat() - cardMarginPx
            val safeBottom = viewportSize.height.toFloat() - safeInsets.getBottom(density).toFloat() - cardMarginPx
            val activeBox = settledCutout!!
            val fallbackCardW = minOf(with(density) { 332.dp.toPx() }, (safeRight - safeLeft).coerceAtLeast(180f))
            val fallbackCardH = with(density) { 176.dp.toPx() }
            val effectiveW = if (cardSize.width > 0) cardSize.width.toFloat() else fallbackCardW
            val effectiveH = if (cardSize.height > 0) cardSize.height.toFloat() else fallbackCardH
            val targetPos = SpotlightGeometry.placeCard(
                cutout = activeBox,
                cardW = effectiveW,
                cardH = effectiveH,
                safeLeft = safeLeft,
                safeTop = safeTop,
                safeRight = safeRight,
                safeBottom = safeBottom,
                gapPx = cardGapPx,
                centerHorizontally = viewportSize.width.toFloat() < compactPhoneThresholdPx
            )
            val animatedOffset by animateIntOffsetAsState(
                targetValue = IntOffset(targetPos.x.roundToInt(), targetPos.y.roundToInt()),
                animationSpec = spring(dampingRatio = 0.9f, stiffness = Spring.StiffnessMediumLow),
                label = "spotlight-card-offset"
            )

            val availableCardWidthDp = with(density) {
                (safeRight - safeLeft).coerceAtLeast(180f).coerceAtMost(336.dp.toPx()).toDp()
            }
            Surface(
                shape = RoundedCornerShape(16.dp),
                color = OmniColors.Raised,
                border = BorderStroke(0.6.dp, OmniColors.Line),
                shadowElevation = if (palette.dark) 12.dp else 16.dp,
                modifier = Modifier
                    .offset { animatedOffset }
                    .width(availableCardWidthDp)
                    .onSizeChanged { cardSize = it }
            ) {
                val isFirst = controller.stepIndex == 0
                val isLast = controller.stepIndex >= controller.steps.lastIndex
                Column(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Surface(
                            shape = RoundedCornerShape(8.dp),
                            color = OmniColors.AccentSoft
                        ) {
                            Text(
                                text = tr(R.string.guide_step_fmt, controller.stepIndex + 1, controller.steps.size),
                                color = OmniColors.Accent,
                                style = MaterialTheme.typography.labelSmall,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                            )
                        }
                        Spacer(Modifier.weight(1f))
                        if (!isLast) {
                            TextButton(
                                onClick = controller::finish,
                                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 2.dp),
                                modifier = Modifier.heightIn(min = 32.dp)
                            ) {
                                Text(
                                    tr(R.string.guide_skip),
                                    color = OmniColors.Muted,
                                    style = MaterialTheme.typography.labelMedium
                                )
                            }
                        }
                    }

                    AnimatedContent(
                        targetState = step.anchor,
                        transitionSpec = { fadeIn() togetherWith fadeOut() },
                        label = "spotlight-step-copy"
                    ) { anchor ->
                        Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(
                                text = tr(anchor.titleRes()),
                                color = OmniColors.Ink,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.SemiBold
                            )
                            Text(
                                text = tr(anchor.bodyRes()),
                                color = OmniColors.Muted,
                                style = MaterialTheme.typography.bodySmall,
                                lineHeight = 19.sp
                            )
                        }
                    }

                    Row(
                        modifier = Modifier.fillMaxWidth().padding(top = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!isFirst) {
                            OutlinedButton(
                                onClick = controller::back,
                                shape = RoundedCornerShape(10.dp),
                                border = BorderStroke(0.5.dp, OmniColors.Line),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 6.dp),
                                modifier = Modifier.heightIn(min = 38.dp)
                            ) {
                                Text(tr(R.string.guide_prev), color = OmniColors.Ink, style = MaterialTheme.typography.labelLarge)
                            }
                        }
                        Spacer(Modifier.weight(1f))
                        Button(
                            onClick = if (isLast) controller::finish else controller::next,
                            shape = RoundedCornerShape(10.dp),
                            colors = ButtonDefaults.buttonColors(
                                containerColor = OmniColors.Accent,
                                contentColor = OmniColors.OnAccent
                            ),
                            contentPadding = PaddingValues(horizontal = 18.dp, vertical = 6.dp),
                            modifier = Modifier.heightIn(min = 38.dp)
                        ) {
                            Text(
                                text = if (isLast) tr(R.string.guide_finish) else tr(R.string.guide_next),
                                style = MaterialTheme.typography.labelLarge
                            )
                        }
                    }
                }
            }
        }
    }
}
