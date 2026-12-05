package com.tiggy.qwenimage.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.HelpOutline
import androidx.compose.material.icons.outlined.CloudOff
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.FolderOpen
import androidx.compose.material.icons.outlined.Forum
import androidx.compose.material.icons.outlined.Memory
import androidx.compose.material.icons.outlined.Public
import androidx.compose.material.icons.outlined.Smartphone
import androidx.compose.material.icons.outlined.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.tiggy.qwenimage.R
import com.tiggy.qwenimage.data.AppDomain
import com.tiggy.qwenimage.data.DeviceHardwareSnapshot
import kotlinx.coroutines.launch

private const val GUIDE_PAGE_COUNT = 4

/**
 * Calm, practical 4-page getting-started guide shown automatically on first launch and
 * re-openable anytime from Settings -> General.
 */
@Composable
fun OnboardingGuideOverlay(
    deviceHardware: DeviceHardwareSnapshot?,
    openedFromSettings: Boolean,
    onFinish: () -> Unit,
    onOpenModels: () -> Unit
) {
    val pagerState = rememberPagerState(pageCount = { GUIDE_PAGE_COUNT })
    val scope = rememberCoroutineScope()

    BackHandler(onBack = onFinish)

    Surface(
        modifier = Modifier.fillMaxSize(),
        color = OmniColors.Background
    ) {
        Box(
            Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .navigationBarsPadding(),
            contentAlignment = Alignment.TopCenter
        ) {
            Column(
                Modifier
                    .widthIn(max = ContentMaxWidth)
                    .fillMaxSize()
            ) {
                // Top step header + Skip/Close
                Row(
                    Modifier
                        .fillMaxWidth()
                        .height(52.dp)
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Text(
                        tr(R.string.guide_step_fmt, pagerState.currentPage + 1, GUIDE_PAGE_COUNT),
                        color = OmniColors.Dim,
                        style = MaterialTheme.typography.labelMedium
                    )
                    Spacer(Modifier.weight(1f))
                    val showTopRightAction = openedFromSettings || pagerState.currentPage < GUIDE_PAGE_COUNT - 1
                    if (showTopRightAction) {
                        TextButton(onClick = onFinish) {
                            Text(
                                if (openedFromSettings) tr(R.string.common_close) else tr(R.string.guide_skip),
                                color = OmniColors.Muted
                            )
                        }
                    }
                }

                // Swipeable pages
                HorizontalPager(
                    state = pagerState,
                    modifier = Modifier.weight(1f).fillMaxWidth()
                ) { pageIndex ->
                    Column(
                        Modifier
                            .fillMaxSize()
                            .verticalScroll(rememberScrollState())
                            .padding(horizontal = 20.dp, vertical = 8.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        when (pageIndex) {
                            0 -> GuideWelcomePage()
                            1 -> GuideModelsPage(deviceHardware)
                            2 -> GuideNavigationPage()
                            else -> GuideTipsPage()
                        }
                        Spacer(Modifier.height(12.dp))
                    }
                }

                HorizontalDivider(thickness = 0.5.dp, color = OmniColors.Line)

                // Footer: dot indicators + Back / Next / Finish actions
                Column(
                    Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 14.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.Center,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        repeat(GUIDE_PAGE_COUNT) { idx ->
                            val current = pagerState.currentPage == idx
                            Box(
                                Modifier
                                    .padding(horizontal = 4.dp)
                                    .height(6.dp)
                                    .width(if (current) 20.dp else 6.dp)
                                    .clip(CircleShape)
                                    .background(if (current) OmniColors.Accent else OmniColors.Line)
                            )
                        }
                    }

                    val isFirst = pagerState.currentPage == 0
                    val isLast = pagerState.currentPage == GUIDE_PAGE_COUNT - 1
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (!isFirst) {
                            OutlinedButton(
                                onClick = {
                                    scope.launch { pagerState.animateScrollToPage(pagerState.currentPage - 1) }
                                },
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(0.5.dp, OmniColors.Line),
                                contentPadding = PaddingValues(horizontal = 14.dp, vertical = 10.dp),
                                modifier = Modifier.heightIn(min = 46.dp)
                            ) {
                                Text(tr(R.string.guide_prev), color = OmniColors.Ink, maxLines = 1)
                            }
                        }
                        if (isLast) {
                            OutlinedButton(
                                onClick = onOpenModels,
                                shape = RoundedCornerShape(12.dp),
                                border = BorderStroke(0.5.dp, OmniColors.Line),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 46.dp)
                            ) {
                                Text(
                                    tr(R.string.guide_browse_models),
                                    color = OmniColors.Ink,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Button(
                                onClick = onFinish,
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = OmniColors.Accent,
                                    contentColor = OmniColors.OnAccent
                                ),
                                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                                modifier = Modifier.weight(1f).heightIn(min = 46.dp)
                            ) {
                                Text(
                                    if (openedFromSettings) tr(R.string.sidebar_done) else tr(R.string.guide_start),
                                    maxLines = 1
                                )
                            }
                        } else {
                            Button(
                                onClick = {
                                    scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
                                },
                                shape = RoundedCornerShape(12.dp),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = OmniColors.Accent,
                                    contentColor = OmniColors.OnAccent
                                ),
                                modifier = Modifier.weight(1f).heightIn(min = 46.dp)
                            ) {
                                Text(tr(R.string.guide_next))
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun GuideWelcomePage() {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OmniBrandMark(modifier = Modifier.size(54.dp), cornerRadius = 14.dp)
        Text(
            tr(R.string.guide_p1_title),
            color = OmniColors.Ink,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            tr(R.string.guide_p1_subtitle),
            color = OmniColors.Muted,
            style = MaterialTheme.typography.bodyMedium
        )
    }
    GuideCardGroup {
        GuideInfoRow(
            icon = Icons.Outlined.CloudOff,
            title = tr(R.string.guide_p1_f1_title),
            detail = tr(R.string.guide_p1_f1_desc)
        )
        HorizontalDivider(thickness = 0.5.dp, color = OmniColors.Line, modifier = Modifier.padding(start = 52.dp))
        GuideInfoRow(
            icon = Icons.Outlined.Download,
            title = tr(R.string.guide_p1_f2_title),
            detail = tr(R.string.guide_p1_f2_desc)
        )
        HorizontalDivider(thickness = 0.5.dp, color = OmniColors.Line, modifier = Modifier.padding(start = 52.dp))
        GuideInfoRow(
            icon = Icons.Outlined.FolderOpen,
            title = tr(R.string.guide_p1_f3_title),
            detail = tr(R.string.guide_p1_f3_desc)
        )
    }
}

@Composable
private fun GuideModelsPage(deviceHardware: DeviceHardwareSnapshot?) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            tr(R.string.guide_p2_title),
            color = OmniColors.Ink,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            tr(R.string.guide_p2_subtitle),
            color = OmniColors.Muted,
            style = MaterialTheme.typography.bodyMedium
        )
    }
    if (deviceHardware != null) {
        val socSuffix = if (deviceHardware.socLabel.isNotBlank()) " · ${deviceHardware.socLabel}" else ""
        Surface(
            shape = RoundedCornerShape(14.dp),
            color = OmniColors.AccentSoft,
            border = BorderStroke(0.5.dp, OmniColors.Accent.copy(alpha = 0.3f)),
            modifier = Modifier.fillMaxWidth()
        ) {
            Row(
                Modifier.padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Icon(Icons.Outlined.Smartphone, null, tint = OmniColors.Accent, modifier = Modifier.size(20.dp))
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        tr(R.string.guide_p2_hw_label),
                        color = OmniColors.Accent,
                        style = MaterialTheme.typography.labelSmall
                    )
                    Text(
                        "${deviceHardware.localizedSummary()}$socSuffix",
                        color = OmniColors.Ink,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
    GuideCardGroup {
        GuideInfoRow(
            icon = Icons.Outlined.Memory,
            title = tr(R.string.guide_p2_s1_title),
            detail = tr(R.string.guide_p2_s1_desc)
        )
        HorizontalDivider(thickness = 0.5.dp, color = OmniColors.Line, modifier = Modifier.padding(start = 52.dp))
        GuideInfoRow(
            icon = Icons.Outlined.Public,
            title = tr(R.string.guide_p2_s2_title),
            detail = tr(R.string.guide_p2_s2_desc)
        )
        HorizontalDivider(thickness = 0.5.dp, color = OmniColors.Line, modifier = Modifier.padding(start = 52.dp))
        GuideInfoRow(
            icon = Icons.Outlined.FolderOpen,
            title = tr(R.string.guide_p2_s3_title),
            detail = tr(R.string.guide_p2_s3_desc)
        )
    }
}

@Composable
private fun GuideNavigationPage() {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            tr(R.string.guide_p3_title),
            color = OmniColors.Ink,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            tr(R.string.guide_p3_subtitle),
            color = OmniColors.Muted,
            style = MaterialTheme.typography.bodyMedium
        )
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        AppDomain.entries.chunked(2).forEach { pair ->
            Row(
                Modifier.fillMaxWidth().height(IntrinsicSize.Min),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                pair.forEach { domain ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = OmniColors.Surface,
                        border = BorderStroke(0.5.dp, OmniColors.Line),
                        modifier = Modifier.weight(1f).fillMaxHeight().heightIn(min = 78.dp)
                    ) {
                        Column(
                            Modifier.padding(11.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(7.dp)
                            ) {
                                Icon(domain.icon(), null, tint = OmniColors.Accent, modifier = Modifier.size(17.dp))
                                Text(
                                    domain.localizedTitle(),
                                    color = OmniColors.Ink,
                                    style = MaterialTheme.typography.labelLarge,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                            Text(
                                domain.localizedDescription(),
                                color = OmniColors.Muted,
                                style = MaterialTheme.typography.labelSmall,
                                maxLines = 2,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                }
                if (pair.size == 1) Spacer(Modifier.weight(1f))
            }
        }
    }
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = OmniColors.Field,
        modifier = Modifier.fillMaxWidth()
    ) {
        Text(
            tr(R.string.guide_p3_nav_tip),
            color = OmniColors.Muted,
            style = MaterialTheme.typography.bodySmall,
            modifier = Modifier.padding(12.dp)
        )
    }
}

@Composable
private fun GuideTipsPage() {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            tr(R.string.guide_p4_title),
            color = OmniColors.Ink,
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.SemiBold
        )
        Text(
            tr(R.string.guide_p4_subtitle),
            color = OmniColors.Muted,
            style = MaterialTheme.typography.bodyMedium
        )
    }
    GuideCardGroup {
        GuideInfoRow(
            icon = Icons.Outlined.Forum,
            title = tr(R.string.guide_p4_t1_title),
            detail = tr(R.string.guide_p4_t1_desc)
        )
        HorizontalDivider(thickness = 0.5.dp, color = OmniColors.Line, modifier = Modifier.padding(start = 52.dp))
        GuideInfoRow(
            icon = Icons.Outlined.Tune,
            title = tr(R.string.guide_p4_t2_title),
            detail = tr(R.string.guide_p4_t2_desc)
        )
        HorizontalDivider(thickness = 0.5.dp, color = OmniColors.Line, modifier = Modifier.padding(start = 52.dp))
        GuideInfoRow(
            icon = Icons.AutoMirrored.Outlined.HelpOutline,
            title = tr(R.string.guide_p4_t3_title),
            detail = tr(R.string.guide_p4_t3_desc)
        )
    }
}

@Composable
private fun GuideCardGroup(content: @Composable () -> Unit) {
    Surface(
        shape = RoundedCornerShape(16.dp),
        color = OmniColors.Surface,
        border = BorderStroke(0.5.dp, OmniColors.Line),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.fillMaxWidth()) {
            content()
        }
    }
}

@Composable
private fun GuideInfoRow(
    icon: ImageVector,
    title: String,
    detail: String
) {
    Row(
        Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 14.dp),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        verticalAlignment = Alignment.Top
    ) {
        Box(
            Modifier
                .size(32.dp)
                .clip(RoundedCornerShape(9.dp))
                .background(OmniColors.Field),
            contentAlignment = Alignment.Center
        ) {
            Icon(icon, null, tint = OmniColors.Accent, modifier = Modifier.size(18.dp))
        }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(
                title,
                color = OmniColors.Ink,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Medium
            )
            Text(
                detail,
                color = OmniColors.Muted,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}
