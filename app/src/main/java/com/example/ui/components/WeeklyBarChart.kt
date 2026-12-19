package com.example.ui.components

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import com.example.R
import com.example.data.DayBucket
import com.example.ui.theme.JetBrainsMonoFontFamily

@Composable
fun WeeklyBarChart(
    buckets: List<DayBucket>,
    modifier: Modifier = Modifier
) {
    if (buckets.isEmpty()) return
    val maxMinutes = buckets.maxOfOrNull { it.totalMinutes }?.coerceAtLeast(30) ?: 30
    var selectedIndex by remember(buckets) {
        mutableIntStateOf(buckets.indexOfLast { it.isToday }.coerceAtLeast(0))
    }
    val selected = buckets.getOrNull(selectedIndex) ?: buckets.last()

    val primaryColor = MaterialTheme.colorScheme.primary
    val inactiveBarColor = MaterialTheme.colorScheme.surfaceContainerHighest
    val mutedAccent = primaryColor.copy(alpha = 0.52f)
    val gridColor = MaterialTheme.colorScheme.outlineVariant

    Surface(
        shape = MaterialTheme.shapes.large,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.padding(18.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
                modifier = Modifier.fillMaxWidth()
            ) {
                Text(
                    text = stringResource(R.string.chart_last_7_days),
                    style = MaterialTheme.typography.titleMedium,
                    color = MaterialTheme.colorScheme.onBackground
                )
                Text(
                    text = stringResource(R.string.label_minutes_format, selected.totalMinutes),
                    style = MaterialTheme.typography.labelSmall,
                    color = primaryColor
                )
            }
            Spacer(Modifier.height(16.dp))

            Canvas(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(112.dp)
            ) {
                val h = size.height
                val w = size.width
                // Subtle horizontal baseline + midpoint gridline.
                drawLine(
                    color = gridColor,
                    start = Offset(0f, h - 1f),
                    end = Offset(w, h - 1f),
                    strokeWidth = 1.5f
                )
                drawLine(
                    color = gridColor.copy(alpha = 0.5f),
                    start = Offset(0f, h * 0.5f),
                    end = Offset(w, h * 0.5f),
                    strokeWidth = 1f
                )

                val slotWidth = w / buckets.size.toFloat()
                val barWidth = (slotWidth * 0.44f).coerceAtMost(32.dp.toPx())
                buckets.forEachIndexed { index, bucket ->
                    val ratio = (bucket.totalMinutes.toFloat() / maxMinutes.toFloat()).coerceIn(0f, 1f)
                    val barHeight = if (bucket.totalMinutes > 0) {
                        (ratio * (h - 10.dp.toPx())).coerceAtLeast(8.dp.toPx())
                    } else {
                        4.dp.toPx()
                    }
                    val left = index * slotWidth + (slotWidth - barWidth) / 2f
                    val top = h - barHeight - 2.dp.toPx()
                    val color = when {
                        index == selectedIndex && bucket.totalMinutes > 0 -> primaryColor
                        bucket.totalMinutes > 0 -> mutedAccent
                        else -> inactiveBarColor
                    }
                    drawRoundRect(
                        color = color,
                        topLeft = Offset(left, top),
                        size = Size(barWidth, barHeight),
                        cornerRadius = CornerRadius(barWidth / 2f, barWidth / 2f)
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Row(
                horizontalArrangement = Arrangement.SpaceEvenly,
                modifier = Modifier.fillMaxWidth()
            ) {
                buckets.forEachIndexed { index, bucket ->
                    val isSelected = index == selectedIndex
                    Box(
                        contentAlignment = Alignment.Center,
                        modifier = Modifier
                            .weight(1f)
                            .height(48.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .clickable { selectedIndex = index }
                    ) {
                        Column(horizontalAlignment = Alignment.CenterHorizontally) {
                            Text(
                                text = bucket.label,
                                style = MaterialTheme.typography.labelSmall.copy(
                                    fontFamily = JetBrainsMonoFontFamily
                                ),
                                color = if (isSelected) primaryColor
                                else if (bucket.isToday) MaterialTheme.colorScheme.onBackground
                                else MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            if (bucket.isToday) {
                                Text(
                                    text = "•",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = primaryColor
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}
