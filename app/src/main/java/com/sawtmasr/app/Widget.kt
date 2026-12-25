package com.sawtmasr.app

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Box
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.material3.ColorProviders
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import androidx.glance.unit.ColorProvider
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Home-screen widget: today's briefing status + one-tap Generate/Listen. */
class BriefingWidget : GlanceAppWidget() {
    override suspend fun provideGlance(context: Context, id: GlanceId) {
        // Widget process: MainActivity may never have set the UI language.
        UiLang.current = UiLang.resolve(Settings(context).uiLanguage)
        val history = HistoryStore.load(context)
        val today = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val todays = history.firstOrNull {
            SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date(it.createdAt)) == today
        }
        val status = if (todays != null) tr(
            "نشرة النهارده جاهزة — ${todays.storyCount} خبر. دوس واسمع 🎧",
            "Today's briefing is ready — ${todays.storyCount} stories. Tap and listen 🎧")
        else tr("لسه معملناش نشرة النهارده. دوس واعملها 🎙",
            "No briefing yet today. Tap to make it 🎙")
        provideContent {
            androidx.glance.GlanceTheme(colors = ColorProviders(
                light = androidx.compose.material3.lightColorScheme(),
                dark = androidx.compose.material3.darkColorScheme()
            )) {
                WidgetContent(status)
            }
        }
    }

    @Composable
    private fun WidgetContent(status: String) {
        val intent = Intent().setClassName("com.sawtmasr.app", "com.sawtmasr.app.MainActivity")
            .setAction("com.sawtmasr.action.GENERATE")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
        Box(
            GlanceModifier.fillMaxSize().cornerRadius(24.dp)
                .background(ColorProvider(Brand.Teal))
                .clickable(actionStartActivity(intent))
                .padding(16.dp),
            contentAlignment = Alignment.CenterStart
        ) {
            Column {
                Text(tr("🎙 صوت الأخبار", "🎙 Sawt Al-Akhbar"), style = TextStyle(
                    color = ColorProvider(Brand.Amber), fontSize = 20.sp, fontWeight = FontWeight.Bold))
                Spacer(GlanceModifier.height(6.dp))
                Text(status, style = TextStyle(
                    color = ColorProvider(androidx.compose.ui.graphics.Color.White), fontSize = 15.sp))
            }
        }
    }
}

class BriefingWidgetReceiver : GlanceAppWidgetReceiver() {
    override val glanceAppWidget: GlanceAppWidget = BriefingWidget()
}
