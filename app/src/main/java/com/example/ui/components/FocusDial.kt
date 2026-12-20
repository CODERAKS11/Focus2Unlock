package com.example.ui.components

import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.ui.SessionPhase
import com.example.ui.theme.JetBrainsMonoFontFamily
import kotlin.math.cos
import kotlin.math.sin

@Composable
fun FocusDial(
    progress: Float,
    remainingSeconds: Int,
    phase: SessionPhase,
    tagLabel: String,
    modifier: Modifier = Modifier,
    isZenMode: Boolean = false,
    overtimeSeconds: Int = 0,
    isOvertime: Boolean = false
) {
    val dialCd = stringResource(R.string.cd_focus_dial)
    val animatedProgress by animateFloatAsState(
        targetValue = progress.coerceIn(0f, 1f),
        animationSpec = spring(stiffness = Spring.StiffnessLow, dampingRatio = Spring.DampingRatioNoBouncy),
        label = "dial_progress"
    )

    val infiniteTransition = rememberInfiniteTransition(label = "halo_pulse")
    val pulseScale by infiniteTransition.animateFloat(
        initialValue = 0.96f,
        targetValue = 1.05f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_scale"
    )
    val pulseAlpha by infiniteTransition.animateFloat(
        initialValue = 0.14f,
        targetValue = 0.30f,
        animationSpec = infiniteRepeatable(
            animation = tween(durationMillis = 3200, easing = FastOutSlowInEasing),
            repeatMode = RepeatMode.Reverse
        ),
        label = "pulse_alpha"
    )

    val primaryColor = MaterialTheme.colorScheme.primary
    val completedColor = MaterialTheme.colorScheme.secondary
    val warningColor = MaterialTheme.colorScheme.error
    val trackColor = MaterialTheme.colorScheme.outlineVariant
    val tickInactiveColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.32f)
    val innerSurfaceColor = if (isZenMode) Color(0xFF0A0B0E) else MaterialTheme.colorScheme.surfaceContainerLow

    val activeAccent = when {
        isOvertime -> completedColor
        phase is SessionPhase.Completed -> completedColor
        phase is SessionPhase.GraceWarning -> warningColor
        phase is SessionPhase.WaitingForFlip -> primaryColor
        phase is SessionPhase.Paused -> MaterialTheme.colorScheme.onSurfaceVariant
        else -> primaryColor
    }

    val effectiveArcProgress = when (phase) {
        is SessionPhase.GraceWarning -> phase.fractionLeft.coerceIn(0f, 1f)
        is SessionPhase.WaitingForFlip -> phase.fractionLeft.coerceIn(0f, 1f)
        else -> animatedProgress
    }

    val isBreathing = phase is SessionPhase.Running ||
        phase is SessionPhase.HoldingToStart ||
        phase is SessionPhase.WaitingForFlip

    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .widthIn(max = 310.dp)
            .aspectRatio(1f)
            .semantics { contentDescription = dialCd }
    ) {
        Canvas(modifier = Modifier.fillMaxSize()) {
            val minDim = size.minDimension
            val center = Offset(size.width / 2f, size.height / 2f)
            val outerRadius = minDim * 0.44f
            val innerDiscRadius = minDim * 0.355f
            val strokeWidth = minDim * 0.032f

            // Ambient radial glow behind the dial.
            val glowAlpha = when {
                isZenMode -> pulseAlpha * 0.7f
                isBreathing -> pulseAlpha
                phase is SessionPhase.Completed -> 0.24f
                phase is SessionPhase.GraceWarning -> 0.28f
                else -> 0.10f
            }
            val glowRadius = outerRadius * (if (isBreathing) 1.24f * pulseScale else 1.15f)
            drawCircle(
                brush = Brush.radialGradient(
                    colors = listOf(
                        activeAccent.copy(alpha = glowAlpha),
                        Color.Transparent
                    ),
                    center = center,
                    radius = glowRadius
                ),
                radius = glowRadius,
                center = center
            )

            // Recessed inner dial face.
            drawCircle(
                color = innerSurfaceColor,
                radius = innerDiscRadius,
                center = center
            )

            // 60 crisp precision watchmaker ticks.
            val tickOuter = outerRadius + minDim * 0.045f
            for (i in 0 until 60) {
                val angleDeg = i * 6f - 90f
                val angleRad = Math.toRadians(angleDeg.toDouble())
                val isMajor = i % 5 == 0
                val tickInner = tickOuter - if (isMajor) minDim * 0.036f else minDim * 0.018f
                val start = Offset(
                    x = center.x + (cos(angleRad) * tickInner).toFloat(),
                    y = center.y + (sin(angleRad) * tickInner).toFloat()
                )
                val end = Offset(
                    x = center.x + (cos(angleRad) * tickOuter).toFloat(),
                    y = center.y + (sin(angleRad) * tickOuter).toFloat()
                )
                val filled = (i / 60f) <= effectiveArcProgress
                drawLine(
                    color = if (filled && phase !is SessionPhase.Idle) {
                        activeAccent.copy(alpha = if (isMajor) 0.9f else 0.55f)
                    } else {
                        tickInactiveColor.copy(alpha = if (isMajor) 0.55f else 0.24f)
                    },
                    start = start,
                    end = end,
                    strokeWidth = if (isMajor) 3.2f else 1.8f,
                    cap = StrokeCap.Round
                )
            }

            // Track ring.
            drawCircle(
                color = trackColor.copy(alpha = if (isZenMode) 0.35f else 0.7f),
                radius = outerRadius,
                center = center,
                style = Stroke(width = strokeWidth)
            )

            // Progress arc.
            val sweepAngle = effectiveArcProgress * 360f
            val arcTopLeft = Offset(center.x - outerRadius, center.y - outerRadius)
            val arcSize = Size(outerRadius * 2f, outerRadius * 2f)
            if (sweepAngle > 0.5f) {
                drawArc(
                    color = activeAccent,
                    startAngle = -90f,
                    sweepAngle = sweepAngle,
                    useCenter = false,
                    topLeft = arcTopLeft,
                    size = arcSize,
                    style = Stroke(width = strokeWidth, cap = StrokeCap.Round)
                )

                // Small glowing indicator knob at the leading tip of the arc when active.
                if (phase !is SessionPhase.Idle && phase !is SessionPhase.Completed) {
                    val tipRad = Math.toRadians((-90f + sweepAngle).toDouble())
                    val tipCenter = Offset(
                        x = center.x + (cos(tipRad) * outerRadius).toFloat(),
                        y = center.y + (sin(tipRad) * outerRadius).toFloat()
                    )
                    drawCircle(
                        color = activeAccent.copy(alpha = 0.35f),
                        radius = strokeWidth * 1.15f,
                        center = tipCenter
                    )
                    drawCircle(
                        color = Color.White.copy(alpha = 0.92f),
                        radius = strokeWidth * 0.42f,
                        center = tipCenter
                    )
                }
            }
        }

        // Center digital readout.
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.padding(horizontal = 24.dp)
        ) {
            when (phase) {
                is SessionPhase.WaitingForFlip -> {
                    Icon(
                        imageVector = Icons.Rounded.ScreenRotation,
                        contentDescription = null,
                        tint = primaryColor,
                        modifier = Modifier.size(30.dp)
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "${phase.secondsLeft}s",
                        style = MaterialTheme.typography.displayLarge.copy(
                            fontSize = 52.sp,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontFeatureSettings = "tnum"
                        ),
                        color = primaryColor
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.waiting_flip_title, phase.secondsLeft),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }

                is SessionPhase.Completed -> {
                    Icon(
                        imageVector = Icons.Rounded.CheckCircle,
                        contentDescription = null,
                        tint = completedColor,
                        modifier = Modifier.size(38.dp)
                    )
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = stringResource(R.string.label_minutes_format, phase.completedMinutes),
                        style = MaterialTheme.typography.headlineMedium,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.label_session_saved_note),
                        style = MaterialTheme.typography.bodySmall,
                        color = completedColor
                    )
                }

                is SessionPhase.GraceWarning -> {
                    Icon(
                        imageVector = Icons.Rounded.WarningAmber,
                        contentDescription = null,
                        tint = warningColor,
                        modifier = Modifier.size(32.dp)
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = formatCountdown(remainingSeconds),
                        style = MaterialTheme.typography.displayLarge.copy(
                            fontSize = 44.sp,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontFeatureSettings = "tnum"
                        ),
                        color = warningColor
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.label_grace_countdown, phase.secondsLeft),
                        style = MaterialTheme.typography.labelLarge,
                        color = warningColor
                    )
                }

                is SessionPhase.HoldingToStart -> {
                    Icon(
                        imageVector = Icons.Rounded.ScreenRotation,
                        contentDescription = null,
                        tint = primaryColor,
                        modifier = Modifier.size(28.dp)
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = "${(phase.progress * 100).toInt()}%",
                        style = MaterialTheme.typography.displayLarge.copy(
                            fontSize = 46.sp,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontFeatureSettings = "tnum"
                        ),
                        color = primaryColor
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.sensor_status_flipping),
                        style = MaterialTheme.typography.labelMedium,
                        color = primaryColor
                    )
                }

                else -> {
                    Text(
                        text = tagLabel.uppercase(),
                        style = MaterialTheme.typography.labelSmall.copy(
                            letterSpacing = 1.6.sp,
                            fontWeight = FontWeight.Medium
                        ),
                        color = if (isZenMode) primaryColor.copy(alpha = 0.72f)
                        else MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = if (isOvertime) "+${formatCountdown(overtimeSeconds)}" else formatCountdown(remainingSeconds),
                        style = MaterialTheme.typography.displayLarge.copy(
                            fontSize = if (isOvertime) 46.sp else 50.sp,
                            lineHeight = 54.sp,
                            fontFamily = JetBrainsMonoFontFamily,
                            fontFeatureSettings = "tnum"
                        ),
                        color = if (isOvertime) completedColor else if (isZenMode) Color(0xFFEAE5DC) else MaterialTheme.colorScheme.onBackground
                    )
                    Spacer(Modifier.height(6.dp))
                    val caption = when {
                        isOvertime && phase is SessionPhase.Running -> stringResource(R.string.label_overtime_caption)
                        phase is SessionPhase.Running -> stringResource(R.string.label_zen_focus_active)
                        phase is SessionPhase.Paused -> stringResource(R.string.focus_subtitle_paused)
                        else -> stringResource(R.string.sensor_status_ready)
                    }
                    Text(
                        text = caption,
                        style = MaterialTheme.typography.labelMedium,
                        color = when {
                            isOvertime -> completedColor.copy(alpha = if (isZenMode) 0.78f else 0.95f)
                            phase is SessionPhase.Running -> primaryColor.copy(alpha = if (isZenMode) 0.7f else 0.95f)
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        }
                    )
                }
            }
        }
    }
}

fun formatCountdown(totalSeconds: Int): String {
    val safe = totalSeconds.coerceAtLeast(0)
    val mins = safe / 60
    val secs = safe % 60
    return "%02d:%02d".format(mins, secs)
}
