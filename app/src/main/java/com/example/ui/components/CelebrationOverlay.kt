package com.example.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.TrendingUp
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.WorkspacePremium
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.CelebrationEvent
import com.example.data.CelebrationType
import com.example.ui.theme.RoyalGold
import com.example.ui.theme.StatusBlue
import com.example.ui.theme.StatusGreen
import com.example.ui.theme.StatusOrange
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

private enum class ParticleShape {
    CONFETTI_RIBBON,
    FOUR_POINT_STAR,
    SOLAR_EMBER,
    RING_SPARK
}

private data class CelebrationParticle(
    val originXFrac: Float, // 0f..1f across emitter canvas width
    val originYFrac: Float, // 0f..1f across emitter canvas height
    val vx: Float,          // horizontal velocity factor (-1.2f..1.2f)
    val vy: Float,          // initial vertical velocity factor (negative = upward fountain)
    val gravity: Float,     // downward acceleration factor (negative for rising embers)
    val swayAmp: Float,     // horizontal air-current flutter amplitude
    val swayFreq: Float,    // flutter frequency
    val sizeDp: Float,
    val color: Color,
    val shape: ParticleShape,
    val spinDeg: Float,
    val tumbleFreq: Float,
    val delayFrac: Float    // 0f..0.22f staggered emission wave
)

/**
 * 120Hz Multi-Stage Compose Physics Particle Celebration System:
 * - Dual-Wave Particle Choreography (Dual Fountain Cannons + Radial Center Burst + Expanding Shockwave Rings)
 * - Tailored Particle Physics per [CelebrationType]:
 *   - [CelebrationType.STREAK_MILESTONE]: Rising solar embers, 4-point plasma stars, golden-orange shockwave,
 *     and animated [LivingStreakFlameIcon] centerpiece with streak badge.
 *   - [CelebrationType.PERFECT_WEEK]: Royal Gold & Emerald 3D-tumbling metallic confetti ribbons + starbursts.
 *   - [CelebrationType.ELIGIBILITY_RECOVERY]: Emerald & Cyan ascending energy sparks + healing shield pulse ring.
 *   - [CelebrationType.MILESTONE_UNLOCKED]: Amethyst, Gold & Cyan prism stars + ribbon burst.
 * - Interactive Tap-to-Reburst: Tapping anywhere on the celebration card fires a fresh particle wave + haptic pop!
 */
