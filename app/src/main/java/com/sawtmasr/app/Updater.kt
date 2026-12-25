package com.sawtmasr.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings as AndroidSettings
import androidx.core.app.NotificationCompat
import androidx.core.content.FileProvider
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Request
import org.json.JSONObject
import java.io.File
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

/** What a published release tells the app about itself. */
data class UpdateInfo(
    val versionCode: Int,
    val versionName: String,
    val apkUrl: String,
    val sha256: String,
    val sizeBytes: Long,
    val notes: String
)

/**
 * Self-update against GitHub Releases. The release workflow publishes an APK
 * plus a `latest.json` asset next to it, so one stable URL always points at the
 * newest build:
 *   https://github.com/makhlwf/SawtMasr/releases/latest/download/latest.json
 *
 * The APK is downloaded to the app cache, its SHA-256 is checked against the
 * manifest, and the system installer is handed a FileProvider URI. No custom
 * update channel, no third-party service.
 */
object Updater {
    const val MANIFEST_URL =
        "https://github.com/makhlwf/SawtMasr/releases/latest/download/latest.json"
    const val APK_MIME = "application/vnd.android.package-archive"
    private const val AUTHORITY = "com.sawtmasr.app.fileprovider"

    fun currentVersionCode(ctx: Context): Long = try {
        val pm = ctx.packageManager
        if (Build.VERSION.SDK_INT >= 28) pm.getPackageInfo(ctx.packageName, 0).longVersionCode
        else @Suppress("DEPRECATION") pm.getPackageInfo(ctx.packageName, 0).versionCode.toLong()
    } catch (e: Exception) { 0L }

    fun currentVersionName(ctx: Context): String = try {
        ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName ?: "?"
    } catch (e: Exception) { "?" }

    /** Pure parser for the release manifest; unit-tested. Returns null when the file is unusable. */
    fun parseManifest(raw: String): UpdateInfo? = try {
        val o = JSONObject(raw.trim())
        val code = o.optInt("versionCode", 0)
        val url = o.optString("apkUrl", "").trim()
        if (code <= 0 || url.isBlank()) null
        else UpdateInfo(
            versionCode = code,
            versionName = o.optString("versionName", "").trim(),
            apkUrl = url,
            sha256 = o.optString("sha256", "").trim().lowercase(),
            sizeBytes = o.optLong("size", 0L),
            notes = o.optString("notes", "").trim()
        )
    } catch (e: Exception) { null }

    fun isNewer(info: UpdateInfo, currentCode: Long): Boolean = info.versionCode.toLong() > currentCode

