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
    val amber = ColorProvider(if (isDark) Color(0xFFF5A623) else Color(0xFFC47B00))
    val sage = ColorProvider(if (isDark) Color(0xFF6BB39B) else Color(0xFF2D7A63))
    val track = ColorProvider(if (isDark) Color(0xFF282C35) else Color(0xFFE4DDD2))
    val pillBg = ColorProvider(
        when (snapshot.cycleState) {
            CycleState.REWARD_READY, CycleState.REWARD_ACTIVE ->
                if (isDark) Color(0xFF162D26) else Color(0xFFD4EFE5)
            else ->
                if (isDark) Color(0xFF3A2810) else Color(0xFFFFE7BE)
        }
    )
    val pillTextColor = when (snapshot.cycleState) {
        CycleState.REWARD_READY, CycleState.REWARD_ACTIVE -> sage
        else -> amber
    }

    val timeLabel = if (snapshot.focusedTodayMinutes >= 60) {
        context.getString(
            R.string.label_hours_minutes,
            snapshot.focusedTodayMinutes / 60,
            snapshot.focusedTodayMinutes % 60
        )
    } else {
        context.getString(R.string.label_minutes_short, snapshot.focusedTodayMinutes)
    }

    val sessionsLabel = when (snapshot.sessionsTodayCount) {
        0 -> context.getString(R.string.widget_today_sessions_zero)
        1 -> context.getString(R.string.widget_today_sessions_one)
        else -> context.getString(R.string.widget_today_sessions_many, snapshot.sessionsTodayCount)
    }

    val cycleBadgeLabel = when (snapshot.cycleState) {
        CycleState.REWARD_READY -> context.getString(R.string.widget_state_reward_ready, snapshot.rewardEarnedMinutes)
        CycleState.REWARD_ACTIVE -> context.getString(R.string.widget_state_reward_active)
        else -> context.getString(R.string.widget_state_locked)
    }

    val target = snapshot.targetFocusMinutes.coerceAtLeast(1)
    val progress = (snapshot.focusedTodayMinutes.toFloat() / target.toFloat()).coerceIn(0f, 1f)

    val openTabKey = ActionParameters.Key<String>(MainActivity.EXTRA_OPEN_TAB)
    val openJournalAction = actionStartActivity<MainActivity>(
        actionParametersOf(openTabKey to MainActivity.TAB_JOURNAL)
    )
    val openFocusAction = actionStartActivity<MainActivity>(
        actionParametersOf(openTabKey to MainActivity.TAB_FOCUS)
    )

    Column(
        verticalAlignment = Alignment.CenterVertically,
        modifier = GlanceModifier
            .fillMaxSize()
            .background(bg)
            .cornerRadius(24.dp)
            .clickable(openJournalAction)
            .padding(16.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = GlanceModifier.fillMaxWidth()
        ) {
            Image(
                provider = ImageProvider(R.drawable.ic_widget_timer),
                contentDescription = context.getString(R.string.stat_focused_today),
                modifier = GlanceModifier.size(18.dp)
            )
            Spacer(modifier = GlanceModifier.width(6.dp))
            Text(
                text = context.getString(R.string.widget_today_title),
                style = TextStyle(
                    color = mutedText,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )
            )
        }

        Spacer(modifier = GlanceModifier.height(8.dp))

        Text(
            text = timeLabel,
            style = TextStyle(
                color = primaryText,
                fontSize = 28.sp,
                fontWeight = FontWeight.Bold
            )
        )

        Spacer(modifier = GlanceModifier.height(8.dp))

        LinearProgressIndicator(
            progress = progress,
            color = amber,
            backgroundColor = track,
            modifier = GlanceModifier
                .fillMaxWidth()
                .height(6.dp)
                .cornerRadius(6.dp)
        )

        Spacer(modifier = GlanceModifier.height(8.dp))

        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = GlanceModifier.fillMaxWidth()
        ) {
            Text(
                text = sessionsLabel,
                style = TextStyle(color = mutedText, fontSize = 11.sp),
                modifier = GlanceModifier.defaultWeight()
            )
            Box(
                contentAlignment = Alignment.Center,
                modifier = GlanceModifier
                    .background(pillBg)
                    .cornerRadius(12.dp)
                    .clickable(openFocusAction)
                    .padding(horizontal = 8.dp, vertical = 4.dp)
            ) {
                Text(
                    text = cycleBadgeLabel,
                    style = TextStyle(
                        color = pillTextColor,
                        fontSize = 10.sp,
                        fontWeight = FontWeight.Bold
                    )
                )
            }
        }
    }
}

class FocusedTodayWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = FocusedTodayWidget()
}
