package com.sawtmasr.app

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings, rebuilt for screen readers. One list of destinations, each row a
 * single TalkBack stop with its current value; every screen inside holds one
 * kind of control:
 *   - multi-select = checkbox rows (sources)
 *   - single-select = radio rows (profiles, theme, voice)
 *   - switches for on/off, chips for short fixed choices
 * No duplicated labels, no "save" button next to a control that already saved.
 */
private enum class SettingsPage { Root, Voice, Briefing, Sources, Alerts, Appearance, Profiles, Key, Updates, Usage, About }

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    settings: Settings,
    onThemeChange: (String) -> Unit,
    onBack: () -> Unit,
    onOpenOnboarding: () -> Unit,
    onPreviewVoice: (String) -> Unit,
    initialPage: String = "root"
) {
    val ctx = LocalContext.current
    var page by remember {
        mutableStateOf(
            when (initialPage) {
                "updates" -> SettingsPage.Updates
                "key" -> SettingsPage.Key
                else -> SettingsPage.Root
            }
        )
    }
    var refresh by remember { mutableIntStateOf(0) }
    fun bump() { refresh++ }
    @Suppress("UNUSED_EXPRESSION") refresh

    BackHandler { if (page == SettingsPage.Root) onBack() else page = SettingsPage.Root }

    val title = when (page) {
        SettingsPage.Root -> "الإعدادات"
        SettingsPage.Voice -> "الصوت"
        SettingsPage.Briefing -> "النشرة"
        SettingsPage.Sources -> "المصادر"
        SettingsPage.Alerts -> "التنبيه اليومي"
        SettingsPage.Appearance -> "المظهر"
        SettingsPage.Profiles -> "الملفات الشخصية"
        SettingsPage.Key -> "مفتاح Gemini"
        SettingsPage.Updates -> "التحديثات"
        SettingsPage.Usage -> "الاستخدام والتكلفة"
        SettingsPage.About -> "عن التطبيق"
    }

    Scaffold(topBar = {
        TopAppBar(title = { Text(title) }, navigationIcon = {
            IconButton(onClick = { if (page == SettingsPage.Root) onBack() else page = SettingsPage.Root },
                modifier = Modifier.size(52.dp)) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = if (page == SettingsPage.Root) "رجوع للنشرة" else "رجوع للإعدادات")
            }
        })
    }) { padding ->
        LazyColumn(
            Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            when (page) {
                SettingsPage.Root -> {
                    item {
                        SettingsCard {
                            NavRow("الصوت", "${settings.voice} • سرعة ${trimSpeed(settings.speed)}x") { page = SettingsPage.Voice }
                            NavRow("النشرة", "${dialectName(settings.dialect)} • ${settings.storyCount} خبر") { page = SettingsPage.Briefing }
                            NavRow("المصادر", "${activeSources(settings)} مصدر مفعّل") { page = SettingsPage.Sources }
                            NavRow("التنبيه اليومي", if (settings.dailyEnabled)
                                "مفعّل — ${clockText(settings.notifyHour, settings.notifyMinute)}" else "متوقف") { page = SettingsPage.Alerts }
                            NavRow("المظهر", themeName(settings.themeMode)) { page = SettingsPage.Appearance }
                            NavRow("الملفات الشخصية", activeProfileName(settings)) { page = SettingsPage.Profiles }
                            NavRow("مفتاح Gemini", if (settings.apiKey.isBlank()) "مش متسجل" else "محفوظ") { page = SettingsPage.Key }
                            NavRow("التحديثات", "الإصدار ${Updater.currentVersionName(ctx)}") { page = SettingsPage.Updates }
                            NavRow("الاستخدام والتكلفة", "${settings.usageBriefings} نشرة") { page = SettingsPage.Usage }
                            NavRow("عن التطبيق", "الإصدار ${Updater.currentVersionName(ctx)}") { page = SettingsPage.About }
                        }
                    }
                }

                SettingsPage.Voice -> {
                    item {
                        SettingsCard {
                            Text("الصوت الحالي: ${settings.voice}",
                                style = MaterialTheme.typography.titleMedium)
                            Button(onClick = { onPreviewVoice(settings.voice) },
                                modifier = Modifier.fillMaxWidth().height(56.dp)) {
                                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("اسمع معاينة ${settings.voice}")
                            }
                            ChoiceRow("سرعة التشغيل", listOf(
                                "0.75" to "0.75x", "1.0" to "1x", "1.25" to "1.25x", "1.5" to "1.5x"),
                                settings.speed.toString()) { settings.speed = it.toFloat(); bump() }
                        }
                    }
                    item {
                        SettingsCard {
                            var style by remember { mutableStateOf(settings.style) }
                            OutlinedTextField(style, {
                                style = it; settings.style = it
                            }, label = { Text("أسلوب القراءة — توجيه للصوت، مش بيتقرا") },
                                modifier = Modifier.fillMaxWidth())
                            Text("بيتحفظ تلقائيًا. التوجيه ده بيقول للصوت يقرا إزاي، ومش جزء من النص.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                    item {
                        Text("اختَر صوت", style = MaterialTheme.typography.titleMedium,
                            modifier = Modifier.padding(top = 6.dp, bottom = 2.dp))
                    }
                    items(Sources.voices) { v ->
                        Row(
                            Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                .toggleable(value = v == settings.voice, role = Role.RadioButton,
                                    onValueChange = { settings.voice = v; bump() }),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            RadioButton(selected = v == settings.voice, onClick = null)
                            Text(v, Modifier.weight(1f).padding(start = 8.dp),
                                style = MaterialTheme.typography.bodyLarge)
                            IconButton(onClick = { onPreviewVoice(v) }, modifier = Modifier.size(52.dp)) {
                                Icon(Icons.Filled.PlayCircle, contentDescription = "اسمع معاينة صوت $v")
                            }
                        }
                    }
                }

                SettingsPage.Briefing -> {
                    item {
                        SettingsCard {
                            ChoiceRow("اللهجة", listOf("egyptian" to "عامية مصرية", "msa" to "فصحى"),
                                settings.dialect) { settings.dialect = it; bump() }
                            ChoiceRow("عدد الأخبار", listOf("5" to "5", "10" to "10", "15" to "15", "20" to "20"),
                                settings.storyCount.toString()) { settings.storyCount = it.toInt(); bump() }
                            ChoiceRow("الاحتفاظ بالسجل", listOf(
                                "7" to "أسبوع", "14" to "أسبوعين", "30" to "شهر", "90" to "3 شهور"),
                                settings.retentionDays.toString()) { settings.retentionDays = it.toInt(); bump() }
                            ToggleRow("اقرأ تفاصيل الخبر من صفحته", settings.extractArticles) {
                                settings.extractArticles = it; bump()
                            }
                        }
                    }
                    item {
                        SettingsCard {
                            var tone by remember { mutableStateOf(settings.tone) }
                            OutlinedTextField(tone, { tone = it; settings.tone = it },
                                label = { Text("نبرة النشرة") },
                                modifier = Modifier.fillMaxWidth(), singleLine = true)
                            var follow by remember { mutableStateOf(settings.followKeywords) }
                            OutlinedTextField(follow, { follow = it; settings.followKeywords = it },
                                label = { Text("كلمات أتابعها — بتطلع فوق") },
                                modifier = Modifier.fillMaxWidth())
                            var block by remember { mutableStateOf(settings.blockKeywords) }
                            OutlinedTextField(block, { block = it; settings.blockKeywords = it },
                                label = { Text("كلمات أحظرها — بتتشال") },
                                modifier = Modifier.fillMaxWidth())
                            var gov by remember { mutableStateOf(settings.governorate) }
                            OutlinedTextField(gov, { gov = it; settings.governorate = it },
                                label = { Text("محافظتي — أخبارها بتطلع فوق") },
                                modifier = Modifier.fillMaxWidth(), singleLine = true)
                            Text("كل حاجة بتتحفظ لوحدها وأنت بتكتب.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                SettingsPage.Sources -> {
                    item {
                        Text("المصادر المفعّلة بتتجمّع مع بعض، والتكرار بيتشال تلقائيًا.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                    items(Sources.presets) { src ->
                        val on = settings.sourceOn(src)
                        val health = settings.sourceHealth(src.id)
                        Column(Modifier.fillMaxWidth()) {
                            Row(
                                Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                    .toggleable(value = on, role = Role.Checkbox,
                                        onValueChange = { settings.setSourceOn(src, it); bump() }),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = on, onCheckedChange = null)
                                Text(src.name, Modifier.weight(1f).padding(start = 8.dp),
                                    style = MaterialTheme.typography.bodyLarge)
                            }
                            if (health.isNotBlank()) {
                                val parts = health.split("|")
                                val ok = parts.getOrNull(0) == "ok"
                                val whenMs = parts.getOrNull(1)?.toLongOrNull() ?: 0
                                Text(
                                    if (ok) "شغال — آخر فحص ${newsTime(whenMs)}"
                                    else "آخر محاولة فشلت ${newsTime(whenMs)}",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = if (ok) MaterialTheme.colorScheme.onSurfaceVariant
                                            else MaterialTheme.colorScheme.error,
                                    modifier = Modifier.padding(start = 44.dp, bottom = 6.dp))
                            }
                        }
                    }
                    item {
                        SettingsCard {
                            var custom by remember { mutableStateOf(settings.customRss) }
                            OutlinedTextField(custom, { custom = it; settings.customRss = it.trim() },
                                label = { Text("رابط RSS مخصص (اختياري)") },
                                modifier = Modifier.fillMaxWidth(), singleLine = true)
                        }
                    }
                }

                SettingsPage.Alerts -> {
                    item {
                        SettingsCard {
                            ToggleRow("تنبيه يومي بالنشرة", settings.dailyEnabled) {
                                settings.dailyEnabled = it; Scheduler.schedule(ctx, settings); bump()
                            }
                            ChoiceRow("الساعة",
                                (5..12).map { it.toString() to "$it صباحًا" } +
                                    listOf("18" to "6 مساءً", "21" to "9 مساءً"),
                                settings.notifyHour.toString()) {
                                settings.notifyHour = it.toInt(); Scheduler.schedule(ctx, settings); bump()
                            }
                            ChoiceRow("الدقيقة", listOf("0" to ":00", "15" to ":15", "30" to ":30", "45" to ":45"),
                                settings.notifyMinute.toString()) {
                                settings.notifyMinute = it.toInt(); Scheduler.schedule(ctx, settings); bump()
                            }
                            Text("التنبيه فيه: اسمع، بعد ساعة، تخطي النهارده. على شاومي وسامسونج اسمح للتطبيق بالنشاط في الخلفية عشان ميتأخرش.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                SettingsPage.Appearance -> {
                    item {
                        SettingsCard {
                            listOf("system" to "حسب النظام", "light" to "فاتح", "dark" to "غامق").forEach { (value, label) ->
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                        .toggleable(value = settings.themeMode == value, role = Role.RadioButton,
                                            onValueChange = {
                                                settings.themeMode = value; onThemeChange(value); bump()
                                            }),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(selected = settings.themeMode == value, onClick = null)
                                    Text(label, Modifier.padding(start = 8.dp),
                                        style = MaterialTheme.typography.bodyLarge)
                                }
                            }
                        }
                    }
                }

                SettingsPage.Profiles -> {
                    item {
                        SettingsCard {
                            Profiles.all(settings).forEach { p ->
                                Row(
                                    Modifier.fillMaxWidth().heightIn(min = 56.dp)
                                        .toggleable(value = settings.activeProfile == p.id, role = Role.RadioButton,
                                            onValueChange = { Profiles.apply(settings, p); bump() }),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    RadioButton(selected = settings.activeProfile == p.id, onClick = null)
                                    Column(Modifier.weight(1f).padding(start = 8.dp)) {
                                        Text(p.name, style = MaterialTheme.typography.bodyLarge)
                                        Text("${p.storyCount} خبر • ${dialectName(p.dialect)} • ${p.sources.size} مصدر",
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    if (p.custom) IconButton(onClick = {
                                        Profiles.deleteCustom(settings, p.id); bump()
                                    }, modifier = Modifier.size(52.dp)) {
                                        Icon(Icons.Filled.Delete, contentDescription = "امسح ملف ${p.name}")
                                    }
                                }
                            }
                        }
                    }
                    item {
                        SettingsCard {
                            var newName by remember { mutableStateOf("") }
                            OutlinedTextField(newName, { newName = it },
                                label = { Text("اسم ملف جديد من إعداداتي الحالية") },
                                modifier = Modifier.fillMaxWidth(), singleLine = true)
                            Button(onClick = {
                                if (newName.isNotBlank()) {
                                    Profiles.saveCustom(settings, newName.trim()); newName = ""; bump()
                                }
                            }, enabled = newName.isNotBlank(),
                                modifier = Modifier.fillMaxWidth().height(56.dp)) {
                                Text("احفظ الإعدادات الحالية كملف")
                            }
                        }
                    }
                }

                SettingsPage.Key -> {
                    item {
                        SettingsCard {
                            var key by remember { mutableStateOf(settings.apiKey) }
                            OutlinedTextField(key, { key = it },
                                label = { Text("مفتاح Gemini API") },
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth(), singleLine = true)
                            Button(onClick = { settings.apiKey = key.trim(); bump() },
                                modifier = Modifier.fillMaxWidth().height(56.dp)) {
                                Text("احفظ المفتاح")
                            }
                            OutlinedButton(onClick = {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW,
                                    Uri.parse("https://aistudio.google.com/apikey")))
                            }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                                Text("اعمل مفتاح مجاني")
                            }
                            Text(if (settings.secureAvailable)
                                "المفتاح مشفّر على الجهاز (Android Keystore)، ومبيتبعتش غير لـ Google."
                            else "التخزين المشفّر مش متاح على الجهاز ده.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                SettingsPage.Updates -> {
                    item { UpdatesScreen(settings) }
                }

                SettingsPage.Usage -> {
                    item {
                        SettingsCard {
                            Text("نشرات اتعملت: ${settings.usageBriefings}",
                                style = MaterialTheme.typography.bodyLarge)
                            Text("توكنز تلخيص (تقديري): دخل ${settings.usageInputTokens} • خرج ${settings.usageOutputTokens}",
                                style = MaterialTheme.typography.bodyLarge)
                            Text("صوت اتولّد (تقديري): حوالي ${settings.usageAudioSeconds / 60} دقيقة",
                                style = MaterialTheme.typography.bodyLarge)
                            if (settings.lastUsageNote.isNotBlank())
                                Text(settings.lastUsageNote, style = MaterialTheme.typography.bodyMedium)
                            Text("تقديرات تقريبية؛ الفوترة الفعلية على حسابك في Google AI Studio.",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }

                SettingsPage.About -> {
                    item {
                        SettingsCard {
                            Text("صوت مصر Sawt Masr", style = MaterialTheme.typography.titleLarge)
                            Text("الإصدار ${Updater.currentVersionName(ctx)} (${Updater.currentVersionCode(ctx)})",
                                style = MaterialTheme.typography.bodyLarge)
                            Text("أخبار مصر اليومية بصوت Gemini، بمفتاحك الشخصي. رخصة GPL-3.0.",
                                style = MaterialTheme.typography.bodyMedium)
                            OutlinedButton(onClick = {
                                ctx.startActivity(Intent(Intent.ACTION_VIEW,
                                    Uri.parse("https://github.com/makhlwf/SawtMasr")))
                            }, modifier = Modifier.fillMaxWidth().height(56.dp)) {
                                Text("الكود على GitHub")
                            }
                            OutlinedButton(onClick = onOpenOnboarding,
                                modifier = Modifier.fillMaxWidth().height(56.dp)) {
                                Icon(Icons.Filled.Replay, contentDescription = null)
                                Spacer(Modifier.width(8.dp))
                                Text("شغّل معالج الإعداد تاني")
                            }
                        }
                    }
                }
            }
            item { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) }
        }
    }
}

/** Update check, download and install — with a read-only progress dialog a screen reader can browse. */
@Composable
private fun UpdatesScreen(settings: Settings) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var checking by remember { mutableStateOf(false) }
    var status by remember { mutableStateOf("") }
    var found by remember { mutableStateOf<UpdateInfo?>(null) }
    var downloading by remember { mutableStateOf(false) }
    var progress by remember { mutableStateOf("") }
    var downloadJob by remember { mutableStateOf<Job?>(null) }

    fun check() {
        if (checking) return
        checking = true; status = "بدور على تحديث…"
        scope.launch {
            val info = withContext(Dispatchers.IO) { Updater.checkForUpdate(ctx) }
            settings.lastUpdateCheck = System.currentTimeMillis()
            found = info
            status = if (info == null) "إنت على آخر إصدار." else "فيه إصدار جديد: ${info.versionName}"
            checking = false
        }
    }

    fun downloadAndInstall(info: UpdateInfo) {
        if (downloading) return
        downloading = true; progress = "بنزّل التحديث…"
        downloadJob = scope.launch {
            try {
                val apk = withContext(Dispatchers.IO) {
                    Updater.download(ctx, info) { done, total ->
                        val pct = if (total > 0) (done * 100 / total).toInt() else 0
                        progress = "بنزّل التحديث… $pct% من ${total / (1024 * 1024)} ميجا"
                    }
                }
                progress = "خلص التحميل. بنفتح المثبّت…"
                if (!Updater.canInstall(ctx)) {
                    progress = "لازم تسمح للتطبيق إنه يثبّت تطبيقات. فتحت لك الإعداد."
                    ctx.startActivity(Updater.unknownSourcesIntent(ctx))
                } else {
                    ctx.startActivity(Updater.installIntent(ctx, apk))
                    progress = "المثبّت اتفتح. كمّل التثبيت من الشاشة اللي ظهرت."
                }
            } catch (e: Exception) {
                progress = "التحديث فشل: ${e.message}"
            } finally { downloading = false }
        }
    }

    SettingsCard {
        Text("الإصدار الحالي: ${Updater.currentVersionName(ctx)} (${Updater.currentVersionCode(ctx)})",
            style = MaterialTheme.typography.bodyLarge)
        ToggleRow("دور على تحديثات لوحدك كل يوم", settings.autoUpdate) {
            settings.autoUpdate = it
            UpdateScheduler.schedule(ctx, settings)
        }
        Button(onClick = { check() }, enabled = !checking,
            modifier = Modifier.fillMaxWidth().height(56.dp)) {
            Icon(Icons.Filled.Refresh, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (checking) "بدور…" else "دور على تحديث دلوقتي")
        }
        if (status.isNotBlank())
            Text(status, Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyLarge)
        val info = found
        if (info != null) {
            Text("إصدار ${info.versionName}", style = MaterialTheme.typography.titleMedium)
            if (info.notes.isNotBlank())
                Text(info.notes, style = MaterialTheme.typography.bodyMedium)
            Button(onClick = { downloadAndInstall(info) }, enabled = !downloading,
                modifier = Modifier.fillMaxWidth().height(60.dp)) {
                Icon(Icons.Filled.Download, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text("نزّل وثبّت ${info.versionName}", style = MaterialTheme.typography.titleMedium)
            }
        }
        Text("التحديث بيتنزّل من صفحة الإصدارات الرسمية على GitHub، وبيتأكد من بصمة الملف قبل التثبيت.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    if (downloading) {
        AlertDialog(
            onDismissRequest = { },
            title = { Text("تحديث صوت مصر") },
            text = { Text(progress) },
            confirmButton = {
                TextButton(onClick = { downloadJob?.cancel(); downloading = false; progress = "اتلغى التحميل." }) {
                    Text("إلغاء")
                }
            }
        )
    }
}

@Composable
private fun SettingsCard(content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
    }
}

/** One destination: a single TalkBack stop that reads label, value, then "button". */
@Composable
private fun NavRow(title: String, value: String, onClick: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 60.dp)
            .clickable(onClick = onClick)
            .semantics(mergeDescendants = true) { },
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Text(value, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1, overflow = TextOverflow.Ellipsis)
        }
        Icon(Icons.Filled.ChevronLeft, contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
private fun ToggleRow(label: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(
        Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .toggleable(value = checked, role = Role.Switch, onValueChange = onChange),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = null)
    }
}

private fun dialectName(d: String) = if (d == "egyptian") "عامية مصرية" else "فصحى"

private fun themeName(mode: String) = when (mode) {
    "dark" -> "غامق"
    "light" -> "فاتح"
    else -> "حسب النظام"
}

private fun trimSpeed(speed: Float): String =
    if (speed == speed.toInt().toFloat()) speed.toInt().toString() else speed.toString()

private fun activeSources(settings: Settings) = Sources.presets.count { settings.sourceOn(it) }

private fun activeProfileName(settings: Settings): String =
    Profiles.all(settings).firstOrNull { it.id == settings.activeProfile }?.name ?: "صباح مصر"

private fun clockText(hour: Int, minute: Int): String =
    "%d:%02d".format(hour, minute)
