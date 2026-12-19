package com.example.ui.screens

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.HelpOutline
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.ScreenRotation
import androidx.compose.material.icons.rounded.SensorsOff
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.CycleState
import com.example.data.FocusTag
import com.example.ui.FocusUiState
import com.example.ui.SessionPhase
import com.example.ui.components.FocusDial
import com.example.ui.theme.JetBrainsMonoFontFamily

private val DURATION_PRESETS = listOf(15, 25, 45, 60)

@Composable
fun FocusScreen(
    uiState: FocusUiState,
    onSelectTag: (FocusTag) -> Unit,
    onSelectDuration: (Int) -> Unit,
    onOpenDurationSheet: () -> Unit,
    onStartManual: () -> Unit,
    onStartFlippedZen: () -> Unit,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onCancelWaitingForFlip: () -> Unit,
    onKeepFocusingFromLift: () -> Unit,
    onRequestEndEarly: () -> Unit,
    onConfirmEndEarly: () -> Unit,
    onDismissEndEarly: () -> Unit,
    onEnterZenOverlay: () -> Unit,
    onResetAfterComplete: () -> Unit,
    onOpenGuide: () -> Unit,
    onUseReward: () -> Unit,
    onLockNow: () -> Unit,
    onOpenLockSetup: () -> Unit,
    modifier: Modifier = Modifier
) {
    val selectedTagLabel = stringResource(uiState.selectedTag.labelRes)

    Box(
        contentAlignment = Alignment.TopCenter,
        modifier = modifier.fillMaxSize()
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier
                .fillMaxSize()
                .widthIn(max = 560.dp)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(top = 12.dp, bottom = 24.dp)
        ) {
            FocusHeader(
                streakDays = uiState.stats.currentStreakDays,
                onOpenGuide = onOpenGuide
            )

            Spacer(Modifier.height(12.dp))

            FlipSensorStatusPill(uiState = uiState)

            Spacer(Modifier.height(12.dp))

            SocialLockBanner(
                uiState = uiState,
                onUseReward = onUseReward,
                onLockNow = onLockNow,
                onOpenLockSetup = onOpenLockSetup
            )

            Spacer(Modifier.height(14.dp))

            FocusDial(
                progress = uiState.dialProgress,
                remainingSeconds = uiState.remainingSeconds,
                phase = uiState.phase,
                tagLabel = selectedTagLabel,
                modifier = Modifier.padding(vertical = 4.dp)
            )

            Spacer(Modifier.height(10.dp))

            val subtitleRes = when {
                uiState.phase is SessionPhase.WaitingForFlip -> R.string.waiting_flip_subtitle
                uiState.phase is SessionPhase.HoldingToStart -> R.string.focus_subtitle_holding
                uiState.phase is SessionPhase.Running -> R.string.focus_subtitle_running
                uiState.phase is SessionPhase.GraceWarning -> R.string.focus_subtitle_grace
                uiState.phase is SessionPhase.Paused -> R.string.focus_subtitle_paused
                uiState.phase is SessionPhase.Completed -> R.string.focus_subtitle_completed
                uiState.settings.flipToStartEnabled && uiState.sensorReading.hasAccelerometer ->
                    R.string.focus_subtitle_ready
                else -> R.string.focus_subtitle_manual
            }
            Text(
                text = stringResource(subtitleRes),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center
            )

            Spacer(Modifier.height(22.dp))

            val controlKey = when {
                uiState.phase is SessionPhase.Completed -> 3
                uiState.phase is SessionPhase.WaitingForFlip -> 2
                uiState.isSessionActive -> 1
                else -> 0
            }

            AnimatedContent(
                targetState = controlKey,
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "focus_controls_transition"
            ) { key ->
                when (key) {
                    3 -> CompletedControls(onFocusAgain = onResetAfterComplete)
                    2 -> WaitingForFlipControls(
                        onFlipNow = onStartFlippedZen,
                        onCancel = onCancelWaitingForFlip
                    )
                    1 -> ActiveSessionControls(
                        phase = uiState.phase,
                        onPause = onPause,
                        onResume = onResume,
                        onEnterZen = onEnterZenOverlay,
                        onRequestEndEarly = onRequestEndEarly
                    )
                    else -> IdleSetupControls(
                        selectedTag = uiState.selectedTag,
                        selectedDurationMinutes = uiState.selectedDurationMinutes,
                        onSelectTag = onSelectTag,
                        onSelectDuration = onSelectDuration,
                        onOpenDurationSheet = onOpenDurationSheet,
                        onStartManual = onStartManual,
                        onStartFlippedZen = onStartFlippedZen
                    )
                }
            }
        }
    }

    if (uiState.showLiftedConfirmDialog) {
        val leftFormatted = com.example.ui.components.formatCountdown(uiState.remainingSeconds)
        AlertDialog(
            onDismissRequest = onKeepFocusingFromLift,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = {
                Text(
                    text = stringResource(R.string.dialog_lifted_title),
                    style = MaterialTheme.typography.headlineMedium
                )
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = stringResource(R.string.dialog_lifted_remaining, leftFormatted),
                        style = MaterialTheme.typography.titleMedium.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontFeatureSettings = "tnum"
                        ),
                        color = MaterialTheme.colorScheme.primary
                    )
                    Text(
                        text = stringResource(R.string.dialog_lifted_question),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = stringResource(R.string.dialog_lifted_auto_end, uiState.liftedCountdownSeconds),
                        style = MaterialTheme.typography.labelMedium.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontFeatureSettings = "tnum"
                        ),
                        color = MaterialTheme.colorScheme.error
                    )
                    LinearProgressIndicator(
                        progress = { uiState.liftedCountdownFraction.coerceIn(0f, 1f) },
                        color = MaterialTheme.colorScheme.error,
                        trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                        strokeCap = StrokeCap.Round,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(6.dp)
                            .clip(CircleShape)
                            .testTag("lifted_countdown_bar")
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = onKeepFocusingFromLift,
                    shape = CircleShape,
                    modifier = Modifier.testTag("lifted_keep_focusing_button")
                ) {
                    Text(text = stringResource(R.string.action_keep_focusing))
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onConfirmEndEarly,
                    modifier = Modifier.testTag("lifted_end_focus_button")
                ) {
                    Text(
                        text = stringResource(R.string.action_end_focus),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        )
    }

    if (uiState.showEndEarlyDialog) {
        val elapsedMins = (uiState.elapsedSeconds / 60).coerceAtLeast(if (uiState.elapsedSeconds > 0) 1 else 0)
        AlertDialog(
            onDismissRequest = onDismissEndEarly,
            containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
            title = {
                Text(
                    text = stringResource(R.string.dialog_end_early_title),
                    style = MaterialTheme.typography.titleLarge
                )
            },
            text = {
                Text(
                    text = stringResource(R.string.dialog_end_early_desc, elapsedMins),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            },
            confirmButton = {
                TextButton(
                    onClick = onConfirmEndEarly,
                    modifier = Modifier.testTag("confirm_end_early_button")
                ) {
                    Text(
                        text = stringResource(R.string.action_finish),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            },
            dismissButton = {
                TextButton(
                    onClick = onDismissEndEarly,
                    modifier = Modifier.testTag("cancel_end_early_button")
                ) {
                    Text(text = stringResource(R.string.action_keep_focusing))
                }
            }
        )
    }
}

@Composable
private fun FocusHeader(
    streakDays: Int,
    onOpenGuide: () -> Unit
) {
    val primary = MaterialTheme.colorScheme.primary
    val emblemCd = stringResource(R.string.cd_app_emblem)
    val streakCd = stringResource(R.string.cd_streak_badge)

    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Canvas(
                modifier = Modifier
                    .size(28.dp)
                    .semantics { contentDescription = emblemCd }
            ) {
                drawCircle(
                    color = primary,
                    radius = size.minDimension * 0.44f,
                    style = Stroke(width = 3.2f)
                )
                drawLine(
                    color = primary,
                    start = Offset(size.width * 0.28f, size.height * 0.5f),
                    end = Offset(size.width * 0.72f, size.height * 0.5f),
                    strokeWidth = 4.2f,
                    cap = StrokeCap.Round
                )
            }
            Spacer(Modifier.width(10.dp))
            Text(
                text = stringResource(R.string.app_name),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.semantics { contentDescription = streakCd }
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                ) {
                    Icon(
                        imageVector = Icons.Rounded.LocalFireDepartment,
                        contentDescription = null,
                        tint = if (streakDays > 0) primary else MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(16.dp)
                    )
                    Spacer(Modifier.width(4.dp))
                    Text(
                        text = stringResource(R.string.label_streak_format, streakDays),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }
            }
            Spacer(Modifier.width(4.dp))
            IconButton(
                onClick = onOpenGuide,
                modifier = Modifier.testTag("guide_info_button")
            ) {
                Icon(
                    imageVector = Icons.Outlined.HelpOutline,
                    contentDescription = stringResource(R.string.cd_how_it_works),
                    tint = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

@Composable
private fun FlipSensorStatusPill(uiState: FocusUiState) {
    val reading = uiState.sensorReading
    val (labelRes, dotColor, icon) = when {
        !reading.hasAccelerometer -> Triple(
            R.string.sensor_status_unavailable,
            MaterialTheme.colorScheme.onSurfaceVariant,
            Icons.Rounded.SensorsOff
        )

        !uiState.settings.flipToStartEnabled -> Triple(
            R.string.sensor_status_paused_sensor,
            MaterialTheme.colorScheme.onSurfaceVariant,
            Icons.Rounded.ScreenRotation
        )

        uiState.phase is SessionPhase.HoldingToStart -> Triple(
            R.string.sensor_status_flipping,
            MaterialTheme.colorScheme.primary,
            Icons.Rounded.ScreenRotation
        )

        reading.isFaceDown -> Triple(
            R.string.sensor_status_face_down,
            MaterialTheme.colorScheme.secondary,
            Icons.Rounded.ScreenRotation
        )

        else -> Triple(
            R.string.sensor_status_ready,
            MaterialTheme.colorScheme.primary,
            Icons.Rounded.ScreenRotation
        )
    }

    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 7.dp)
        ) {
            Box(
                modifier = Modifier
                    .size(8.dp)
                    .clip(CircleShape)
                    .background(dotColor)
            )
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = dotColor,
                modifier = Modifier.size(16.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(labelRes),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onBackground
            )
        }
    }
}

@Composable
private fun IdleSetupControls(
    selectedTag: FocusTag,
    selectedDurationMinutes: Int,
    onSelectTag: (FocusTag) -> Unit,
    onSelectDuration: (Int) -> Unit,
    onOpenDurationSheet: () -> Unit,
    onStartManual: () -> Unit,
    onStartFlippedZen: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth()
    ) {
        // Intention selector
        Text(
            text = stringResource(R.string.label_intention),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
        )
        Spacer(Modifier.height(6.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            FocusTag.entries.forEach { tag ->
                val selected = tag == selectedTag
                FilterChip(
                    selected = selected,
                    onClick = { onSelectTag(tag) },
                    label = {
                        Text(
                            text = stringResource(tag.labelRes),
                            style = MaterialTheme.typography.labelMedium
                        )
                    },
                    leadingIcon = {
                        Icon(
                            imageVector = tag.icon,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp)
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                        selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    border = FilterChipDefaults.filterChipBorder(
                        enabled = true,
                        selected = selected,
                        borderColor = MaterialTheme.colorScheme.outlineVariant,
                        selectedBorderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)
                    ),
                    modifier = Modifier.testTag("tag_chip_${tag.name.lowercase()}")
                )
            }
        }

        Spacer(Modifier.height(14.dp))

        // Duration selector
        Text(
            text = stringResource(R.string.label_duration),
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp)
        )
        Spacer(Modifier.height(6.dp))
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState())
        ) {
            DURATION_PRESETS.forEach { mins ->
                val selected = mins == selectedDurationMinutes
                FilterChip(
                    selected = selected,
                    onClick = { onSelectDuration(mins) },
                    label = {
                        Text(
                            text = stringResource(R.string.label_minutes_short, mins),
                            style = MaterialTheme.typography.labelSmall
                        )
                    },
                    colors = FilterChipDefaults.filterChipColors(
                        selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                        selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer
                    ),
                    modifier = Modifier.testTag("duration_chip_$mins")
                )
            }
            val isCustom = !DURATION_PRESETS.contains(selectedDurationMinutes)
            FilterChip(
                selected = isCustom,
                onClick = onOpenDurationSheet,
                label = {
                    Text(
                        text = if (isCustom) {
                            stringResource(R.string.label_minutes_short, selectedDurationMinutes)
                        } else {
                            stringResource(R.string.action_custom)
                        },
                        style = MaterialTheme.typography.labelMedium
                    )
                },
                leadingIcon = {
                    Icon(
                        imageVector = Icons.Rounded.Tune,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp)
                    )
                },
                colors = FilterChipDefaults.filterChipColors(
                    selectedContainerColor = MaterialTheme.colorScheme.primaryContainer,
                    selectedLabelColor = MaterialTheme.colorScheme.onPrimaryContainer,
                    selectedLeadingIconColor = MaterialTheme.colorScheme.onPrimaryContainer
                ),
                modifier = Modifier.testTag("duration_chip_custom")
            )
        }

        Spacer(Modifier.height(22.dp))

        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Button(
                onClick = onStartManual,
                shape = CircleShape,
                modifier = Modifier
                    .weight(1f)
                    .height(54.dp)
                    .testTag("start_focus_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.PlayArrow,
                    contentDescription = null,
                    modifier = Modifier.size(22.dp)
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    text = stringResource(R.string.action_start_focus),
                    style = MaterialTheme.typography.labelLarge
                )
            }

            FilledTonalButton(
                onClick = onStartFlippedZen,
                shape = CircleShape,
                colors = ButtonDefaults.filledTonalButtonColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    contentColor = MaterialTheme.colorScheme.primary
                ),
                modifier = Modifier
                    .height(54.dp)
                    .testTag("flip_down_button")
            ) {
                Icon(
                    imageVector = Icons.Rounded.ScreenRotation,
                    contentDescription = null,
                    modifier = Modifier.size(20.dp)
                )
                Spacer(Modifier.width(6.dp))
                Text(
                    text = stringResource(R.string.action_simulate_flip),
                    style = MaterialTheme.typography.labelLarge
                )
            }
        }
    }
}

