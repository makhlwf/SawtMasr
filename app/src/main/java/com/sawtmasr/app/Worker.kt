package com.sawtmasr.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Calendar
import java.util.concurrent.TimeUnit

class DailyWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val settings = Settings(applicationContext)
        settings.migrateCatalog202()
        // Background run: MainActivity may never have set the UI language.
        UiLang.current = UiLang.resolve(settings.uiLanguage)
        // Respect chosen weekdays (empty = every day).
        val today = Calendar.getInstance().get(Calendar.DAY_OF_WEEK)
        if (settings.scheduleDays.isNotEmpty() && today !in settings.scheduleDays)
            return@withContext Result.success()
        var count = 0; var ok = 0
        for (src in NewsFeeds.enabledFeeds(settings)) {
            try {
                val stories = FeedParser.parse(Net.getText(src.url), src.displayName, src.displayCategory)
                count += stories.size; ok++
                val newest = stories.maxOfOrNull { it.publishedAt } ?: 0
                settings.setSourceHealth(src.id, "ok|${System.currentTimeMillis()}|$newest|${stories.size}")
            } catch (e: Exception) {
                settings.setSourceHealth(src.id, "fail|${System.currentTimeMillis()}|0|${e.message}")
            }
        }
        notify(applicationContext, count, ok)
        Result.success()
    }

    private fun notify(ctx: Context, count: Int, okSources: Int) {
        val nm = ctx.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CHANNEL,
            tr("النشرة اليومية", "Daily briefing"), NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = tr("تنبيه يومي لما نشرة صوت الأخبار تجهز",
                "A daily alert when your Sawt Al-Akhbar briefing is ready")
        })
        fun activityIntent(action: String, code: Int) = PendingIntent.getActivity(ctx, code,
            Intent(ctx, MainActivity::class.java).setAction(action)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        fun broadcastIntent(action: String, code: Int) = PendingIntent.getBroadcast(ctx, code,
            Intent(ctx, NotificationActionReceiver::class.java).setAction(action),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val listen = activityIntent("com.sawtmasr.action.GENERATE", 0)
        val text = if (okSources > 0) tr(
                "نشرة النهارده جاهزة — $count خبر من $okSources مصدر. دوس واسمع.",
                "Today's briefing is ready — $count stories from $okSources sources. Tap and listen.")
                   else tr("نشرة النهارده جاهزة. دوس واسمع.",
                "Today's briefing is ready. Tap and listen.")
        val n = NotificationCompat.Builder(ctx, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_mic)
            .setContentTitle(tr("صوت الأخبار — نشرة النهارده", "Sawt Al-Akhbar — today's briefing"))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setContentIntent(listen).setAutoCancel(true)
            .addAction(R.drawable.ic_stat_mic, tr("🎧 اسمع", "🎧 Listen"), listen)
            .addAction(R.drawable.ic_stat_mic, tr("⏰ بعد ساعة", "⏰ In one hour"), broadcastIntent(ACTION_SNOOZE, 11))
            .addAction(R.drawable.ic_stat_mic, tr("تخطي النهارده", "Skip today"), broadcastIntent(ACTION_SKIP, 12))
            .build()
        try { nm.notify(NOTIF_ID, n) } catch (e: SecurityException) { /* permission not granted yet */ }
    }
    companion object {
        const val CHANNEL = "daily_briefing"
        const val NOTIF_ID = 1001
        const val ACTION_SNOOZE = "com.sawtmasr.action.SNOOZE"
        const val ACTION_SKIP = "com.sawtmasr.action.SKIP_TODAY"
    }
}

/** Handles Snooze (re-notify in 1 hour) and Skip today from the daily notification. */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val nm = context.getSystemService(NotificationManager::class.java)
        nm?.cancel(DailyWorker.NOTIF_ID)
        if (intent.action == DailyWorker.ACTION_SNOOZE) {
            val req = OneTimeWorkRequestBuilder<DailyWorker>()
                .setInitialDelay(1, TimeUnit.HOURS)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .addTag("daily_snooze")
                .build()
            WorkManager.getInstance(context)
                .enqueueUniqueWork("daily_snooze", ExistingWorkPolicy.REPLACE, req)
        }
        // Skip: notification dismissed; tomorrow's periodic job still runs.
    }
}

object Scheduler {
    fun schedule(ctx: Context, settings: Settings) {
        val wm = WorkManager.getInstance(ctx)
        if (!settings.dailyEnabled) {
            wm.cancelUniqueWork("daily_briefing")
            wm.cancelUniqueWork("daily_briefing_2")
            return
        }
        enqueue(wm, "daily_briefing", settings.notifyHour, settings.notifyMinute)
        if (settings.daily2Enabled)
            enqueue(wm, "daily_briefing_2", settings.notify2Hour, settings.notify2Minute)
        else wm.cancelUniqueWork("daily_briefing_2")
    }

    private fun enqueue(wm: WorkManager, name: String, hour: Int, minute: Int) {
        val now = Calendar.getInstance()
        val next = Calendar.getInstance().apply {
            set(Calendar.HOUR_OF_DAY, hour); set(Calendar.MINUTE, minute)
            set(Calendar.SECOND, 0); set(Calendar.MILLISECOND, 0)
            if (before(now)) add(Calendar.DAY_OF_YEAR, 1)
        }
        val delay = next.timeInMillis - now.timeInMillis
        val req = PeriodicWorkRequestBuilder<DailyWorker>(24, TimeUnit.HOURS)
            .setInitialDelay(delay, TimeUnit.MILLISECONDS)
            .setConstraints(Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED)
                .build())
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15, TimeUnit.MINUTES)
            .addTag(name)
            .build()
        wm.enqueueUniquePeriodicWork(name, ExistingPeriodicWorkPolicy.UPDATE, req)
    }
}