@Composable
fun CelebrationOverlay(
    event: CelebrationEvent?,
    onDismiss: () -> Unit,
    modifier: Modifier = Modifier
) {
    val haptics = LocalHapticFeedback.current
    var reburstTrigger by remember(event) { mutableIntStateOf(0) }
    val burstProgress = remember(event) { Animatable(0f) }
    val shockwaveProgress = remember(event) { Animatable(0f) }
    val cardPopScale = remember(event) { Animatable(0.88f) }
    val iconChimeRotation = rememberChimeRotation(triggerKey = event to reburstTrigger)

    val particles = remember(event, reburstTrigger) {
        if (event == null) emptyList() else buildCelebrationParticles(event.type, seedOffset = reburstTrigger * 37)
    }

    LaunchedEffect(event, reburstTrigger) {
        if (event != null) {
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            launch {
                cardPopScale.snapTo(0.92f)
                cardPopScale.animateTo(
                    targetValue = 1f,
                    animationSpec = spring(
                        dampingRatio = Spring.DampingRatioMediumBouncy,
                        stiffness = Spring.StiffnessMedium
                    )
                )
            }
            launch {
                shockwaveProgress.snapTo(0f)
                shockwaveProgress.animateTo(
                    targetValue = 1f,
                    animationSpec = tween(durationMillis = 1050, easing = LinearOutSlowInEasing)
                )
            }
            burstProgress.snapTo(0f)
            burstProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 2200, easing = FastOutSlowInEasing)
            )
            delay(2800L)
            onDismiss()
        }
    }

    AnimatedVisibility(
        visible = event != null,
        enter = fadeIn(tween(220)) +
            slideInVertically(
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                ),
                initialOffsetY = { -it / 2 }
            ) +
            scaleIn(
                initialScale = 0.86f,
                animationSpec = spring(
                    dampingRatio = Spring.DampingRatioMediumBouncy,
                    stiffness = Spring.StiffnessMediumLow
                )
            ),
        exit = fadeOut(tween(240)) +
            slideOutVertically(tween(240), targetOffsetY = { -it / 2 }) +
            scaleOut(targetScale = 0.92f, animationSpec = tween(220)),
        modifier = modifier
    ) {
        if (event != null) {
            val accent = when (event.type) {
                CelebrationType.STREAK_MILESTONE -> StatusOrange
                CelebrationType.PERFECT_WEEK -> RoyalGold
                CelebrationType.ELIGIBILITY_RECOVERY -> StatusGreen
                CelebrationType.MILESTONE_UNLOCKED -> Color(0xFFC084FC)
            }
            val secondaryAccent = when (event.type) {
                CelebrationType.STREAK_MILESTONE -> RoyalGold
                CelebrationType.PERFECT_WEEK -> StatusGreen
                CelebrationType.ELIGIBILITY_RECOVERY -> StatusBlue
                CelebrationType.MILESTONE_UNLOCKED -> RoyalGold
            }
            val icon = when (event.type) {
                CelebrationType.PERFECT_WEEK -> Icons.Rounded.EmojiEvents
                CelebrationType.STREAK_MILESTONE -> Icons.Rounded.AutoAwesome
                CelebrationType.ELIGIBILITY_RECOVERY -> Icons.AutoMirrored.Rounded.TrendingUp
                CelebrationType.MILESTONE_UNLOCKED -> Icons.Rounded.WorkspacePremium
            }

            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 6.dp)
                    .testTag("celebration_banner"),
                contentAlignment = Alignment.TopCenter
            ) {
                // Spacious unclipped particle stage (260.dp tall) so confetti cannons & rising embers soar freely
                Canvas(
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(270.dp)
                ) {
                    val p = burstProgress.value
                    val sw = shockwaveProgress.value
                    val center = Offset(size.width * 0.5f, size.height * 0.34f)

                    // 1. Expanding Dual Shockwave Rings + Radial Glow Flash
                    if (sw < 0.99f) {
                        val ringAlpha = (1f - sw).coerceIn(0f, 1f)
                        val maxR = size.width * 0.56f
                        drawCircle(
                            brush = Brush.radialGradient(
                                colors = listOf(
                                    accent.copy(alpha = ringAlpha * 0.32f),
                                    secondaryAccent.copy(alpha = ringAlpha * 0.14f),
                                    Color.Transparent
                                ),
                                center = center,
                                radius = (maxR * (0.2f + sw * 0.8f)).coerceAtLeast(1f)
                            ),
                            radius = maxR * (0.2f + sw * 0.8f),
                            center = center
                        )
                        drawCircle(
                            color = accent.copy(alpha = ringAlpha * 0.65f),
                            radius = maxR * (0.14f + sw * 0.78f),
                            center = center,
                            style = Stroke(width = (3.5f * (1f - sw * 0.6f)).dp.toPx())
                        )
                        if (sw > 0.12f) {
                            val sw2 = ((sw - 0.12f) / 0.88f).coerceIn(0f, 1f)
                            drawCircle(
                                color = secondaryAccent.copy(alpha = (1f - sw2) * 0.5f),
                                radius = maxR * (0.10f + sw2 * 0.64f),
                                center = center,
                                style = Stroke(width = 2.dp.toPx())
                            )
                        }
                    }

                    // 2. 72 Physics-Simulated Particles (Ribbons, 4-Point Stars, Rising Solar Embers & Ring Sparks)
                    val spanX = size.width * 0.52f
                    val spanY = size.height * 0.62f
                    particles.forEach { pt ->
                        if (p > pt.delayFrac) {
                            val localT = ((p - pt.delayFrac) / (1f - pt.delayFrac)).coerceIn(0f, 1f)
                            val fade = when {
                                localT < 0.12f -> (localT / 0.12f)
                                localT > 0.68f -> ((1f - localT) / 0.32f)
                                else -> 1f
                            }.coerceIn(0f, 1f)

                            val startX = size.width * pt.originXFrac
                            val startY = size.height * pt.originYFrac
                            val flutterX = sin(localT * pt.swayFreq) * pt.swayAmp.dp.toPx() * localT
                            val x = startX + (pt.vx * spanX * localT) + flutterX
                            val y = startY + (pt.vy * spanY * localT) + (0.5f * pt.gravity * spanY * localT * localT)

                            val baseSizePx = pt.sizeDp.dp.toPx() * (0.55f + 0.45f * fade)
                            val colorWithAlpha = pt.color.copy(alpha = (fade * 0.95f).coerceIn(0f, 1f))

                            when (pt.shape) {
                                ParticleShape.CONFETTI_RIBBON -> {
                                    // 3D tumble effect via cos modulation of ribbon height
                                    val tumbleScaleY = abs(cos(localT * pt.tumbleFreq)).coerceIn(0.22f, 1f)
                                    val w = baseSizePx * 1.65f
                                    val h = baseSizePx * 0.72f * tumbleScaleY
                                    rotate(degrees = pt.spinDeg * localT, pivot = Offset(x, y)) {
                                        drawRoundRect(
                                            color = colorWithAlpha,
                                            topLeft = Offset(x - w / 2f, y - h / 2f),
                                            size = Size(w, h),
                                            cornerRadius = CornerRadius(h / 2f, h / 2f)
                                        )
                                    }
                                }

                                ParticleShape.FOUR_POINT_STAR -> {
                                    rotate(degrees = pt.spinDeg * localT * 0.6f, pivot = Offset(x, y)) {
                                        drawFourPointSparkleStar(
                                            center = Offset(x, y),
                                            outerRadius = baseSizePx * 1.15f,
                                            innerRadius = baseSizePx * 0.36f,
                                            color = colorWithAlpha
                                        )
                                    }
                                }

                                ParticleShape.SOLAR_EMBER -> {
                                    // Glowing core + soft halo
                                    drawCircle(
                                        color = colorWithAlpha.copy(alpha = colorWithAlpha.alpha * 0.34f),
                                        radius = baseSizePx * 1.45f,
                                        center = Offset(x, y)
                                    )
                                    drawCircle(
                                        color = colorWithAlpha,
                                        radius = baseSizePx * 0.78f,
                                        center = Offset(x, y)
                                    )
                                }

                                ParticleShape.RING_SPARK -> {
                                    drawCircle(
                                        color = colorWithAlpha,
                                        radius = baseSizePx * 0.85f,
                                        center = Offset(x, y),
                                        style = Stroke(width = (baseSizePx * 0.28f).coerceAtLeast(1.5f))
                                    )
                                }
                            }
                        }
                    }
                }

                // Foreground Hero Celebration Card (Tap anywhere on card to re-trigger particle burst!)
                Surface(
                    shape = RoundedCornerShape(24.dp),
                    color = Color(0xFF0C1D3D),
                    border = BorderStroke(
                        width = 1.8.dp,
                        brush = Brush.horizontalGradient(
                            colors = listOf(
                                accent.copy(alpha = 0.92f),
                                secondaryAccent.copy(alpha = 0.85f),
                                accent.copy(alpha = 0.92f)
                            )
                        )
                    ),
                    shadowElevation = 12.dp,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 4.dp, vertical = 8.dp)
                        .graphicsLayer {
                            scaleX = cardPopScale.value
                            scaleY = cardPopScale.value
                        }
                        .clip(RoundedCornerShape(24.dp))
                        .specularSheenSweep(triggerKey = event to reburstTrigger, maxAlpha = 0.28f)
                        .clickable(
                            interactionSource = remember { MutableInteractionSource() },
                            indication = null
                        ) {
                            reburstTrigger++
                        }
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                Brush.linearGradient(
                                    colors = listOf(
                                        accent.copy(alpha = 0.18f),
                                        Color(0xFF0C1D3D),
                                        secondaryAccent.copy(alpha = 0.14f)
                                    )
                                )
                            )
                            .padding(horizontal = 16.dp, vertical = 14.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(14.dp)
                        ) {
                            // Animated Hero Centerpiece Medallion
                            Surface(
                                color = accent.copy(alpha = 0.22f),
                                shape = RoundedCornerShape(18.dp),
                                border = BorderStroke(1.2.dp, accent.copy(alpha = 0.55f)),
                                modifier = Modifier.size(54.dp)
                            ) {
                                Box(contentAlignment = Alignment.Center) {
                                    if (event.type == CelebrationType.STREAK_MILESTONE) {
                                        LivingStreakFlameIcon(
                                            streak = (event.streakCount ?: 10).coerceAtLeast(5),
                                            size = 32.dp,
                                            modifier = Modifier.graphicsLayer { rotationZ = iconChimeRotation * 0.5f }
                                        )
                                    } else {
                                        Icon(
                                            imageVector = icon,
                                            contentDescription = null,
                                            tint = accent,
                                            modifier = Modifier
                                                .size(28.dp)
                                                .graphicsLayer { rotationZ = iconChimeRotation }
                                        )
                                    }
                                }
                            }

                            Column(modifier = Modifier.weight(1f)) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Surface(
                                        color = accent.copy(alpha = 0.25f),
                                        shape = RoundedCornerShape(999.dp),
                                        border = BorderStroke(1.dp, accent.copy(alpha = 0.55f))
                                    ) {
                                        Text(
                                            text = event.badgeLabel,
                                            style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.Black),
                                            color = accent,
                                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 3.dp)
                                        )
                                    }
                                    if (event.streakCount != null && event.streakCount > 0) {
                                        Surface(
                                            color = RoyalGold.copy(alpha = 0.20f),
                                            shape = RoundedCornerShape(999.dp)
                                        ) {
                                            Text(
                                                text = "🔥 ${event.streakCount}d",
                                                style = MaterialTheme.typography.labelSmall.copy(fontWeight = FontWeight.ExtraBold),
                                                color = RoyalGold,
                                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                            )
                                        }
                                    }
                                }
                                Spacer(modifier = Modifier.height(4.dp))
                                Text(
                                    text = event.title,
                                    style = MaterialTheme.typography.titleMedium.copy(fontWeight = FontWeight.ExtraBold),
                                    color = Color.White
                                )
                                Text(
                                    text = event.subtitle,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color(0xFFD9E6FF)
                                )
                                Text(
                                    text = "Tap card for extra confetti burst ✨",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = accent.copy(alpha = 0.85f),
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }

                            IconButton(
                                onClick = onDismiss,
                                modifier = Modifier.testTag("celebration_dismiss_button")
                            ) {
                                Icon(
                                    imageVector = Icons.Rounded.Close,
                                    contentDescription = "Dismiss celebration",
                                    tint = Color.White.copy(alpha = 0.78f)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

/**
 * Compact reusable particle burst overlay for local UI elements (such as tapping the Streak pill,
 * unlocking/inspecting a Milestone Badge, or finishing a Swipe Catch-Up stack).
 */
@Composable
fun MiniParticleBurstOverlay(
    triggerKey: Int,
    accentColor: Color = RoyalGold,
    secondaryColor: Color = StatusOrange,
    modifier: Modifier = Modifier
) {
    val progress = remember { Animatable(1f) }
    val particles = remember(triggerKey, accentColor, secondaryColor) {
        val palette = listOf(accentColor, secondaryColor, RoyalGold, Color.White)
        List(28) { idx ->
            val angle = (idx * 137.5f) * (Math.PI.toFloat() / 180f)
            val speed = 0.35f + (idx % 6) * 0.14f
            val shape = when (idx % 4) {
                0 -> ParticleShape.FOUR_POINT_STAR
                1 -> ParticleShape.CONFETTI_RIBBON
                2 -> ParticleShape.SOLAR_EMBER
                else -> ParticleShape.RING_SPARK
            }
            CelebrationParticle(
                originXFrac = 0.5f,
                originYFrac = 0.5f,
                vx = cos(angle) * speed,
                vy = sin(angle) * speed - 0.18f,
                gravity = 0.45f,
                swayAmp = 6f + (idx % 3) * 3f,
                swayFreq = 5f + (idx % 4),
                sizeDp = 3.8f + (idx % 4) * 1.4f,
                color = palette[idx % palette.size],
                shape = shape,
                spinDeg = if (idx % 2 == 0) 320f else -280f,
                tumbleFreq = 6f + (idx % 4) * 2f,
                delayFrac = (idx % 4) * 0.03f
            )
        }
    }

    LaunchedEffect(triggerKey) {
        if (triggerKey > 0) {
            progress.snapTo(0f)
            progress.animateTo(
                targetValue = 1f,
                animationSpec = tween(durationMillis = 1050, easing = FastOutSlowInEasing)
            )
        }
    }

    if (triggerKey > 0 && progress.value < 0.99f) {
        Canvas(modifier = modifier) {
            val p = progress.value
            val cx = size.width * 0.5f
            val cy = size.height * 0.5f
            val radiusSpan = size.minDimension * 0.62f

            // Expanding pulse ring
            val ringAlpha = (1f - p).coerceIn(0f, 1f) * 0.55f
            drawCircle(
                color = accentColor.copy(alpha = ringAlpha),
                radius = radiusSpan * (0.15f + p * 0.85f),
                center = Offset(cx, cy),
                style = Stroke(width = 2.dp.toPx())
            )

            particles.forEach { pt ->
                if (p > pt.delayFrac) {
                    val localT = ((p - pt.delayFrac) / (1f - pt.delayFrac)).coerceIn(0f, 1f)
                    val fade = (1f - localT).coerceIn(0f, 1f)
                    val x = cx + pt.vx * radiusSpan * localT
                    val y = cy + pt.vy * radiusSpan * localT + (0.5f * pt.gravity * radiusSpan * localT * localT)
                    val sz = pt.sizeDp.dp.toPx() * (0.45f + 0.55f * fade)
                    val c = pt.color.copy(alpha = fade * 0.95f)
                    when (pt.shape) {
                        ParticleShape.FOUR_POINT_STAR -> {
                            rotate(degrees = pt.spinDeg * localT, pivot = Offset(x, y)) {
                                drawFourPointSparkleStar(
                                    center = Offset(x, y),
                                    outerRadius = sz * 1.15f,
                                    innerRadius = sz * 0.36f,
                                    color = c
                                )
                            }
                        }
                        ParticleShape.CONFETTI_RIBBON -> {
                            val w = sz * 1.45f
                            val h = sz * 0.6f
                            rotate(degrees = pt.spinDeg * localT, pivot = Offset(x, y)) {
                                drawRoundRect(
                                    color = c,
                                    topLeft = Offset(x - w / 2f, y - h / 2f),
                                    size = Size(w, h),
                                    cornerRadius = CornerRadius(h / 2f, h / 2f)
                                )
                            }
                        }
                        else -> {
                            drawCircle(
                                color = c,
                                radius = sz * 0.72f,
                                center = Offset(x, y)
                            )
                        }
                    }
                }
            }
        }
    }
}

private fun buildCelebrationParticles(
    type: CelebrationType,
    seedOffset: Int = 0
): List<CelebrationParticle> {
    val palette = when (type) {
        CelebrationType.STREAK_MILESTONE -> listOf(
            StatusOrange,
            RoyalGold,
            Color(0xFFFF6B35),
            Color(0xFFFDE047),
            Color.White
        )
        CelebrationType.PERFECT_WEEK -> listOf(
            RoyalGold,
            StatusGreen,
            Color(0xFF38BDF8),
            Color(0xFFF472B6),
            Color.White
        )
        CelebrationType.ELIGIBILITY_RECOVERY -> listOf(
            StatusGreen,
            Color(0xFF34D399),
            StatusBlue,
            RoyalGold,
            Color.White
        )
        CelebrationType.MILESTONE_UNLOCKED -> listOf(
            Color(0xFFC084FC),
            RoyalGold,
            Color(0xFF38BDF8),
            StatusGreen,
            Color.White
        )
    }

    return List(72) { rawIdx ->
        val idx = rawIdx + seedOffset
        val isLeftCannon = rawIdx % 3 == 0
        val isRightCannon = rawIdx % 3 == 1
        // Wave 1: Left & right angled fountain cannons; Wave 2: Central radial supernova
        val originX = when {
            isLeftCannon -> 0.14f + (rawIdx % 4) * 0.03f
            isRightCannon -> 0.86f - (rawIdx % 4) * 0.03f
            else -> 0.50f
        }
        val originY = when {
            isLeftCannon || isRightCannon -> 0.44f
            else -> 0.32f
        }

        val goldenAngle = (idx * 137.508f) * (Math.PI.toFloat() / 180f)
        val speed = 0.42f + ((rawIdx % 7) * 0.14f)

        val vx = when {
            isLeftCannon -> (0.25f + (rawIdx % 5) * 0.16f)
            isRightCannon -> -(0.25f + (rawIdx % 5) * 0.16f)
            else -> cos(goldenAngle) * speed * 1.15f
        }

        val isRisingEmber = type == CelebrationType.STREAK_MILESTONE && (rawIdx % 3 == 2)
        val vy = when {
            isRisingEmber -> -(0.55f + (rawIdx % 5) * 0.18f)
            isLeftCannon || isRightCannon -> -(0.65f + (rawIdx % 6) * 0.14f)
            else -> sin(goldenAngle) * speed * 0.85f - 0.25f
        }

        val gravity = when {
            isRisingEmber -> -0.15f // solar embers float upward with thermal lift
            type == CelebrationType.ELIGIBILITY_RECOVERY && rawIdx % 4 == 0 -> 0.35f
            else -> 1.15f
        }

        val shape = when (type) {
            CelebrationType.STREAK_MILESTONE -> when (rawIdx % 4) {
                0 -> ParticleShape.SOLAR_EMBER
                1 -> ParticleShape.FOUR_POINT_STAR
                2 -> ParticleShape.CONFETTI_RIBBON
                else -> ParticleShape.RING_SPARK
            }
            CelebrationType.PERFECT_WEEK -> when (rawIdx % 4) {
                0, 1 -> ParticleShape.CONFETTI_RIBBON
                2 -> ParticleShape.FOUR_POINT_STAR
                else -> ParticleShape.RING_SPARK
            }
            CelebrationType.ELIGIBILITY_RECOVERY -> when (rawIdx % 4) {
                0 -> ParticleShape.FOUR_POINT_STAR
                1 -> ParticleShape.SOLAR_EMBER
                2 -> ParticleShape.RING_SPARK
                else -> ParticleShape.CONFETTI_RIBBON
            }
            CelebrationType.MILESTONE_UNLOCKED -> when (rawIdx % 3) {
                0 -> ParticleShape.FOUR_POINT_STAR
                1 -> ParticleShape.CONFETTI_RIBBON
                else -> ParticleShape.RING_SPARK
            }
        }

        CelebrationParticle(
            originXFrac = originX,
            originYFrac = originY,
            vx = vx,
            vy = vy,
            gravity = gravity,
            swayAmp = 8f + (rawIdx % 5) * 3.5f,
            swayFreq = 4.5f + (rawIdx % 4) * 1.8f,
            sizeDp = 4.2f + (rawIdx % 5) * 1.6f,
            color = palette[rawIdx % palette.size],
            shape = shape,
            spinDeg = if (rawIdx % 2 == 0) 420f else -360f,
            tumbleFreq = 6f + (rawIdx % 5) * 2.2f,
            delayFrac = (rawIdx / 24) * 0.08f + (rawIdx % 4) * 0.015f
        )
    }
}

private fun DrawScope.drawFourPointSparkleStar(
    center: Offset,
    outerRadius: Float,
    innerRadius: Float,
    color: Color
) {
    val path = Path().apply {
        for (i in 0 until 8) {
            val r = if (i % 2 == 0) outerRadius else innerRadius
            val angle = (i * 45.0) * (Math.PI / 180.0)
            val px = center.x + (r * cos(angle)).toFloat()
            val py = center.y + (r * sin(angle)).toFloat()
            if (i == 0) moveTo(px, py) else lineTo(px, py)
        }
        close()
    }
    drawPath(path = path, color = color)
}
