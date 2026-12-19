package com.example.widget

import android.content.Context
import android.content.res.Configuration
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
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.padding
import androidx.glance.layout.size
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import com.example.MainActivity
import com.example.R
import com.example.data.ThemeMode
import com.example.data.WidgetSnapshot

class StreakWidget : GlanceAppWidget() {

    override suspend fun provideGlance(context: Context, id: GlanceId) {
        val snapshot = WidgetUpdater.loadSnapshot(context)
        provideContent {
            StreakWidgetContent(context = context, snapshot = snapshot)
        }
    }
}

@Composable
private fun StreakWidgetContent(
    context: Context,
    snapshot: WidgetSnapshot
) {
    val isDark = resolveWidgetDarkTheme(context, snapshot.themeMode)
    val bg = ColorProvider(if (isDark) Color(0xFF16181D) else Color(0xFFFFFFFF))
    val chipBg = ColorProvider(
        if (snapshot.isStreakProtectedToday) {
            if (isDark) Color(0xFF3A2810) else Color(0xFFFFE7BE)
        } else {
            if (isDark) Color(0xFF22252D) else Color(0xFFEEE9E1)
        }
    )
    val primaryText = ColorProvider(if (isDark) Color(0xFFF2EFEA) else Color(0xFF1A1815))
    val mutedText = ColorProvider(if (isDark) Color(0xFFA0A3AC) else Color(0xFF5D574F))
    val accentColor = ColorProvider(
        when {
            snapshot.streakDays == 0 -> if (isDark) Color(0xFFA0A3AC) else Color(0xFF5D574F)
            snapshot.isStreakProtectedToday -> if (isDark) Color(0xFFF5A623) else Color(0xFFC47B00)
            else -> if (isDark) Color(0xFFE06D53) else Color(0xFFBA4A33)
        }
    )

    val statusText = when {
        snapshot.streakDays == 0 -> context.getString(R.string.widget_streak_start)
        snapshot.isStreakProtectedToday -> context.getString(R.string.widget_streak_protected)
        else -> context.getString(R.string.widget_streak_at_risk)
    }

    val openTabKey = ActionParameters.Key<String>(MainActivity.EXTRA_OPEN_TAB)
    val openFocusAction = actionStartActivity<MainActivity>(
        actionParametersOf(openTabKey to MainActivity.TAB_FOCUS)
    )

    Box(
        contentAlignment = Alignment.CenterStart,
        modifier = GlanceModifier
            .fillMaxSize()
            .background(bg)
            .cornerRadius(24.dp)
            .clickable(openFocusAction)
            .padding(horizontal = 16.dp, vertical = 14.dp)
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = GlanceModifier.fillMaxSize()
        ) {
            Box(
                contentAlignment = Alignment.Center,
                modifier = GlanceModifier
                    .size(44.dp)
                    .background(chipBg)
                    .cornerRadius(14.dp)
            ) {
                Image(
                    provider = ImageProvider(R.drawable.ic_widget_flame),
                    contentDescription = context.getString(R.string.cd_streak_badge),
                    modifier = GlanceModifier.size(26.dp)
                )
            }
            Spacer(modifier = GlanceModifier.width(12.dp))
            Column(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = context.getString(R.string.label_streak_format, snapshot.streakDays),
                    style = TextStyle(
                        color = primaryText,
                        fontSize = 26.sp,
                        fontWeight = FontWeight.Bold
                    )
                )
                Text(
                    text = statusText,
                    style = TextStyle(
                        color = if (snapshot.streakDays > 0) accentColor else mutedText,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                )
            }
        }
    }
}

class StreakWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = StreakWidget()
}

internal fun resolveWidgetDarkTheme(context: Context, mode: ThemeMode): Boolean {
    return when (mode) {
        ThemeMode.DARK -> true
        ThemeMode.LIGHT -> false
        ThemeMode.SYSTEM -> {
            val nightMask = context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK
            nightMask == Configuration.UI_MODE_NIGHT_YES
        }
    }
}