    /** Blocking network call; run on Dispatchers.IO. Null means "no update, or cannot tell". */
    fun checkForUpdate(ctx: Context): UpdateInfo? = try {
        val req = Request.Builder().url(MANIFEST_URL).header("User-Agent", Net.UA).build()
        Net.client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) null
            else parseManifest(r.body.string())?.takeIf { isNewer(it, currentVersionCode(ctx)) }
        }
    } catch (e: Exception) { null }

    fun apkFile(ctx: Context): File = File(File(ctx.cacheDir, "updates").apply { mkdirs() },
        "sawtmasr-update.apk")

    /**
     * Downloads the release APK and verifies its SHA-256 before it is offered to
     * the installer. A mismatch deletes the file and throws, so a truncated or
     * tampered download can never be installed.
     */
    fun download(ctx: Context, info: UpdateInfo, onProgress: (Long, Long) -> Unit): File {
        val out = apkFile(ctx)
        if (out.exists()) out.delete()
        val req = Request.Builder().url(info.apkUrl).header("User-Agent", Net.UA).build()
        Net.client.newCall(req).execute().use { r ->
            if (!r.isSuccessful) throw ApiException(tr("تحميل التحديث فشل (HTTP ${r.code}).",
                "Downloading the update failed (HTTP ${r.code})."))
            val body = r.body
            val total = if (body.contentLength() > 0) body.contentLength() else info.sizeBytes
            var written = 0L
            body.byteStream().use { input ->
                out.outputStream().use { os ->
                    val buf = ByteArray(64 * 1024)
                    while (true) {
                        val n = input.read(buf)
                        if (n <= 0) break
                        os.write(buf, 0, n)
                        written += n
                        onProgress(written, total)
                    }
                }
            }
        }
        if (info.sha256.isNotBlank()) {
            val actual = sha256Of(out)
            if (!actual.equals(info.sha256, ignoreCase = true)) {
                out.delete()
                throw ApiException(tr("ملف التحديث مش سليم (البصمة مختلفة). اتمسح، جرّب تاني.",
                    "The update file is not intact (checksum mismatch). It was deleted; try again."))
            }
        }
        return out
    }

    fun sha256Of(file: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { input ->
            val buf = ByteArray(64 * 1024)
            while (true) {
                val n = input.read(buf); if (n <= 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    /** Android 8+ asks the user to allow installs from this app once. */
    fun canInstall(ctx: Context): Boolean =
        Build.VERSION.SDK_INT < 26 || ctx.packageManager.canRequestPackageInstalls()

    fun unknownSourcesIntent(ctx: Context): Intent =
        Intent(AndroidSettings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,
            Uri.parse("package:${ctx.packageName}")).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)

    fun installIntent(ctx: Context, apk: File): Intent {
        val uri = FileProvider.getUriForFile(ctx, AUTHORITY, apk)
        return Intent(Intent.ACTION_VIEW)
            .setDataAndType(uri, APK_MIME)
            .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
    }
}

/** Daily background check so the user hears about a new build without opening Settings. */
class UpdateWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val settings = Settings(applicationContext)
        if (!settings.autoUpdate) return@withContext Result.success()
        val info = Updater.checkForUpdate(applicationContext) ?: return@withContext Result.success()
        settings.lastUpdateCheck = System.currentTimeMillis()
        if (settings.lastNotifiedUpdate != info.versionCode) {
            settings.lastNotifiedUpdate = info.versionCode
            notifyUpdate(info)
        }
        Result.success()
    }

    private fun notifyUpdate(info: UpdateInfo) {
        val nm = applicationContext.getSystemService(NotificationManager::class.java) ?: return
        nm.createNotificationChannel(NotificationChannel(CHANNEL,
            tr("تحديثات صوت الأخبار", "Sawt Al-Akhbar updates"),
            NotificationManager.IMPORTANCE_DEFAULT).apply {
            description = tr("تنبيه لما ينزل إصدار جديد من صوت الأخبار",
                "An alert when a new Sawt Al-Akhbar release is out")
        })
        val intent = PendingIntent.getActivity(applicationContext, 21,
            Intent(applicationContext, MainActivity::class.java)
                .setAction("com.sawtmasr.action.UPDATES")
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP),
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE)
        val text = tr("إصدار ${info.versionName} نزل. دوس عشان تحدّث صوت الأخبار.",
            "Version ${info.versionName} is out. Tap to update Sawt Al-Akhbar.")
        val n = NotificationCompat.Builder(applicationContext, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_mic)
            .setContentTitle(tr("تحديث صوت الأخبار", "Sawt Al-Akhbar update"))
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setContentIntent(intent).setAutoCancel(true)
            .build()
        try { nm.notify(NOTIF_ID, n) } catch (e: SecurityException) { /* notifications off */ }
    }

    companion object {
        const val CHANNEL = "app_updates"
        const val NOTIF_ID = 3001
    }
}

object UpdateScheduler {
    fun schedule(ctx: Context, settings: Settings) {
        val wm = WorkManager.getInstance(ctx)
        if (!settings.autoUpdate) { wm.cancelUniqueWork("update_check"); return }
        val req = PeriodicWorkRequestBuilder<UpdateWorker>(24, TimeUnit.HOURS)
            .setConstraints(Constraints.Builder()
                .setRequiredNetworkType(NetworkType.CONNECTED).build())
            .addTag("update_check")
            .build()
        wm.enqueueUniquePeriodicWork("update_check", ExistingPeriodicWorkPolicy.UPDATE, req)
    }
}
