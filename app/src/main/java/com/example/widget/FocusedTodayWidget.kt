package com.example.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.actionStartActivity
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.LinearProgressIndicator
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.example.MainActivity
import com.example.R
import com.example.data.CycleState
import com.example.data.WidgetSnapshot

class FocusedTodayWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = WidgetUpdater.loadSnapshot(context)
        provideContent {
            FocusedTodayWidgetContent(context = context, snapshot = snapshot)
        }
    }
}

@Composable
private fun FocusedTodayWidgetContent(
    context: Context,
    snapshot: WidgetSnapshot
) {
    val isDark = resolveWidgetDarkTheme(context, snapshot.themeMode)
    val bg = ColorProvider(if (isDark) Color(0xFF16181D) else Color(0xFFFFFFFF))
    val primaryText = ColorProvider(if (isDark) Color(0xFFF2EFEA) else Color(0xFF1A1815))
    val mutedText = ColorProvider(if (isDark) Color(0xFFA0A3AC) else Color(0xFF5D574F))
    val chipBg = ColorProvider(
        if (isDark) Color(0xFF3A2810) else Color(0xFFFFE7BE)
    )
    val amber = ColorProvider(if (isDark) Color(0xFFF5A623) else Color(0xFFC47B00))
    val track = ColorProvider(if (isDark) Color(0xFF282C35) else Color(0xFFE4DDD2))

    val timeLabel = if (snapshot.focusedTodayMinutes >= 60) {
        context.getString(
            R.string.label_hours_minutes,
            snapshot.focusedTodayMinutes / 60,
            snapshot.focusedTodayMinutes % 60
        )
    } else {
        context.getString(R.string.label_minutes_short, snapshot.focusedTodayMinutes)
    }

    val target = snapshot.targetFocusMinutes.coerceAtLeast(1)
    val progress = (snapshot.focusedTodayMinutes.toFloat() / target.toFloat()).coerceIn(0f, 1f)

    val openTabKey = ActionParameters.Key<String>(MainActivity.EXTRA_OPEN_TAB)
    val openJournalAction = actionStartActivity<MainActivity>(
        actionParametersOf(openTabKey to MainActivity.TAB_JOURNAL)
    )

    Column(
        verticalAlignment = Alignment.CenterVertically,
        modifier = GlanceModifier
            .fillMaxSize()
            .background(bg)
            .cornerRadius(20.dp)
            .clickable(openJournalAction)
            .padding(horizontal = 12.dp, vertical = 8.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = GlanceModifier.fillMaxWidth()
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = GlanceModifier
                    .size(32.dp)
                    .background(chipBg)
                    .cornerRadius(10.dp)
            ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_widget_timer),
                    contentDescription = context.getString(R.string.stat_focused_today),
                    modifier = GlanceModifier.size(18.dp)
                )
            }
            Spacer(modifier = GlanceModifier.width(10.dp))
            Column(
                verticalAlignment = Alignment.CenterVertically,
                modifier = GlanceModifier.defaultWeight()
            ) {
                Text(
                    text = timeLabel,
                    maxLines = 1,
                    style = TextStyle(
                        color = primaryText,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold
                    )
                )
                Text(
                    text = context.getString(R.string.widget_today_short_label),
                    maxLines = 1,
                    style = TextStyle(
                        color = mutedText,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Medium
                    )
                )
            }
        }

        Spacer(modifier = GlanceModifier.height(6.dp))

        LinearProgressIndicator(
            progress = progress,
            color = amber,
            backgroundColor = track,
            modifier = GlanceModifier
                .fillMaxWidth()
                .height(4.dp)
                .cornerRadius(4.dp)
        )
    }
}

class FocusedTodayWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = FocusedTodayWidget()
}
