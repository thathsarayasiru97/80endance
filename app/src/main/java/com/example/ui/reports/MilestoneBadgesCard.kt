package com.example.ui.reports

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Bolt
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.example.data.AttendanceMilestone
import com.example.ui.components.MiniParticleBurstOverlay
import com.example.ui.components.RollingCounterText
import com.example.ui.components.bouncyClickable
import com.example.ui.components.rememberChimeRotation
import com.example.ui.components.specularSheenSweep
import com.example.ui.theme.LocalAttendanceColors
import com.example.ui.theme.RoyalGold
import com.example.ui.theme.StatusOrange
import kotlinx.coroutines.delay

@Composable
fun MilestoneBadgesCard(
    milestones: List<AttendanceMilestone>,
    modifier: Modifier = Modifier
) {
    if (milestones.isEmpty()) return
    val semantic = LocalAttendanceColors.current
    val haptic = LocalHapticFeedback.current
    val unlockedCount = milestones.count { it.unlocked }

    var appeared by remember { mutableStateOf(false) }
    var inspectedMilestone by remember { mutableStateOf<AttendanceMilestone?>(null) }
    var showcaseBurstKey by remember { mutableIntStateOf(0) }
    LaunchedEffect(Unit) { appeared = true }

    Card(
        shape = RoundedCornerShape(24.dp),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLowest
        ),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = modifier
            .fillMaxWidth()
            .testTag("reports_milestones_card")
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.size(38.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Rounded.EmojiEvents,
                                contentDescription = "Attendance milestones",
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(20.dp)
                            )
                        }
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column {
                        Text(
                            text = "Milestones & Badges",
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(
                            text = "Tap any badge to inspect & celebrate your progress",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
                Surface(
                    color = if (unlockedCount > 0) semantic.presentContainer else MaterialTheme.colorScheme.surfaceVariant,
                    shape = RoundedCornerShape(50)
                ) {
                    RollingCounterText(
                        count = unlockedCount,
                        suffix = " / ${milestones.size}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (unlockedCount > 0) semantic.onPresentContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                    )
                }
            }

            // Expandable Badge Showcase Spotlight when a badge is tapped
            AnimatedVisibility(
                visible = inspectedMilestone != null,
                enter = expandVertically(
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioLowBouncy,
                        stiffness = Spring.StiffnessMediumLow
                    )
                ) + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                val badge = inspectedMilestone
                if (badge != null) {
                    val accent = if (badge.unlocked) semantic.present else MaterialTheme.colorScheme.primary
                    val chimeDeg = rememberChimeRotation(triggerKey = badge.id to showcaseBurstKey)
                    Box(
                        modifier = Modifier.fillMaxWidth(),
                        contentAlignment = Alignment.Center
                    ) {
                        Surface(
                            shape = RoundedCornerShape(18.dp),
                            color = if (badge.unlocked) {
                                semantic.presentContainer.copy(alpha = 0.72f)
                            } else {
                                MaterialTheme.colorScheme.surfaceContainerHigh
                            },
                            border = BorderStroke(
                                width = 1.4.dp,
                                color = if (badge.unlocked) RoyalGold.copy(alpha = 0.7f) else accent.copy(alpha = 0.35f)
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(18.dp))
                                .specularSheenSweep(triggerKey = badge.id to showcaseBurstKey, maxAlpha = 0.25f)
                                .bouncyClickable(pressedScale = 0.98f) {
                                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                                    showcaseBurstKey++
                                }
                        ) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 14.dp, vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Surface(
                                    color = if (badge.unlocked) RoyalGold.copy(alpha = 0.22f) else accent.copy(alpha = 0.14f),
                                    shape = CircleShape,
                                    border = BorderStroke(1.dp, if (badge.unlocked) RoyalGold else accent.copy(alpha = 0.4f)),
                                    modifier = Modifier.size(46.dp)
                                ) {
                                    Box(contentAlignment = Alignment.Center) {
                                        Icon(
                                            imageVector = iconForMilestone(badge.iconKey),
                                            contentDescription = badge.title,
                                            tint = if (badge.unlocked) semantic.onPresentContainer else accent,
                                            modifier = Modifier
                                                .size(24.dp)
                                                .graphicsLayer { rotationZ = chimeDeg }
                                        )
                                    }
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(6.dp)
                                    ) {
                                        Surface(
                                            color = if (badge.unlocked) RoyalGold.copy(alpha = 0.24f) else accent.copy(alpha = 0.14f),
                                            shape = RoundedCornerShape(999.dp)
                                        ) {
                                            Text(
                                                text = if (badge.unlocked) "★ UNLOCKED BADGE" else "IN PROGRESS",
                                                style = MaterialTheme.typography.labelSmall,
                                                fontWeight = FontWeight.ExtraBold,
                                                color = if (badge.unlocked) semantic.onPresentContainer else accent,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp)
                                            )
                                        }
                                    }
                                    Spacer(modifier = Modifier.height(3.dp))
                                    Text(
                                        text = badge.title,
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.ExtraBold,
                                        color = MaterialTheme.colorScheme.onSurface
                                    )
                                    Text(
                                        text = "${badge.subtitle} • ${badge.progressText}",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                IconButton(onClick = { inspectedMilestone = null }) {
                                    Icon(
                                        imageVector = Icons.Rounded.Close,
                                        contentDescription = "Close badge preview",
                                        tint = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                            }
                        }

                        if (badge.unlocked) {
                            MiniParticleBurstOverlay(
                                triggerKey = showcaseBurstKey,
                                accentColor = RoyalGold,
                                secondaryColor = semantic.present,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(110.dp)
                            )
                        }
                    }
                }
            }

            // 2-column grid of milestone tiles
            val rows = remember(milestones) { milestones.chunked(2) }
            rows.forEachIndexed { rowIndex, pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    pair.forEachIndexed { colIndex, badge ->
                        MilestoneTile(
                            milestone = badge,
                            tileIndex = rowIndex * 2 + colIndex,
                            appeared = appeared,
                            isSelected = inspectedMilestone?.id == badge.id,
                            onClick = {
                                haptic.performHapticFeedback(
                                    if (badge.unlocked) HapticFeedbackType.LongPress else HapticFeedbackType.TextHandleMove
                                )
                                inspectedMilestone = badge
                                if (badge.unlocked) {
                                    showcaseBurstKey++
                                }
                            },
                            modifier = Modifier.weight(1f)
                        )
                    }
                    if (pair.size == 1) {
                        Spacer(modifier = Modifier.weight(1f))
                    }
                }
            }
        }
    }
}

