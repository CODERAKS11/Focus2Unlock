package com.example.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.material.icons.rounded.CardGiftcard
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.example.R
import com.example.data.CycleAndRewardEngine
import com.example.ui.FocusUiState
import com.example.ui.SessionPhase
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun SocialRewardCard(
    uiState: FocusUiState,
    onOpenLockSetup: () -> Unit,
    modifier: Modifier = Modifier
) {
    val cycle = uiState.currentCycle
    val needsPermissions = !uiState.hasUsageStatsAccess || !uiState.hasOverlayPermission
    val isFocusing = uiState.phase is SessionPhase.Running || uiState.phase is SessionPhase.Paused
    val isCompleted = uiState.phase is SessionPhase.Completed

    val earnedTodaySec = cycle?.rewardEarnedSeconds ?: 0
    val usedTodaySec = cycle?.rewardUsedSeconds ?: uiState.rewardUsedTodaySeconds
    val availableSec = CycleAndRewardEngine.availableRewardSeconds(cycle)
    val maxBankSec = (uiState.settings.maxCumulativeRewardMinutes * 60).coerceAtLeast(60)
    val maxDailySec = (uiState.settings.maxRewardPerDayMinutes * 60).coerceAtLeast(60)
    val bankProgress = (availableSec.toFloat() / maxBankSec.toFloat()).coerceIn(0f, 1f)
    val isDailyCapReached = usedTodaySec >= maxDailySec
    val hasRewards = availableSec > 0

    val ratioLabel = "1/${uiState.settings.rewardRatioDenominator}"
    val formattedAvailable = formatRewardMmSs(availableSec)
    val previewSec = uiState.previewSessionRewardSeconds
    val formattedPreview = formatRewardMmSs(previewSec)

    val containerColor = when {
        isFocusing -> MaterialTheme.colorScheme.surfaceContainerLow
        hasRewards -> MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.55f)
        else -> MaterialTheme.colorScheme.surfaceContainerLow
    }
    val accentColor = when {
        isFocusing -> MaterialTheme.colorScheme.primary
        hasRewards -> MaterialTheme.colorScheme.secondary
        else -> MaterialTheme.colorScheme.primary
    }

    Surface(
        shape = MaterialTheme.shapes.large,
        color = containerColor,
        border = BorderStroke(
            width = 1.dp,
            color = accentColor.copy(alpha = if (hasRewards && !isFocusing) 0.5f else 0.25f)
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("social_lock_banner")
    ) {
        Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f)
                ) {
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .size(28.dp)
                            .clip(CircleShape)
                            .background(accentColor.copy(alpha = 0.16f))
                    ) {
                        Icon(
                            imageVector = if (isFocusing || !hasRewards) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                            contentDescription = null,
                            tint = accentColor,
                            modifier = Modifier.size(16.dp)
                        )
                    }
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = stringResource(
                            if (isFocusing) R.string.reward_card_label_focusing else R.string.reward_card_label
                        ),
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }

                Spacer(Modifier.width(8.dp))

                if (needsPermissions) {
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
                } else {
                    Surface(
                        shape = CircleShape,
                        color = accentColor.copy(alpha = 0.14f)
                    ) {
                        Text(
                            text = stringResource(
                                when {
                                    isFocusing -> R.string.reward_status_focusing
                                    hasRewards -> R.string.reward_status_unlocked
                                    else -> R.string.reward_status_locked
                                }
                            ),
                            style = MaterialTheme.typography.labelSmall,
                            color = accentColor,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp)
                        )
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(verticalAlignment = Alignment.Bottom) {
                    Text(
                        text = formattedAvailable,
                        style = MaterialTheme.typography.headlineSmall.copy(
                            fontFamily = JetBrainsMonoFontFamily,
                            fontFeatureSettings = "tnum",
                            fontWeight = FontWeight.Bold,
                            fontSize = 26.sp
                        ),
                        color = if (hasRewards) accentColor else MaterialTheme.colorScheme.onBackground,
                        modifier = Modifier.testTag("reward_balance_text")
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                        text = stringResource(R.string.reward_bank_cap, uiState.settings.maxCumulativeRewardMinutes),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(bottom = 3.dp)
                    )
                }

                if (!isCompleted && previewSec > 0) {
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = MaterialTheme.colorScheme.surfaceContainerHigh,
                        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        modifier = Modifier.testTag("reward_preview_badge")
                    ) {
                        Column(
                            horizontalAlignment = Alignment.End,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                        ) {
                            Text(
                                text = stringResource(R.string.reward_preview_amount, formattedPreview),
                                style = MaterialTheme.typography.titleSmall.copy(
                                    fontFamily = JetBrainsMonoFontFamily,
                                    fontFeatureSettings = "tnum",
                                    fontWeight = FontWeight.SemiBold
                                ),
                                color = MaterialTheme.colorScheme.secondary
                            )
                            Text(
                                text = stringResource(R.string.reward_preview_detail, ratioLabel),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                        }
                    }
                }
            }

            Spacer(Modifier.height(10.dp))

            LinearProgressIndicator(
                progress = { bankProgress },
                color = accentColor,
                trackColor = MaterialTheme.colorScheme.surfaceContainerHighest,
                strokeCap = StrokeCap.Round,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(CircleShape)
            )

            Spacer(Modifier.height(8.dp))

            val footerText = if (isDailyCapReached) {
                stringResource(R.string.reward_summary_daily_cap, uiState.settings.maxRewardPerDayMinutes)
            } else {
                stringResource(
                    R.string.reward_summary_line,
                    ratioLabel,
                    formatRewardShort(earnedTodaySec),
                    formatRewardShort(usedTodaySec)
                )
            }
            Text(
                text = footerText,
                style = MaterialTheme.typography.bodySmall.copy(
                    fontFeatureSettings = "tnum"
                ),
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

@Composable
fun CompletedRewardCallout(
    completed: SessionPhase.Completed,
    modifier: Modifier = Modifier
) {
    val added = completed.rewardEarnedSeconds
    val available = completed.availableRewardSeconds
    val hasEarned = added > 0
    val accent = if (hasEarned) MaterialTheme.colorScheme.secondary else MaterialTheme.colorScheme.onSurfaceVariant

    Surface(
        shape = MaterialTheme.shapes.large,
        color = if (hasEarned) {
            MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.65f)
        } else {
            MaterialTheme.colorScheme.surfaceContainerLow
        },
        border = BorderStroke(
            width = 1.dp,
            color = accent.copy(alpha = if (hasEarned) 0.5f else 0.25f)
        ),
        modifier = modifier
            .fillMaxWidth()
            .testTag("completed_reward_card")
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp)
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(accent.copy(alpha = 0.18f))
            ) {
                Icon(
                    imageVector = if (hasEarned) Icons.Rounded.CardGiftcard else Icons.Rounded.Lock,
                    contentDescription = null,
                    tint = accent,
                    modifier = Modifier.size(22.dp)
                )
            }
            Spacer(Modifier.width(12.dp))
            Column {
                Text(
                    text = if (hasEarned) {
                        stringResource(R.string.reward_completed_added_title, formatRewardMmSs(added))
                    } else {
                        stringResource(R.string.reward_completed_capped_title)
                    },
                    style = MaterialTheme.typography.titleSmall.copy(
                        fontFamily = JetBrainsMonoFontFamily,
                        fontFeatureSettings = "tnum",
                        fontWeight = FontWeight.Bold
                    ),
                    color = MaterialTheme.colorScheme.onBackground
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = stringResource(
                        if (hasEarned) R.string.reward_completed_available_sub else R.string.reward_completed_capped_sub,
                        formatRewardMmSs(available)
                    ),
                    style = MaterialTheme.typography.bodySmall.copy(
                        fontFeatureSettings = "tnum"
                    ),
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }
}

fun formatRewardMmSs(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    return "%02d:%02d".format(safe / 60, safe % 60)
}

private fun formatRewardShort(seconds: Int): String {
    val safe = seconds.coerceAtLeast(0)
    val mins = safe / 60
    val rem = safe % 60
    return if (rem == 0) "${mins}m" else "${mins}m ${rem}s"
}