@Composable
private fun ActiveSessionControls(
    phase: SessionPhase,
    onPause: () -> Unit,
    onResume: () -> Unit,
    onEnterZen: () -> Unit,
    onRequestEndEarly: () -> Unit
) {
    Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(12.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            if (phase is SessionPhase.Running) {
                FilledTonalButton(
                    onClick = onPause,
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                        .testTag("pause_focus_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Pause,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.action_pause),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
                Button(
                    onClick = onEnterZen,
                    shape = CircleShape,
                    modifier = Modifier
                        .weight(1f)
                        .height(54.dp)
                        .testTag("enter_zen_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.DarkMode,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.action_simulate_flip),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            } else {
                Button(
                    onClick = onResume,
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(54.dp)
                        .testTag("resume_focus_button")
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PlayArrow,
                        contentDescription = null,
                        modifier = Modifier.size(22.dp)
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.action_resume),
                        style = MaterialTheme.typography.labelLarge
                    )
                }
            }
        }

        Spacer(Modifier.height(12.dp))

        OutlinedButton(
            onClick = onRequestEndEarly,
            shape = CircleShape,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier
                .fillMaxWidth()
                .height(48.dp)
                .testTag("end_early_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.Stop,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.action_finish),
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@Composable
private fun WaitingForFlipControls(
    onFlipNow: () -> Unit,
    onCancel: () -> Unit
) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        OutlinedButton(
            onClick = onCancel,
            shape = CircleShape,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline),
            modifier = Modifier
                .weight(1f)
                .height(54.dp)
                .testTag("cancel_flip_wait_button")
        ) {
            Text(
                text = stringResource(R.string.action_cancel),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
        Button(
            onClick = onFlipNow,
            shape = CircleShape,
            modifier = Modifier
                .weight(1f)
                .height(54.dp)
                .testTag("flip_now_confirm_button")
        ) {
            Icon(
                imageVector = Icons.Rounded.ScreenRotation,
                contentDescription = null,
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(6.dp))
            Text(
                text = stringResource(R.string.action_simulate_flip),
                style = MaterialTheme.typography.labelLarge
            )
        }
    }
}

@Composable
private fun CompletedControls(onFocusAgain: () -> Unit) {
    Button(
        onClick = onFocusAgain,
        shape = CircleShape,
        modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .testTag("focus_again_button")
    ) {
        Icon(
            imageVector = Icons.Rounded.Replay,
            contentDescription = null,
            modifier = Modifier.size(20.dp)
        )
        Spacer(Modifier.width(8.dp))
        Text(
            text = stringResource(R.string.action_new_session),
            style = MaterialTheme.typography.labelLarge
        )
    }
}

@Composable
fun ZenFocusOverlay(
    uiState: FocusUiState,
    onReveal: () -> Unit,
    modifier: Modifier = Modifier
) {
    val interactionSource = remember { MutableInteractionSource() }
    val blackout = uiState.isDisplayBlackedOut
    Box(
        contentAlignment = Alignment.Center,
        modifier = modifier
            .fillMaxSize()
            .background(if (blackout) Color.Black else Color(0xFF050608))
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                onClick = onReveal
            )
            .testTag("zen_focus_overlay")
    ) {
        if (!blackout) {
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
                modifier = Modifier.padding(28.dp)
            ) {
                FocusDial(
                    progress = uiState.dialProgress,
                    remainingSeconds = uiState.remainingSeconds,
                    phase = uiState.phase,
                    tagLabel = stringResource(uiState.selectedTag.labelRes),
                    isZenMode = true
                )
                Spacer(Modifier.height(36.dp))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = Color(0xFF14161B)
                ) {
                    Text(
                        text = stringResource(R.string.label_zen_hint),
                        style = MaterialTheme.typography.labelMedium,
                        color = Color(0xFF7B7E88),
                        modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SocialLockBanner(
    uiState: FocusUiState,
    onUseReward: () -> Unit,
    onLockNow: () -> Unit,
    onOpenLockSetup: () -> Unit
) {
    val cycle = uiState.currentCycle
    val state = cycle?.state ?: CycleState.LOCKED
    val needsPermissions = !uiState.hasUsageStatsAccess || !uiState.hasOverlayPermission
    val rewardAvailableMin = if (cycle != null) {
        ((cycle.rewardEarnedSeconds - cycle.rewardUsedSeconds) / 60).coerceAtLeast(0)
    } else 0
    val maxBankMin = uiState.settings.maxCumulativeRewardMinutes.coerceAtLeast(1)
    val bankProgress = (rewardAvailableMin.toFloat() / maxBankMin.toFloat()).coerceIn(0f, 1f)
    val ratioLabel = "1/${uiState.settings.rewardRatioDenominator}"
    val rewardLeftStr = formatRewardCountdown(uiState.rewardRemainingSeconds)

    val containerColor = when (state) {
        CycleState.REWARD_READY, CycleState.REWARD_ACTIVE -> MaterialTheme.colorScheme.secondaryContainer
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val accentColor = when (state) {
        CycleState.REWARD_READY, CycleState.REWARD_ACTIVE -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.primary
    }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = containerColor,
        border = BorderStroke(
            width = 1.dp,
            color = accentColor.copy(alpha = if (state == CycleState.LOCKED) 0.22f else 0.45f)
        ),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("social_lock_banner")
    ) {
        Column(modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(
                        imageVector = if (state == CycleState.LOCKED) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                        contentDescription = null,
                        tint = accentColor,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Column {
                        val title = when (state) {
                            CycleState.REWARD_ACTIVE -> stringResource(R.string.cycle_banner_active_title, rewardLeftStr)
                            CycleState.REWARD_READY -> stringResource(R.string.cycle_banner_ready_title, rewardAvailableMin)
                            else -> stringResource(R.string.cycle_banner_locked_title)
                        }
                        val subtitle = when (state) {
                            CycleState.REWARD_ACTIVE -> stringResource(R.string.cycle_banner_active_sub)
                            CycleState.REWARD_READY -> stringResource(
                                R.string.cycle_banner_ready_sub,
                                uiState.settings.maxCumulativeRewardMinutes,
                                uiState.settings.maxRewardPerPassMinutes
                            )
                            else -> stringResource(
                                R.string.cycle_banner_locked_sub,
                                ratioLabel,
                                rewardAvailableMin,
                                uiState.settings.maxCumulativeRewardMinutes
                            )
                        }
                        Text(
                            text = title,
                            style = MaterialTheme.typography.titleSmall.copy(
                                fontFamily = if (state == CycleState.REWARD_ACTIVE) JetBrainsMonoFontFamily else MaterialTheme.typography.titleSmall.fontFamily
                            ),
                            color = MaterialTheme.colorScheme.onBackground
                        )
                        Text(
                            text = subtitle,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }

                Spacer(Modifier.width(8.dp))

                when {
                    state == CycleState.REWARD_READY -> {
                        Button(
                            onClick = onUseReward,
                            shape = CircleShape,
                            colors = ButtonDefaults.buttonColors(
                                containerColor = MaterialTheme.colorScheme.secondary,
                                contentColor = MaterialTheme.colorScheme.onSecondary
                            ),
                            modifier = Modifier.testTag("use_reward_button")
                        ) {
                            Text(
                                text = stringResource(R.string.action_use_reward),
                                style = MaterialTheme.typography.labelMedium
                            )
                        }
                    }

                    state == CycleState.REWARD_ACTIVE -> {
                        OutlinedButton(
                            onClick = onLockNow,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, accentColor.copy(alpha = 0.6f)),
                            modifier = Modifier.testTag("lock_now_button")
                        ) {
                            Text(
                                text = stringResource(R.string.action_lock_now),
                                style = MaterialTheme.typography.labelMedium,
                                color = accentColor
                            )
                        }
                    }

                    needsPermissions -> {
                        OutlinedButton(
                            onClick = onOpenLockSetup,
                            shape = CircleShape,
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.primary.copy(alpha = 0.5f)),
                            modifier = Modifier.testTag("setup_lock_button")
                        ) {
                            Text(
                                text = stringResource(R.string.action_setup_lock),
                                style = MaterialTheme.typography.labelMedium,
                                color = MaterialTheme.colorScheme.primary
                            )
                        }
                    }
                }
            }

            if (state != CycleState.REWARD_ACTIVE && cycle != null) {
                Spacer(Modifier.height(10.dp))
                LinearProgressIndicator(
                    progress = { bankProgress },
                    color = accentColor,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                    strokeCap = StrokeCap.Round,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(5.dp)
                        .clip(CircleShape)
                )
            }
        }
    }
}

private fun formatRewardCountdown(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0L)
    return "%02d:%02d".format(safe / 60L, safe % 60L)
}