private fun iconForMilestone(iconKey: String): ImageVector = when (iconKey) {
    "flame" -> Icons.Rounded.LocalFireDepartment
    "bolt" -> Icons.Rounded.Bolt
    "shield" -> Icons.Rounded.Shield
    "star" -> Icons.Rounded.Star
    "calendar" -> Icons.Rounded.CalendarMonth
    else -> Icons.Rounded.Verified
}

@Composable
private fun MilestoneTile(
    milestone: AttendanceMilestone,
    tileIndex: Int,
    appeared: Boolean,
    isSelected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val semantic = LocalAttendanceColors.current
    var tileVisible by remember(milestone.id) { mutableStateOf(false) }
    var tileBurstKey by remember(milestone.id) { mutableIntStateOf(0) }
    LaunchedEffect(appeared, milestone.id) {
        if (appeared) {
            delay(tileIndex * 55L)
            tileVisible = true
        }
    }
    val animatedScale by animateFloatAsState(
        targetValue = if (tileVisible) 1f else 0.86f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioMediumBouncy,
            stiffness = Spring.StiffnessMediumLow
        ),
        label = "milestone_pop_${milestone.id}"
    )
    val animatedAlpha by animateFloatAsState(
        targetValue = if (tileVisible) 1f else 0f,
        animationSpec = spring(stiffness = Spring.StiffnessMediumLow),
        label = "milestone_alpha_${milestone.id}"
    )
    val animatedProgress by animateFloatAsState(
        targetValue = if (tileVisible) milestone.progressFraction else 0f,
        animationSpec = spring(
            dampingRatio = Spring.DampingRatioLowBouncy,
            stiffness = Spring.StiffnessVeryLow
        ),
        label = "milestone_progress_${milestone.id}"
    )

    val containerBg = if (milestone.unlocked) {
        semantic.presentContainer.copy(alpha = 0.58f)
    } else {
        MaterialTheme.colorScheme.surfaceContainerLow
    }
    val borderBrush = when {
        isSelected && milestone.unlocked -> Brush.linearGradient(listOf(RoyalGold, semantic.present))
        milestone.unlocked -> Brush.linearGradient(
            listOf(
                semantic.present.copy(alpha = 0.58f),
                RoyalGold.copy(alpha = 0.48f)
            )
        )
        isSelected -> Brush.linearGradient(
            listOf(
                MaterialTheme.colorScheme.primary,
                MaterialTheme.colorScheme.secondary
            )
        )
        else -> Brush.linearGradient(
            listOf(
                MaterialTheme.colorScheme.outlineVariant,
                MaterialTheme.colorScheme.outlineVariant
            )
        )
    }
    val iconTint = if (milestone.unlocked) {
        semantic.present
    } else {
        MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f)
    }
    val iconVector = iconForMilestone(milestone.iconKey)

    Box(modifier = modifier, contentAlignment = Alignment.Center) {
        Surface(
            color = containerBg,
            shape = RoundedCornerShape(18.dp),
            modifier = Modifier
                .fillMaxWidth()
                .graphicsLayer {
                    scaleX = animatedScale
                    scaleY = animatedScale
                    alpha = animatedAlpha
                }
                .border(
                    width = if (isSelected) 1.8.dp else 1.dp,
                    brush = borderBrush,
                    shape = RoundedCornerShape(18.dp)
                )
                .clip(RoundedCornerShape(18.dp))
                .then(
                    if (milestone.unlocked) {
                        Modifier.specularSheenSweep(
                            triggerKey = milestone.id to tileBurstKey,
                            maxAlpha = 0.22f
                        )
                    } else {
                        Modifier
                    }
                )
                .bouncyClickable(pressedScale = 0.94f) {
                    if (milestone.unlocked) tileBurstKey++
                    onClick()
                }
                .testTag("milestone_tile_${milestone.id}")
        ) {
            Column(
                modifier = Modifier.padding(12.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp)
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Surface(
                        color = if (milestone.unlocked) semantic.present.copy(alpha = 0.18f) else MaterialTheme.colorScheme.surfaceVariant,
                        shape = CircleShape,
                        modifier = Modifier.size(34.dp)
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = iconVector,
                                contentDescription = milestone.title,
                                tint = iconTint,
                                modifier = Modifier.size(18.dp)
                            )
                        }
                    }
                    if (!milestone.unlocked) {
                        Icon(
                            imageVector = Icons.Rounded.Lock,
                            contentDescription = "Locked",
                            tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
                            modifier = Modifier.size(14.dp)
                        )
                    } else {
                        Icon(
                            imageVector = Icons.Rounded.AutoAwesome,
                            contentDescription = "Unlocked",
                            tint = RoyalGold,
                            modifier = Modifier.size(15.dp)
                        )
                    }
                }

                Text(
                    text = milestone.title,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Text(
                    text = milestone.subtitle,
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )

                LinearProgressIndicator(
                    progress = { animatedProgress },
                    color = if (milestone.unlocked) semantic.present else MaterialTheme.colorScheme.primary,
                    trackColor = MaterialTheme.colorScheme.surfaceVariant,
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(6.dp)
                        .clip(RoundedCornerShape(50))
                )

                Text(
                    text = milestone.progressText,
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (milestone.unlocked) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (milestone.unlocked) semantic.onPresentContainer else MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        if (milestone.unlocked) {
            MiniParticleBurstOverlay(
                triggerKey = tileBurstKey,
                accentColor = RoyalGold,
                secondaryColor = StatusOrange,
                modifier = Modifier.size(120.dp)
            )
        }
    }
}
