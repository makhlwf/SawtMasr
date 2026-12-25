package com.sawtmasr.app

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.focusable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.input.rememberTextFieldState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.onClick
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Settings v2.0.0: headed sub-screens instead of one endless list, so
 * TalkBack heading navigation stays fast however much is customizable.
 * Simple mode shows a short calm list; Advanced reveals everything.
 * Nothing is deleted by toggling modes — sections are only hidden.
 */

enum class SettingsPage { Menu, News, Summarizer, Tts, Briefing, Profiles,
    Appearance, Schedule, Updates, Backup, Usage, Diagnostics }

/** One row of the grouped settings menu. */
private data class SettingsMenuEntry(val page: SettingsPage, val icon: ImageVector,
                                     val title: String, val summary: String,
                                     val group: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(settings: Settings, onThemeChange: (String) -> Unit, onBack: () -> Unit,
                   onOpenOnboarding: () -> Unit, announce: (String) -> Unit,
                   onPreviewVoice: (String?) -> Unit, onUiChanged: () -> Unit = {},
                   initialPage: String = "menu") {
    val ctx = LocalContext.current
    // "updates" arrives when the update notification is tapped.
    var page by remember {
        mutableStateOf(if (initialPage == "updates") SettingsPage.Updates else SettingsPage.Menu)
    }
    var refresh by remember { mutableIntStateOf(0) }
    fun bump() { refresh++; onUiChanged() }
    @Suppress("UNUSED_EXPRESSION") refresh
    val lang = UiLang.resolve(settings.uiLanguage)
    val advanced = settings.uiMode == "advanced"
    BackHandler { if (page != SettingsPage.Menu) page = SettingsPage.Menu else onBack() }
    val title = when (page) {
        SettingsPage.Menu -> tr("الإعدادات", "Settings")
        SettingsPage.News -> tr("الأخبار والمصادر", "News & sources")
        SettingsPage.Summarizer -> tr("الملخّص", "Summarizer")
        SettingsPage.Tts -> tr("الصوت", "Voice")
        SettingsPage.Briefing -> tr("النشرة والنصوص", "Briefing & prompts")
        SettingsPage.Profiles -> tr("الملفات الشخصية", "Profiles")
        SettingsPage.Appearance -> tr("المظهر وإمكانية الوصول", "Appearance & accessibility")
        SettingsPage.Schedule -> tr("التنبيه اليومي", "Daily schedule")
        SettingsPage.Updates -> tr("التحديثات", "Updates")
        SettingsPage.Backup -> tr("النسخ الاحتياطي والمصادر", "Backup & sources file")
        SettingsPage.Usage -> tr("الاستخدام", "Usage")
        SettingsPage.Diagnostics -> tr("التشخيص وإصلاح المشاكل", "Diagnostics")
    }
    // Grouped menu entries (News & briefing / Voice & AI / App), built here so
    // the return-focus logic below can compute a row's LazyColumn index.
    val newsGroup = tr("الأخبار والنشرة", "News & briefing")
    val voiceGroup = tr("الصوت والذكاء الاصطناعي", "Voice & AI")
    val appGroup = tr("التطبيق", "App")
    val menuEntries = buildList {
        add(SettingsMenuEntry(SettingsPage.News, Icons.Filled.Newspaper,
            tr("الأخبار والمصادر", "News & sources"),
            tr("الدولة: ${Regions.byId(settings.regionId).displayName} • الأقسام والمصادر",
               "Region: ${Regions.byId(settings.regionId).displayName} • categories & sources"),
            newsGroup))
        if (advanced) add(SettingsMenuEntry(SettingsPage.Briefing, Icons.Filled.Article,
            tr("النشرة والنصوص", "Briefing & prompts"),
            tr("اللهجة والطول والترتيب ونصوص التلخيص القابلة للتعديل",
               "Dialect, length, ordering, editable prompts"), newsGroup))
        if (advanced) add(SettingsMenuEntry(SettingsPage.Profiles, Icons.Filled.Person,
            tr("الملفات الشخصية", "Profiles"),
            tr("ملفات نشرة جاهزة وخاصة بيك", "Ready-made and custom briefing profiles"),
            newsGroup))
        add(SettingsMenuEntry(SettingsPage.Summarizer, Icons.Filled.Summarize,
            tr("الملخّص", "Summarizer"),
            tr("الخدمة: ${Summarizers.displayName(settings)} • ${Summarizers.modelAr(settings)}",
               "Provider: ${Summarizers.displayName(settings)} • ${Summarizers.modelAr(settings)}"),
            voiceGroup))
        add(SettingsMenuEntry(SettingsPage.Tts, Icons.Filled.RecordVoiceOver,
            tr("الصوت", "Voice"),
            tr("الخدمة: ${TtsProviders.displayName(settings)}",
               "Provider: ${TtsProviders.displayName(settings)}"), voiceGroup))
        add(SettingsMenuEntry(SettingsPage.Appearance, Icons.Filled.Palette,
            tr("المظهر وإمكانية الوصول", "Appearance & accessibility"),
            tr("الألوان والخط والتباين والاهتزاز وقارئ الشاشة",
               "Colors, font, contrast, haptics, screen reader"), appGroup))
        add(SettingsMenuEntry(SettingsPage.Schedule, Icons.Filled.Notifications,
            tr("التنبيه اليومي", "Daily schedule"),
            tr("ميعاد أو ميعادين وأيام الأسبوع", "One or two times, days of week"),
            appGroup))
        add(SettingsMenuEntry(SettingsPage.Updates, Icons.Filled.Update,
            tr("التحديثات", "Updates"),
            tr("الإصدار الحالي ${Updater.currentVersionName(ctx)} • نزّل الجديد من هنا",
               "Current version ${Updater.currentVersionName(ctx)} • get the new one here"),
            appGroup))
        if (advanced) add(SettingsMenuEntry(SettingsPage.Backup, Icons.Filled.Backup,
            tr("النسخ الاحتياطي", "Backup"),
            tr("تصدير واستيراد الإعدادات والمصادر (OPML)",
               "Export/import settings and sources (OPML)"), appGroup))
        if (advanced) add(SettingsMenuEntry(SettingsPage.Usage, Icons.Filled.Payments,
            tr("الاستخدام", "Usage"),
            tr("تقدير الاستهلاك لكل خدمة", "Per-provider usage estimate"), appGroup))
        add(SettingsMenuEntry(SettingsPage.Diagnostics, Icons.Filled.HealthAndSafety,
            tr("التشخيص وإصلاح المشاكل", "Diagnostics"),
            tr("اختبار المصادر والخدمات وسجل الأخطاء",
               "Test sources & providers, error log"), appGroup))
    }
    val groupedEntries = menuEntries.groupBy { it.group }
    // LazyColumn index of a menu row: mode card, then per group a heading + rows.
    fun menuIndexOf(target: SettingsPage): Int? {
        var index = 1
        for ((_, groupEntries) in groupedEntries) {
            index++ // group heading
            val pos = groupEntries.indexOfFirst { it.page == target }
            if (pos >= 0) return index + pos
            index += groupEntries.size
        }
        return null
    }
    // Accessibility focus: entering a sub-screen lands on its heading; returning
    // to the menu lands back on the row that opened the sub-screen. The delay
    // lets the page transition finish so the target node exists and is settled.
    val titleFocus = remember { FocusRequester() }
    val menuFocus = remember {
        SettingsPage.values().associateWith { FocusRequester() }
    }
    var returnFocusPage by remember { mutableStateOf<SettingsPage?>(null) }
    val listState = rememberLazyListState()
    LaunchedEffect(page) {
        // Also on first entry (from the Settings tab): heading focus.
        delay(380)
        try {
            val target = returnFocusPage
            if (page == SettingsPage.Menu && target != null) {
                menuIndexOf(target)?.let { listState.scrollToItem(it) }
                delay(50)
                menuFocus.getValue(target).requestFocus()
            } else {
                titleFocus.requestFocus()
            }
        } catch (e: Exception) {
            try { titleFocus.requestFocus() } catch (ignored: Exception) { }
        }
    }
    Scaffold(topBar = {
        TopAppBar(title = { Text(title, Modifier.focusRequester(titleFocus).focusable()
            .semantics { heading() }) }, navigationIcon = {
            IconButton(onClick = {
                if (page != SettingsPage.Menu) page = SettingsPage.Menu else onBack()
            }, Modifier.size(56.dp).semantics {
                contentDescription = if (page != SettingsPage.Menu)
                    tr(lang, "رجوع لقائمة الإعدادات", "Back to settings menu")
                else tr(lang, "رجوع للشاشة الرئيسية", "Back to home")
            }) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = null) }
        })
    }) { padding ->
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize().padding(padding),
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            when (page) {
                SettingsPage.Menu -> {
                    item {
                        SettingsSection(Icons.Filled.Tune,
                            tr("وضع الاستخدام", "Mode")) {
                            ChoiceRow(tr("الوضع", "Mode"), listOf(
                                "simple" to tr("بسيط", "Simple"),
                                "advanced" to tr("متقدم", "Advanced")),
                                settings.uiMode, announce) {
                                settings.uiMode = it; bump()
                            }
                            Text(if (advanced)
                                tr("الوضع المتقدم: كل الإعدادات ظاهرة — مصادر كتير، كل خدمات التلخيص والصوت، النصوص القابلة للتعديل، التشخيص.",
                                   "Advanced: every setting is visible — full source catalog, all providers, editable prompts, diagnostics.")
                            else
                                tr("الوضع البسيط: الأساسيات بس، بهدوء. إعداداتك المتقدمة محفوظة ومش هتضيع لو بدّلت.",
                                   "Simple: just the essentials, calmly. Your advanced settings are kept, never lost."),
                                style = MaterialTheme.typography.bodyMedium)
                            ChoiceRow(tr("لغة الواجهة", "Interface language"), listOf(
                                "system" to tr("حسب الجهاز", "System"),
                                "ar" to "العربية", "en" to "English"),
                                settings.uiLanguage, announce) {
                                settings.uiLanguage = it; bump()
                            }
                        }
                    }
                    groupedEntries.forEach { (group, groupEntries) ->
                        item(key = "group_$group") {
                            Text(group, style = MaterialTheme.typography.titleMedium,
                                color = MaterialTheme.colorScheme.primary,
                                modifier = Modifier.padding(top = 8.dp, start = 4.dp)
                                    .semantics { heading() })
                        }
                        items(groupEntries, key = { it.page.name }) { entry ->
                            Card(Modifier.fillMaxWidth(),
                                shape = MaterialTheme.shapes.extraLarge,
                                colors = CardDefaults.cardColors(
                                    containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
                                Row(Modifier.fillMaxWidth().heightIn(min = 72.dp)
                                        .focusRequester(menuFocus.getValue(entry.page))
                                        .clickable(role = Role.Button) {
                                            returnFocusPage = entry.page
                                            page = entry.page
                                        }
                                        .semantics(mergeDescendants = true) {
                                            contentDescription =
                                                "${entry.title}. ${entry.summary}"
                                            onClick(label = tr("افتح", "Open")) { true }
                                        }
                                        .padding(18.dp),
                                    verticalAlignment = Alignment.CenterVertically) {
                                    Box(Modifier.size(48.dp).clip(CircleShape)
                                        .background(MaterialTheme.colorScheme.primaryContainer),
                                        contentAlignment = Alignment.Center) {
                                        Icon(entry.icon, contentDescription = null,
                                            tint = MaterialTheme.colorScheme.onPrimaryContainer)
                                    }
                                    Spacer(Modifier.width(14.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(entry.title,
                                            style = MaterialTheme.typography.titleLarge)
                                        Text(entry.summary,
                                            style = MaterialTheme.typography.bodyMedium,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    }
                                    Icon(Icons.Filled.ChevronRight, contentDescription = null)
                                }
                            }
                        }
                    }
                    item {
                        OutlinedButton(onClick = onOpenOnboarding,
                            Modifier.fillMaxWidth().height(56.dp)
                                .semantics { contentDescription =
                                    tr(lang, "شغّل معالج الإعداد من الأول", "Run the setup wizard again") }) {
                            Icon(Icons.Filled.Replay, contentDescription = null)
                            Spacer(Modifier.width(6.dp))
                            Text(tr("شغّل معالج الإعداد تاني", "Run setup wizard again"))
                        }
                        Text(tr("صوت الأخبار Sawt Al-Akhbar — الإصدار 2.0.2\nأخبار العالم بصوتك المفضل، بمفاتيحك الشخصية. المفاتيح مشفرة على جهازك ومبتتبعتش غير للخدمة اللي اخترتها.",
                                "Sawt Al-Akhbar — version 2.0.2\nWorld news in your favourite voice, with your own keys. Keys are encrypted on your device and sent only to the provider you chose."),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(top = 12.dp))
                    }
                }
                SettingsPage.News -> item { NewsSettings(settings, advanced, announce) { bump() } }
                SettingsPage.Summarizer -> item {
                    ProviderSettings(settings, "sum", advanced, announce, onPreviewVoice) { bump() }
                }
                SettingsPage.Tts -> item {
                    ProviderSettings(settings, "tts", advanced, announce, onPreviewVoice) { bump() }
                }
                SettingsPage.Briefing -> item { BriefingSettings(settings, announce) { bump() } }
                SettingsPage.Profiles -> item { ProfilesSettings(settings, announce) { bump() } }
                SettingsPage.Appearance -> item {
                    AppearanceSettings(settings, onThemeChange, announce) { bump() }
                }
                SettingsPage.Schedule -> item { ScheduleSettings(settings, announce) { bump() } }
                SettingsPage.Updates -> item { UpdatesSettings(settings, announce) { bump() } }
                SettingsPage.Backup -> item { BackupSettings(settings, announce) { bump() } }
                SettingsPage.Usage -> item { UsageSettings(settings) }
                SettingsPage.Diagnostics -> item { DiagnosticsSettings(settings, announce) }
            }
            item { Spacer(Modifier.windowInsetsBottomHeight(WindowInsets.navigationBars)) }
        }
    }
}

// ---------- Shared components (v1.1.0 accessibility patterns) ----------

@Composable
fun SettingsSection(icon: ImageVector, title: String, content: @Composable ColumnScope.() -> Unit) {
    Card(Modifier.fillMaxWidth(), shape = MaterialTheme.shapes.extraLarge,
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow)) {
        Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(Modifier.size(42.dp).clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center) {
                    Icon(icon, contentDescription = null,
                        tint = MaterialTheme.colorScheme.onPrimaryContainer)
                }
                Spacer(Modifier.width(12.dp))
                Text(title, style = MaterialTheme.typography.titleLarge,
                    modifier = Modifier.semantics { heading() })
            }
            content()
        }
    }
}

/** One TalkBack stop per switch: label + spoken state, announced change. */
@Composable
fun SwitchRow(label: String, checked: Boolean, announce: (String) -> Unit = {},
              onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .toggleable(value = checked, role = Role.Switch) { v ->
                onChange(v)
                announce(tr("$label: ${if (v) "اتفعّل" else "اتقفل"}", "$label: ${if (v) "on" else "off"}"))
            }
            .semantics(mergeDescendants = true) {
                contentDescription = label
                stateDescription = if (checked) tr("مفعّل", "On") else tr("مقفول", "Off")
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, Modifier.weight(1f).padding(end = 8.dp),
            style = MaterialTheme.typography.bodyLarge)
        Switch(checked = checked, onCheckedChange = null,
            modifier = Modifier.clearAndSetSemantics { })
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ChoiceRow(label: String, options: List<Pair<String, String>>, selected: String,
              announce: (String) -> Unit = {}, onPick: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()) {
            options.forEach { (value, text) ->
                FilterChip(selected = value == selected,
                    onClick = { onPick(value); announce(tr("$label: اخترت $text", "$label: selected $text")) },
                    label = { Text(text) },
                    modifier = Modifier.heightIn(min = 52.dp)
                        .semantics {
                            contentDescription = "$label: $text"
                        })
            }
        }
    }
}

/** Multi-select chips (categories, days): each chip speaks its state. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MultiChoiceRow(label: String, options: List<Pair<String, String>>,
                   selected: Set<String>, announce: (String) -> Unit = {},
                   onToggle: (String, Boolean) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() })
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth()) {
            options.forEach { (value, text) ->
                val on = value in selected
                FilterChip(selected = on,
                    onClick = {
                        onToggle(value, !on)
                        announce(tr("$text: ${if (!on) "اتفعّل" else "اتقفل"}", "$text: ${if (!on) "on" else "off"}"))
                    },
                    label = { Text(text) },
                    modifier = Modifier.heightIn(min = 52.dp)
                        .semantics {
                            contentDescription = "$label: $text"
                        })
            }
        }
    }
}

/** Labelled text field + explicit save button (announced). */
@Composable
fun TextSetting(label: String, initial: String, announce: (String) -> Unit,
                hint: String = "", singleLine: Boolean = true, secure: Boolean = false,
                saveLabel: String = tr("احفظ", "Save"), onSave: (String) -> Unit) {
    var value by remember(initial) { mutableStateOf(initial) }
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        if (secure) {
            val state = rememberTextFieldState(initial)
            OutlinedSecureTextField(state, label = { Text(label) },
                modifier = Modifier.fillMaxWidth())
            Button(onClick = {
                onSave(state.text.toString().trim())
                announce(if (state.text.isNotBlank()) tr("اتحفظ: $label", "Saved: $label") else tr("اتمسح: $label", "Cleared: $label"))
            }, Modifier.fillMaxWidth().height(52.dp)
                .semantics { contentDescription = "$saveLabel: $label" }) { Text(saveLabel) }
        } else {
            OutlinedTextField(value, { value = it }, label = { Text(label) },
                modifier = Modifier.fillMaxWidth(), singleLine = singleLine,
                minLines = if (singleLine) 1 else 3)
            Button(onClick = { onSave(value.trim()); announce(tr("اتحفظ: $label", "Saved: $label")) },
                Modifier.fillMaxWidth().height(52.dp)
                    .semantics { contentDescription = "$saveLabel: $label" }) { Text(saveLabel) }
        }
        if (hint.isNotBlank()) Text(hint, style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

/** Accessible pick-list dialog: one radio stop per option, current spoken. */
@Composable
fun PickerDialog(title: String, options: List<Pair<String, String>>, selected: String,
                 announce: (String) -> Unit, onDismiss: () -> Unit,
                 onPick: (String) -> Unit) {
    AlertDialog(onDismissRequest = onDismiss,
        title = { Text(title, Modifier.semantics { heading() }) },
        text = {
            LazyColumn(Modifier.heightIn(max = 520.dp)) {
                items(options) { (value, text) ->
                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp)
                            .selectable(selected = value == selected, role = Role.RadioButton) {
                                onPick(value); announce(tr("اخترت $text", "Selected $text")); onDismiss()
                            }
                            .semantics(mergeDescendants = true) {
                                contentDescription = text
                            },
                        verticalAlignment = Alignment.CenterVertically) {
                        RadioButton(selected = value == selected, onClick = null,
                            modifier = Modifier.clearAndSetSemantics { })
                        Text(text, style = MaterialTheme.typography.bodyLarge)
                    }
                }
            }
        }, confirmButton = {
            TextButton(onClick = onDismiss, Modifier.heightIn(min = 52.dp)) { Text(tr("إغلاق", "Close")) }
        })
}

@Composable
fun PickerButton(label: String, currentText: String, onClick: () -> Unit) {
    OutlinedButton(onClick = onClick, Modifier.fillMaxWidth().heightIn(min = 60.dp)
        .semantics { contentDescription = tr("$label. الحالي: $currentText. دوس عشان تغيّر", "$label. Current: $currentText. Tap to change") }) {
        Text("$label: $currentText", style = MaterialTheme.typography.titleMedium)
    }
}

fun healthText(settings: Settings, id: String): String {
    val health = settings.sourceHealth(id)
    if (health.isBlank()) return ""
    val parts = health.split("|")
    val ok = parts.getOrNull(0) == "ok"
    val whenMs = parts.getOrNull(1)?.toLongOrNull() ?: 0
    val newest = parts.getOrNull(2)?.toLongOrNull() ?: 0
    return if (ok) tr("✓ شغال — آخر فحص ${fmtTime(whenMs)}", "✓ Working — last checked ${fmtTime(whenMs)}") +
        if (newest > 0) tr("، أحدث خبر ${fmtTime(newest)}", ", newest story ${fmtTime(newest)}") else ""
    else tr("⚠ آخر محاولة فشلت ${fmtTime(whenMs)}: ${parts.getOrNull(3) ?: ""}", "⚠ Last attempt failed ${fmtTime(whenMs)}: ${parts.getOrNull(3) ?: ""}")
}

// ---------- News & sources ----------

@Composable
fun NewsSettings(settings: Settings, advanced: Boolean, announce: (String) -> Unit,
                 bump: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var regionOpen by remember { mutableStateOf(false) }
    var showAllCatalog by remember { mutableStateOf(false) }
    var lastDeleted by remember { mutableStateOf<CustomFeed?>(null) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SettingsSection(Icons.Filled.Favorite, tr("إيه اللي يهمني", "What matters to me")) {
            Text(tr("النشرة بتتجمع من أخبار كتير، والمحرر الذكي بيختار اللي يهمك فعلًا ويرمي الحشو. اكتب اهتماماتك بكلامك العادي.",
                    "The briefing is gathered from many stories, and the AI editor picks what actually matters to you and drops the junk. Write your interests in your own words."),
                style = MaterialTheme.typography.bodyMedium)
            TextSetting(tr("اهتماماتي (مثال: اقتصاد مصر، التكنولوجيا، الأهلي، من غير أخبار مشاهير)",
                    "My interests (e.g. Egypt economy, technology, my team, no celebrity news)"),
                settings.interests, announce, singleLine = false) {
                settings.interests = it; bump()
            }
            ChoiceRow(tr("صرامة فلترة الحشو", "Junk-filter strictness"), listOf(
                "light" to tr("خفيفة", "Light"),
                "balanced" to tr("متوازنة", "Balanced"),
                "strict" to tr("صارمة", "Strict")),
                settings.editorStrictness, announce) {
                settings.editorStrictness = it; bump()
            }
        }
        SettingsSection(Icons.Filled.Public, tr("الدولة واللغة", "Region & language")) {
            PickerButton(tr("دولة/منطقة الأخبار", "News region"),
                Regions.byId(settings.regionId).displayName) { regionOpen = true }
            if (regionOpen) PickerDialog(
                tr("اختر دولة الأخبار", "Choose news region"),
                Regions.all.map { it.id to it.displayName }, settings.regionId, announce,
                onDismiss = { regionOpen = false }) { id ->
                settings.regionId = id; bump()
                val r = Regions.byId(id)
                announce(tr("أخبارك دلوقتي من ${r.displayName}", "Your news is now from ${r.displayName}"))
            }
            SwitchRow(tr("أخبار جوجل حسب الدولة والقسم", "Google News for this region"),
                settings.googleNewsEnabled, announce) {
                settings.googleNewsEnabled = it; bump()
            }
            MultiChoiceRow(tr("أقسام أخبار جوجل", "Google News categories"),
                Categories.all.map { it.id to it.displayName },
                settings.categoryIds.toSet(), announce) { id, on ->
                val cur = settings.categoryIds.toMutableList()
                if (on && id !in cur) cur.add(id)
                if (!on) cur.remove(id)
                settings.categoryIds = cur.ifEmpty { listOf("top") }; bump()
            }
            Text(tr("الأقسام بتتاخد من موضوعات أخبار جوجل لنسخة دولتك. تقدر تفعّل كذا قسم، ", "Categories come from Google News topics for your region edition. You can enable several, ") +
                tr("والأخبار المكررة بتتشال تلقائيًا.", "and duplicate stories are removed automatically."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SettingsSection(Icons.Filled.RssFeed, tr("المصادر", "Sources")) {
            val visible = if (showAllCatalog) Sources.presets
                else NewsFeeds.visiblePresets(settings.regionId)
            // Grouped by country (selected region first), then general
            // Arabic / English / world. Headings for TalkBack navigation.
            val regionGl = Regions.byId(settings.regionId).gl
            fun groupKey(src: FeedSource) =
                src.feedCountry.ifBlank { src.group.ifBlank { "world" } }
            fun groupTitle(key: String): String = when (key) {
                "ar" -> tr("مصادر عربية عامة", "General Arabic sources")
                "en" -> tr("مصادر إنجليزية وعالمية", "English & world sources")
                "world" -> tr("مصادر عالمية", "World sources")
                else -> Regions.all.firstOrNull {
                    it.gl.equals(key, ignoreCase = true) }?.displayName ?: key
            }
            val grouped = visible.groupBy { groupKey(it) }
            val groupKeys = grouped.keys.sortedWith(compareBy<String> { key ->
                when {
                    key.equals(regionGl, ignoreCase = true) -> 0
                    key !in listOf("ar", "en", "world") -> 1
                    key == "ar" -> 2
                    key == "en" -> 3
                    else -> 4
                }
            }.thenBy { groupTitle(it) })
            groupKeys.forEach { group ->
                val inGroup = grouped[group].orEmpty()
                if (inGroup.isNotEmpty()) {
                    val title = groupTitle(group)
                    Text(tr("$title (${inGroup.size})", "$title (${inGroup.size})"),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.semantics { heading() })
                    val allOn = inGroup.all { settings.sourceOn(it) }
                    OutlinedButton(onClick = {
                        inGroup.forEach { settings.setSourceOn(it, !allOn) }
                        bump()
                        announce(if (!allOn)
                            tr("فعّلنا كل مصادر $title (${inGroup.size})",
                               "Enabled all $title sources (${inGroup.size})")
                        else tr("قفلنا كل مصادر $title",
                               "Disabled all $title sources"))
                    }, Modifier.fillMaxWidth().heightIn(min = 52.dp)
                        .semantics { contentDescription = if (!allOn)
                            tr("فعّل كل مصادر $title", "Enable all $title sources")
                        else tr("اقفل كل مصادر $title", "Disable all $title sources") }) {
                        Text(if (!allOn)
                            tr("فعّل كل مصادر $title", "Enable all $title sources")
                        else tr("اقفل كل مصادر $title", "Disable all $title sources"))
                    }
                    inGroup.forEach { src ->
                        Column {
                            SwitchRow(src.displayName, settings.sourceOn(src), announce) {
                                settings.setSourceOn(src, it); bump()
                            }
                            val health = healthText(settings, src.id)
                            if (health.isNotBlank()) Text(health,
                                style = MaterialTheme.typography.bodySmall,
                                color = if (health.startsWith("✓"))
                                    MaterialTheme.colorScheme.onSurfaceVariant
                                else MaterialTheme.colorScheme.error,
                                modifier = Modifier.padding(start = 8.dp))
                            if (advanced && settings.sourceOn(src)) {
                                val w = settings.sourceWeight(src.id)
                                val wText = when (w) {
                                    2 -> tr("أولوية عالية جدًا", "Very high priority"); 1 -> tr("أولوية عالية", "High priority")
                                    -1 -> tr("أولوية منخفضة", "Low priority"); -2 -> tr("أولوية منخفضة جدًا", "Very low priority")
                                    else -> tr("أولوية عادية", "Normal priority")
                                }
                                OutlinedButton(onClick = {
                                    val next = if (w >= 2) -2 else w + 1
                                    settings.setSourceWeight(src.id, next); bump()
                                    announce(tr("أولوية ${src.displayName} بقت ${when (next) {
                                        2 -> "عالية جدًا"; 1 -> "عالية"; -1 -> "منخفضة"
                                        -2 -> "منخفضة جدًا"; else -> "عادية" }}", "Priority of ${src.displayName} is now ${when (next) { 2 -> "very high"; 1 -> "high"; -1 -> "low"; -2 -> "very low"; else -> "normal" }}"))
                                }, Modifier.heightIn(min = 52.dp)
                                    .semantics {
                                        contentDescription =
                                            tr("غيّر أولوية مصدر ${src.displayName}. الحالية: $wText", "Change priority of source ${src.displayName}. Current: $wText")
                                        stateDescription = wText
                                    }) {
                                    Text(wText)
                                }
                            }
                        }
                    }
                }
            }
            SwitchRow(tr("اظهر كل كتالوج المصادر (كل الدول واللغات)", "Show the full source catalog (all countries and languages)"),
                showAllCatalog, announce) { showAllCatalog = it }
            Text(tr("كل مصدر هنا اتجرّب واشتغل وقت إصدار النسخة دي. المصادر اللي وقفت ", "Every source here was tested and working when this version was released. Sources that stopped working ") +
                tr("(زي اليوم السابع والعربية وفرانس 24) مش موجودة عشان متزعجكش بأخطاء — ", "(such as Youm7, Al Arabiya and France 24) are not included, so they do not bother you with errors — ") +
                tr("لو رجعت، ضيفها كمصدر مخصص تحت.", "if they come back, add them as a custom source below."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SettingsSection(Icons.Filled.AddCircle, tr("مصادري الخاصة", "My custom sources")) {
            val feeds = settings.customFeeds
            if (feeds.isEmpty()) Text(tr("لسه مفيش مصادر خاصة. ضيف رابط RSS أو Atom لأي موقع، ", "No custom sources yet. Add an RSS or Atom link for any site, ") +
                tr("أو اعمل مصدر بحث أخبار جوجل عن موضوع يهمك.", "or create a Google News search source for a topic you care about."),
                style = MaterialTheme.typography.bodyMedium)
            feeds.forEach { feed ->
                Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    SwitchRow(feed.name, feed.on, announce) { on ->
                        settings.customFeeds = feeds.map {
                            if (it.id == feed.id) it.copy(on = on) else it
                        }; bump()
                    }
                    Text(feed.url, style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    val health = healthText(settings, feed.id)
                    if (health.isNotBlank()) Text(health,
                        style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(onClick = {
                            announce(tr("بنجرّب مصدر ${feed.name}…", "Testing source ${feed.name}…"))
                            scope.launch {
                                val msg = withContext(Dispatchers.IO) {
                                    try {
                                        val region = Regions.byId(settings.regionId)
                                        val url = UrlTemplates.resolve(feed.url, region, feed.name)
                                        val parsed = FeedParser.parse(
                                            Net.getText(url), feed.name, tr("مخصص", "Custom"))
                                        val newest = parsed.maxOfOrNull { it.publishedAt } ?: 0
                                        settings.setSourceHealth(feed.id,
                                            "ok|${System.currentTimeMillis()}|$newest|${parsed.size}")
                                        tr("مصدر ${feed.name} شغال: وصل ${parsed.size} خبر", "Source ${feed.name} works: ${parsed.size} stories arrived") +
                                            if (newest > 0) tr("، أحدثهم ${fmtTime(newest)}.", "; newest ${fmtTime(newest)}.") else "."
                                    } catch (e: Exception) {
                                        settings.setSourceHealth(feed.id,
                                            "fail|${System.currentTimeMillis()}|0|${e.message}")
                                        ErrorLog.log(ctx, "Custom feed ${feed.name}: ${e.message}")
                                        tr("مصدر ${feed.name} فشل: ${e.message}", "Source ${feed.name} failed: ${e.message}")
                                    }
                                }
                                bump(); announce(msg)
                            }
                        }, Modifier.weight(1f).heightIn(min = 52.dp)
                            .semantics { contentDescription = tr("جرّب مصدر ${feed.name} دلوقتي", "Test source ${feed.name} now") }) {
                            Text(tr("جرّب المصدر", "Test source"))
                        }
                        OutlinedButton(onClick = {
                            lastDeleted = feed
                            settings.customFeeds = feeds.filter { it.id != feed.id }; bump()
                            announce(tr("مسحنا مصدر ${feed.name}. تقدر ترجّعه من زر التراجع تحت.", "Deleted source ${feed.name}. You can restore it with the undo button below."))
                        }, Modifier.weight(1f).heightIn(min = 52.dp)
                            .semantics { contentDescription = tr("امسح مصدر ${feed.name}", "Delete source ${feed.name}") }) {
                            Icon(Icons.Filled.Delete, contentDescription = null)
                            Spacer(Modifier.width(6.dp)); Text(tr("امسح", "Delete"))
                        }
                    }
                }
            }
            if (lastDeleted != null) {
                val deleted = lastDeleted!!
                Button(onClick = {
                    settings.customFeeds = settings.customFeeds + deleted
                    lastDeleted = null; bump()
                    announce(tr("رجّعنا مصدر ${deleted.name}", "Restored source ${deleted.name}"))
                }, Modifier.fillMaxWidth().height(52.dp)
                    .semantics { contentDescription = tr("تراجع عن مسح مصدر ${deleted.name}", "Undo deleting source ${deleted.name}") }) {
                    Icon(Icons.Filled.Undo, contentDescription = null)
                    Spacer(Modifier.width(6.dp)); Text(tr("تراجع: رجّع ${deleted.name}", "Undo: restore ${deleted.name}"))
                }
            }
            var newName by remember { mutableStateOf("") }
            var newUrl by remember { mutableStateOf("") }
            OutlinedTextField(newName, { newName = it },
                label = { Text(tr("اسم المصدر الجديد", "New source name")) },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            OutlinedTextField(newUrl, { newUrl = it },
                label = { Text(tr("رابط RSS أو Atom", "RSS or Atom link")) },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Button(onClick = {
                val url = newUrl.trim()
                if (url.startsWith("http")) {
                    val feed = CustomFeed("custom_${System.currentTimeMillis()}",
                        newName.trim().ifBlank { CustomFeeds.hostName(url) }, url, true)
                    settings.customFeeds = settings.customFeeds + feed
                    newName = ""; newUrl = ""; bump()
                    announce(tr("اتضاف مصدر ${feed.name} واتفعّل", "Added and enabled source ${feed.name}"))
                } else announce(tr("الرابط لازم يبدأ بـ http أو https", "The link must start with http or https"))
            }, enabled = newUrl.isNotBlank(),
                modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Icon(Icons.Filled.Add, contentDescription = null)
                Spacer(Modifier.width(6.dp)); Text(tr("ضيف المصدر", "Add source"))
            }
            var query by remember { mutableStateOf("") }
            OutlinedTextField(query, { query = it },
                label = { Text(tr("موضوع بحث أخبار جوجل (مثال: الذكاء الاصطناعي)", "Google News search topic (e.g. artificial intelligence)")) },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Button(onClick = {
                if (query.isNotBlank()) {
                    val feed = UrlTemplates.googleSearchFeed(
                        query, Regions.byId(settings.regionId))
                    settings.customFeeds = settings.customFeeds + feed
                    query = ""; bump()
                    announce(tr("اتضاف مصدر بحث: ${feed.name}", "Added search source: ${feed.name}"))
                }
            }, enabled = query.isNotBlank(),
                modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Icon(Icons.Filled.Search, contentDescription = null)
                Spacer(Modifier.width(6.dp)); Text(tr("اعمل مصدر بحث", "Create search source"))
            }
            if (advanced) Text(tr("متقدم: رابط المصدر يقدر يحتوي متغيرات {lang} و{country} و{query} ", "Advanced: a source link can contain the variables {lang}, {country} and {query}, ") +
                tr("وبتتبدل بلغة ودولة واسم المصدر وقت الجلب، فمصدر واحد يمشي مع أي دولة.", "replaced with the language, country and source name when fetching, so one source works with any country."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SettingsSection(Icons.Filled.FilterAlt, tr("كلمات تهمك", "Keywords")) {
            TextSetting(tr("كلمات أتابعها (افصل بفاصلة) — بتطلع فوق", "Keywords I follow (comma-separated) — shown first"),
                settings.followKeywords, announce) { settings.followKeywords = it; bump() }
            TextSetting(tr("كلمات أحظرها (افصل بفاصلة) — بتتشال خالص", "Keywords I block (comma-separated) — removed completely"),
                settings.blockKeywords, announce) { settings.blockKeywords = it; bump() }
            TextSetting(tr("مدينة أو منطقة تهمك (اختياري) — أخبارها بتطلع فوق", "City or area you care about (optional) — its news is shown first"),
                settings.governorate, announce) { settings.governorate = it; bump() }
        }
    }
}

// ---------- Provider pages (summarizer + TTS) ----------

@Composable
fun ProviderSettings(settings: Settings, kind: String, advanced: Boolean,
                     announce: (String) -> Unit, onPreviewVoice: (String?) -> Unit,
                     bump: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val isSum = kind == "sum"
    var modelsOpen by remember { mutableStateOf(false) }
    var fetchedModels by remember { mutableStateOf<List<String>>(emptyList()) }
    var busy by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SettingsSection(if (isSum) Icons.Filled.Summarize else Icons.Filled.RecordVoiceOver,
            if (isSum) tr("خدمة التلخيص", "Summarizer provider")
            else tr("خدمة الصوت", "Voice provider")) {
            Text(if (isSum)
                tr("الملخّص بيكتب نص النشرة. اختر خدمة واحدة؛ مفاتيح وإعدادات كل خدمة بتتحفظ لوحدها، ", "The summarizer writes the briefing text. Choose one provider; each provider keys and settings are stored separately, ") +
                    tr("فالتبديل بينهم مش بيضيّع حاجة.", "so switching between them loses nothing.")
            else
                tr("خدمة الصوت بتقرا النص. مستقلة تمامًا عن الملخّص: تقدر تلخّص بخدمة وتسمع بخدمة تانية، ", "The voice provider reads the text. It is fully independent of the summarizer: summarize with one provider and listen with another, ") +
                    tr("أو بصوت الجهاز من غير مفتاح.", "or use the device voice with no key."),
                style = MaterialTheme.typography.bodyMedium)
            if (isSum) {
                ChoiceRow(tr("خدمة التلخيص", "Summarizer"),
                    SummarizerPresets.all.map { it.id to it.displayName },
                    settings.summarizerProvider, announce) {
                    settings.summarizerProvider = it; bump()
                }
            } else {
                ChoiceRow(tr("خدمة الصوت", "Voice provider"),
                    TtsPresets.all.map { it.id to it.displayName },
                    settings.ttsProvider, announce) {
                    settings.ttsProvider = it; bump()
                }
            }
            val presetId = if (isSum) settings.summarizerProvider else settings.ttsProvider
            val hint = if (isSum) SummarizerPresets.byId(presetId).hint
                else TtsPresets.byId(presetId).hint
            if (hint.isNotBlank()) Text(hint, style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            ProviderFields(settings, kind, presetId, advanced, announce, onPreviewVoice, bump)
            // Test + fetch models
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    if (busy) return@Button
                    busy = true
                    announce(tr("بنجرّب الاتصال…", "Testing the connection…"))
                    scope.launch {
                        val msg = try {
                            if (isSum) withContext(Dispatchers.IO) {
                                Summarizers.testConnection(settings)
                            } else {
                                // TTS test = synthesize the preview sample.
                                onPreviewVoice(null)
                                tr("بنجهز عينة صوت للتجربة… لو سمعتها، الخدمة شغالة.", "Preparing a voice sample to test… if you hear it, the provider works.")
                            }
                        } catch (e: Exception) {
                            ErrorLog.log(ctx, "Provider test $kind/$presetId: ${e.message}")
                            tr("الاتصال فشل: ${e.message}", "Connection failed: ${e.message}")
                        }
                        busy = false; announce(msg)
                    }
                }, enabled = !busy, modifier = Modifier.weight(1f).height(56.dp)
                    .semantics { contentDescription =
                        if (isSum) tr("جرّب اتصال خدمة التلخيص", "Test the summarizer connection") else tr("جرّب خدمة الصوت بعينة", "Test the voice provider with a sample") }) {
                    Icon(Icons.Filled.WifiTethering, contentDescription = null)
                    Spacer(Modifier.width(6.dp))
                    Text(if (busy) tr("بنجرّب…", "Testing…") else tr("جرّب الاتصال", "Test connection"))
                }
                if (isSum) OutlinedButton(onClick = {
                    if (busy) return@OutlinedButton
                    busy = true
                    announce(tr("بنجيب قائمة النماذج…", "Fetching the model list…"))
                    scope.launch {
                        try {
                            fetchedModels = withContext(Dispatchers.IO) {
                                Summarizers.fetchModels(settings)
                            }
                            modelsOpen = true
                            announce(tr("وصلنا ${fetchedModels.size} نموذج. اختر واحد من القائمة.", "Got ${fetchedModels.size} models. Choose one from the list."))
                        } catch (e: Exception) {
                            ErrorLog.log(ctx, "Fetch models: ${e.message}")
                            announce(tr("معرفناش نجيب النماذج: ${e.message}", "Could not fetch models: ${e.message}"))
                        }
                        busy = false
                    }
                }, enabled = !busy, modifier = Modifier.weight(1f).height(56.dp)
                    .semantics { contentDescription = tr("اجلب قائمة النماذج من الخدمة واختر منها", "Fetch the model list from the provider and choose from it") }) {
                    Icon(Icons.Filled.List, contentDescription = null)
                    Spacer(Modifier.width(6.dp)); Text(tr("اجلب النماذج", "Fetch models"))
                }
            }
            if (modelsOpen) PickerDialog(tr("اختر نموذج التلخيص", "Choose summarizer model"),
                fetchedModels.map { it to it }, settings.sumModel(presetId), announce,
                onDismiss = { modelsOpen = false }) { model ->
                settings.setSumModel(presetId, model); bump()
            }
        }
        if (advanced) {
            ProviderProfilesSection(settings, kind, announce, bump)
            AdvancedProviderFields(settings, kind,
                if (isSum) settings.summarizerProvider else settings.ttsProvider,
                announce, bump)
        }
    }
}

@Composable
fun ProviderFields(settings: Settings, kind: String, presetId: String, advanced: Boolean,
                   announce: (String) -> Unit, onPreviewVoice: (String?) -> Unit,
                   bump: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val isSum = kind == "sum"
    when {
        presetId == "gemini" -> {
            val keyState = rememberTextFieldState(settings.apiKey)
            OutlinedSecureTextField(keyState,
                label = { Text(tr("مفتاح Gemini API (Google AI Studio)", "Gemini API key (Google AI Studio)")) },
                modifier = Modifier.fillMaxWidth())
            Text((if (settings.apiKey.isNotBlank()) tr("المفتاح محفوظ حاليًا. ", "A key is currently saved. ")
                  else tr("مفيش مفتاح محفوظ حاليًا. ", "No key is currently saved. ")) +
                if (settings.secureAvailable)
                    tr("بيتحفظ مشفّر على الجهاز ومبيتبعتش غير لـ Google.", "It is stored encrypted on the device and sent only to Google.")
                else tr("⚠ التخزين المشفّر مش متاح على الجهاز ده.", "⚠ Encrypted storage is not available on this device."))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = {
                    settings.apiKey = keyState.text.toString(); bump()
                    announce(if (keyState.text.isNotBlank()) tr("اتحفظ مفتاح Gemini", "Gemini key saved")
                             else tr("مسحنا المفتاح المحفوظ", "Saved key deleted"))
                }, Modifier.weight(1f).height(52.dp)) { Text(tr("احفظ المفتاح", "Save key")) }
                OutlinedButton(onClick = {
                    ctx.startActivity(Intent(Intent.ACTION_VIEW,
                        Uri.parse("https://aistudio.google.com/apikey")))
                }, Modifier.weight(1f).height(52.dp)
                    .semantics { contentDescription = tr("افتح Google AI Studio عشان تعمل مفتاح مجاني", "Open Google AI Studio to create a free key") }) {
                    Text(tr("اعمل مفتاح مجاني", "Create a free key"))
                }
            }
            if (isSum) {
                ChoiceRow(tr("نموذج التلخيص", "Summarizer model"), listOf(
                    "gemini-3.1-flash-lite" to tr("الأرخص Flash-Lite", "Cheapest Flash-Lite"),
                    "gemini-3.8-flash" to tr("أحدث Flash", "Latest Flash")), settings.summarizerModel, announce) {
                    settings.summarizerModel = it; bump()
                }
                if (advanced) TextSetting(tr("أو اسم نموذج تلخيص يدوي", "Or a manual summarizer model name"),
                    settings.summarizerModel, announce) {
                    settings.summarizerModel = it; bump()
                }
            } else {
                ChoiceRow(tr("نموذج الصوت TTS", "Voice (TTS) model"), listOf(
                    "gemini-3.8-flash-lite-tts" to tr("Flash-Lite TTS (أرخص)", "Flash-Lite TTS (cheaper)"),
                    "gemini-3.8-flash-tts" to tr("Flash TTS (أجود)", "Flash TTS (better quality)")), settings.ttsModel, announce) {
                    settings.ttsModel = it; bump()
                }
                if (advanced) TextSetting(tr("أو اسم نموذج صوت يدوي", "Or a manual voice model name"),
                    settings.ttsModel, announce) { settings.ttsModel = it; bump() }
                var voiceOpen by remember { mutableStateOf(false) }
                PickerButton(tr("صوت القارئ", "Reader voice"), settings.voice) { voiceOpen = true }
                OutlinedButton(onClick = { onPreviewVoice(settings.voice) },
                    Modifier.fillMaxWidth().height(56.dp)
                        .semantics { contentDescription = tr("اسمع معاينة صوت ${settings.voice}", "Hear a preview of voice ${settings.voice}") }) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp)); Text(tr("اسمع معاينة الصوت الحالي", "Hear a preview of the current voice"))
                }
                if (voiceOpen) {
                    AlertDialog(onDismissRequest = { voiceOpen = false },
                        title = { Text(tr("اختر الصوت", "Choose voice"), Modifier.semantics { heading() }) },
                        text = {
                            LazyColumn(Modifier.height(460.dp)) {
                                itemsIndexed(Sources.voices) { _, v ->
                                    Row(Modifier.fillMaxWidth().heightIn(min = 56.dp),
                                        verticalAlignment = Alignment.CenterVertically) {
                                        TextButton(onClick = {
                                            settings.voice = v; voiceOpen = false; bump()
                                            announce(tr("اخترت صوت $v", "Selected voice $v"))
                                        }, Modifier.weight(1f).heightIn(min = 56.dp)
                                            .semantics {
                                                contentDescription = tr("اختر صوت $v", "Choose voice $v")
                                                selected = v == settings.voice
                                                stateDescription = if (v == settings.voice)
                                                    tr("الصوت الحالي", "Current voice") else tr("مش مختار", "Not selected")
                                            }) { Text(if (v == settings.voice) "✓ $v" else v) }
                                        IconButton(onClick = { onPreviewVoice(v) },
                                            Modifier.size(52.dp)
                                                .semantics { contentDescription = tr("اسمع معاينة صوت $v", "Hear a preview of voice $v") }) {
                                            Icon(Icons.Filled.PlayCircle, contentDescription = null)
                                        }
                                    }
                                }
                            }
                        }, confirmButton = {
                            TextButton(onClick = { voiceOpen = false },
                                Modifier.heightIn(min = 52.dp)) { Text(tr("إغلاق", "Close")) }
                        })
                }
                TextSetting(tr("أسلوب القراءة (Style) — توجيه للصوت ومبيتقراش بصوت عالي", "Reading style — guidance for the voice, not read aloud"),
                    settings.style, announce, singleLine = false) {
                    settings.style = it; bump()
                }
            }
        }
        presetId == "android" -> {
            Text(tr("صوت الجهاز بيشتغل من غير مفتاح ومن غير نت لو الصوت محمّل على الموبايل. ", "The device voice works with no key and no internet if the voice is downloaded on the phone. ") +
                tr("اللغة بتتاخد من لغة الملخص والدولة. سيب اسم الصوت فاضي عشان يختار تلقائيًا صوت محمّل على الجهاز بدون إنترنت لو موجود.", "The language comes from the summary language and region. Leave the voice name empty to automatically prefer a downloaded offline voice."),
                style = MaterialTheme.typography.bodyMedium)
            TextSetting(tr("اسم صوت الجهاز (اختياري)", "Device voice name (optional)"), settings.ttsVoiceFor("android"),
                announce) { settings.setTtsVoiceFor("android", it); bump() }
            var deviceVoices by remember { mutableStateOf<List<DeviceVoiceInfo>>(emptyList()) }
            var voicesOpen by remember { mutableStateOf(false) }
            OutlinedButton(onClick = {
                announce(tr("بنجيب أصوات الجهاز…", "Fetching device voices…"))
                scope.launch {
                    deviceVoices = AndroidTts.voices(ctx, settings.dialect,
                        Regions.byId(settings.regionId))
                    if (deviceVoices.isEmpty())
                        announce(tr("ملقيناش أصوات محمّلة للغة دي على الجهاز. حمّلها من إعدادات الموبايل: تحويل النص إلى كلام.", "No downloaded voices found for this language on the device. Download them from phone settings: Text-to-speech."))
                    else { voicesOpen = true; announce(tr("لقينا ${deviceVoices.size} صوت. اختر واحد.", "Found ${deviceVoices.size} voices. Choose one.")) }
                }
            }, Modifier.fillMaxWidth().height(56.dp)
                .semantics { contentDescription = tr("اجلب أصوات الجهاز المحمّلة واختر منها", "Fetch downloaded device voices and choose from them") }) {
                Icon(Icons.Filled.List, contentDescription = null)
                Spacer(Modifier.width(6.dp)); Text(tr("اجلب أصوات الجهاز", "Fetch device voices"))
            }
            if (voicesOpen) PickerDialog(tr("اختر صوت الجهاز", "Choose device voice"),
                listOf("" to tr("تلقائي — يفضّل صوت بدون إنترنت", "Automatic — prefers an offline voice")) +
                    deviceVoices.map { it.name to it.label },
                settings.ttsVoiceFor("android"), announce,
                onDismiss = { voicesOpen = false }) { v ->
                settings.setTtsVoiceFor("android", v); bump()
            }
            OutlinedButton(onClick = { onPreviewVoice(null) },
                Modifier.fillMaxWidth().height(56.dp)
                    .semantics { contentDescription = tr("اسمع معاينة صوت الجهاز", "Hear a preview of the device voice") }) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(6.dp)); Text(tr("اسمع معاينة", "Hear preview"))
            }
        }
        presetId == "elevenlabs" -> {
            TextSetting(tr("مفتاح ElevenLabs API", "ElevenLabs API key"), settings.providerKey("tts_elevenlabs"),
                announce, secure = true,
                hint = if (settings.providerKey("tts_elevenlabs").isNotBlank())
                    tr("المفتاح محفوظ مشفّر على الجهاز.", "The key is stored encrypted on the device.") else tr("مفيش مفتاح محفوظ حاليًا.", "No key is currently saved.")) {
                settings.setTtsKey("elevenlabs", it); bump()
            }
            TextSetting(tr("معرّف الصوت (Voice ID)", "Voice ID"), settings.ttsVoiceFor("elevenlabs"),
                announce, hint = tr("من مكتبة أصوات ElevenLabs في حسابك.", "From the ElevenLabs voice library in your account.")) {
                settings.setTtsVoiceFor("elevenlabs", it); bump()
            }
            TextSetting(tr("نموذج ElevenLabs", "ElevenLabs model"), settings.ttsModelFor("elevenlabs"),
                announce, hint = tr("الافتراضي eleven_multilingual_v2 ويدعم العربية.", "Default is eleven_multilingual_v2, which supports Arabic.")) {
                settings.setTtsModelFor("elevenlabs", it); bump()
            }
            OutlinedButton(onClick = { onPreviewVoice(null) },
                Modifier.fillMaxWidth().height(56.dp)
                    .semantics { contentDescription = tr("اسمع معاينة صوت ElevenLabs", "Hear a preview of the ElevenLabs voice") }) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(6.dp)); Text(tr("اسمع معاينة", "Hear preview"))
            }
        }
        else -> {
            // OpenAI-compatible family (summarizer or TTS).
            val base = if (isSum) settings.sumBaseUrl(presetId) else settings.ttsBaseUrl(presetId)
            TextSetting(tr("عنوان الأساس (Base URL)", "Base URL"), base, announce,
                hint = if (base.startsWith("http://") &&
                    !ProviderConfig("", "", base, "", "").isLocal)
                    tr("⚠ العنوان ده http مش https: المفتاح هيتبعت من غير تشفير. استخدم https إلا لو سيرفر محلي.", "⚠ This address is http, not https: the key will be sent unencrypted. Use https unless it is a local server.")
                else tr("مثال: https://api.openai.com/v1 — من غير /chat/completions في الآخر.", "Example: https://api.openai.com/v1 — without /chat/completions at the end.")) {
                if (isSum) settings.setSumBaseUrl(presetId, it)
                else settings.setTtsBaseUrl(presetId, it)
                bump()
            }
            val key = if (isSum) settings.sumKey(presetId)
                else settings.providerKey("tts_$presetId")
            val keyOptional = if (isSum) SummarizerPresets.byId(presetId).keyOptional else false
            TextSetting(tr("مفتاح API", "API key") + if (keyOptional) tr(" (اختياري للسيرفر المحلي)", " (optional for a local server)") else "",
                key, announce, secure = true,
                hint = if (key.isNotBlank()) tr("المفتاح محفوظ مشفّر على الجهاز.", "The key is stored encrypted on the device.")
                    else tr("مفيش مفتاح محفوظ حاليًا.", "No key is currently saved.")) {
                if (isSum) settings.setSumKey(presetId, it)
                else settings.setTtsKey(presetId, it)
                bump()
            }
            val model = if (isSum) settings.sumModel(presetId)
                else settings.ttsModelFor(presetId)
            TextSetting(if (isSum) tr("اسم نموذج التلخيص", "Summarizer model name") else tr("اسم نموذج الصوت", "Voice model name"),
                model, announce) {
                if (isSum) settings.setSumModel(presetId, it)
                else settings.setTtsModelFor(presetId, it)
                bump()
            }
            if (!isSum) {
                val voices = TtsPresets.byId(presetId).presetVoices
                if (voices.isNotEmpty()) ChoiceRow(tr("الصوت", "Voice"),
                    voices.map { it to it }, settings.ttsVoiceFor(presetId), announce) {
                    settings.setTtsVoiceFor(presetId, it); bump()
                }
                TextSetting(tr("أو اسم صوت يدوي", "Or a manual voice name"), settings.ttsVoiceFor(presetId), announce) {
                    settings.setTtsVoiceFor(presetId, it); bump()
                }
                TextSetting(tr("تعليمات أداء الصوت (Instructions، اختياري)", "Voice performance instructions (optional)"),
                    settings.ttsInstructions(presetId), announce, singleLine = false,
                    hint = tr("لنماذج زي gpt-4o-mini-tts: مثال «اقرأ كنشرات أخبار هادية وواضحة».", "For models like gpt-4o-mini-tts, e.g. read like a calm, clear news bulletin.")) {
                    settings.setTtsInstructions(presetId, it); bump()
                }
                OutlinedButton(onClick = { onPreviewVoice(null) },
                    Modifier.fillMaxWidth().height(56.dp)
                        .semantics { contentDescription = tr("اسمع معاينة الصوت الحالي", "Hear a preview of the current voice") }) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.width(6.dp)); Text(tr("اسمع معاينة", "Hear preview"))
                }
            }
            if (advanced && isSum) TextSetting(
                tr("ترويسات إضافية (Extra headers) — سطر لكل واحدة: الاسم: القيمة", "Extra headers — one per line: name: value"),
                settings.sumHeaders(presetId), announce, singleLine = false,
                hint = tr("للبوابات اللي محتاجة ترويسات خاصة. بتتحفظ على الجهاز بس.", "For gateways that need special headers. Stored only on the device.")) {
                settings.setSumHeaders(presetId, it); bump()
            }
        }
    }
    if (!isSum) {
        ChoiceRow(tr("سرعة التشغيل", "Playback speed"), listOf(
            "0.75" to "0.75x", "1.0" to "1x", "1.25" to "1.25x", "1.5" to "1.5x", "2.0" to "2x"),
            settings.speed.toString(), announce) { settings.speed = it.toFloat(); bump() }
    }
}

/** Escape hatches so a changed/future API works without an app update. */
@Composable
fun AdvancedProviderFields(settings: Settings, kind: String, presetId: String,
                           announce: (String) -> Unit, bump: () -> Unit) {
    val isSum = kind == "sum"
    SettingsSection(Icons.Filled.Build,
        if (isSum) tr("متقدم: إصلاح وتخصيص الملخّص", "Advanced: fix & customize summarizer") else tr("متقدم: إصلاح وتخصيص الصوت", "Advanced: fix & customize voice")) {
        Text(tr("لو الخدمة غيّرت عنوانها أو طريقة المصادقة، عدّل هنا بدل ما تستنى تحديث للتطبيق.", "If the provider changes its address or authentication, adjust here instead of waiting for an app update."),
            style = MaterialTheme.typography.bodyMedium)
        TextSetting(tr("مسار نقطة النهاية (Endpoint path)", "Endpoint path"),
            settings.advString(kind, presetId, "endpoint", ""), announce,
            hint = if (isSum) tr("فاضي = /chat/completions", "Empty = /chat/completions") else tr("فاضي = /audio/speech", "Empty = /audio/speech")) {
            settings.setAdvString(kind, presetId, "endpoint", it); bump()
        }
        TextSetting(tr("اسم ترويسة المصادقة (Auth header)", "Auth header name"),
            settings.advString(kind, presetId, "authHeader", "Authorization"), announce,
            hint = tr("فاضي = من غير مصادقة. مثال تاني: x-api-key", "Empty = no authentication. Another example: x-api-key")) {
            settings.setAdvString(kind, presetId, "authHeader", it); bump()
        }
        TextSetting(tr("بادئة المفتاح (Auth prefix)", "Auth prefix"),
            settings.advString(kind, presetId, "authPrefix", "Bearer "), announce,
            hint = tr("الافتراضي «Bearer » بمسافة. سيبها فاضية لو المفتاح بيتبعت زي ما هو.", "Default is Bearer followed by a space. Leave empty if the key is sent as-is.")) {
            settings.setAdvString(kind, presetId, "authPrefix", it); bump()
        }
        TextSetting(tr("حقول JSON إضافية بتندمج في الطلب (Extra body)", "Extra JSON fields merged into the request (extra body)"),
            settings.advString(kind, presetId, "extraBody", ""), announce,
            singleLine = false, hint = tr("مثال: {\"reasoning_effort\":\"low\"}", "Example: {\"reasoning_effort\":\"low\"}")) {
            settings.setAdvString(kind, presetId, "extraBody", it); bump()
        }
        if (isSum) {
            ChoiceRow(tr("حرارة الملخّص (Temperature)", "Summarizer temperature"), listOf(
                "0.0" to tr("0 ثابت", "0 steady"), "0.2" to "0.2", "0.4" to tr("0.4 افتراضي", "0.4 default"),
                "0.7" to "0.7", "1.0" to tr("1 مبدع", "1 creative")),
                settings.advFloat(kind, presetId, "temperature", 0.4f).toString(),
                announce) {
                settings.setAdvFloat(kind, presetId, "temperature", it.toFloat()); bump()
            }
            TextSetting(tr("أقصى توكنز للرد (0 = افتراضي الخدمة)", "Max reply tokens (0 = provider default)"),
                settings.advInt(kind, presetId, "maxTokens", 0).toString(), announce) {
                settings.setAdvInt(kind, presetId, "maxTokens", it.toIntOrNull() ?: 0); bump()
            }
        } else {
            ChoiceRow(tr("صيغة ملف الصوت", "Audio file format"), listOf(
                "mp3" to "MP3", "wav" to "WAV", "opus" to "Opus",
                "aac" to "AAC", "flac" to "FLAC"),
                settings.advString(kind, presetId, "format", "mp3"), announce) {
                settings.setAdvString(kind, presetId, "format", it); bump()
            }
        }
        ChoiceRow(tr("مهلة الانتظار (ثانية)", "Timeout (seconds)"), listOf(
            "30" to "30", "60" to "60", "90" to tr("90 افتراضي", "90 default"), "180" to "180", "300" to "300"),
            settings.advInt(kind, presetId, "timeout", 90).toString(), announce) {
            settings.setAdvInt(kind, presetId, "timeout", it.toInt()); bump()
        }
        ChoiceRow(tr("إعادة المحاولة عند الفشل المؤقت", "Retries on temporary failure"), listOf(
            "0" to tr("من غير", "None"), "1" to tr("مرة", "Once"), "2" to tr("مرتين", "Twice"), "3" to tr("3 مرات", "3 times")),
            settings.advInt(kind, presetId, "retry", 0).toString(), announce) {
            settings.setAdvInt(kind, presetId, "retry", it.toInt()); bump()
        }
    }
}

/** Named provider profiles + automatic fallback chain. */
@Composable
fun ProviderProfilesSection(settings: Settings, kind: String,
                            announce: (String) -> Unit, bump: () -> Unit) {
    val isSum = kind == "sum"
    val profiles = settings.providerProfiles(kind)
    val chain = settings.fallbackChain(kind)
    SettingsSection(Icons.Filled.Layers,
        if (isSum) tr("ملفات الملخّص والبدائل", "Summarizer profiles & fallbacks") else tr("ملفات الصوت والبدائل", "Voice profiles & fallbacks")) {
        Text(tr("احفظ إعدادات الخدمة الحالية كملف باسم، وبدّل بين ملفاتك بدوسة. ", "Save the current provider settings as a named profile and switch between profiles with one tap. ") +
            tr("ولو فعّلت البدائل، لو الخدمة الأساسية وقعت التطبيق هيجرّب اللي بعدها ويقولك.", "With fallbacks on, if the main provider fails the app tries the next one and tells you."),
            style = MaterialTheme.typography.bodyMedium)
        SwitchRow(tr("استخدم البدائل تلقائيًا عند الفشل", "Use fallbacks automatically on failure"), settings.fallbackEnabled, announce) {
            settings.fallbackEnabled = it; bump()
        }
        if (profiles.isEmpty()) Text(tr("لسه مفيش ملفات محفوظة.", "No saved profiles yet."),
            style = MaterialTheme.typography.bodyMedium)
        profiles.forEach { profile ->
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(profile.name, style = MaterialTheme.typography.titleMedium)
                Text("${profile.presetId} • ${profile.model}" +
                    if (profile.baseUrl.isNotBlank()) " • ${profile.baseUrl}" else "",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant)
                val inChain = profile.id in chain
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        applyProviderProfile(settings, kind, profile); bump()
                        announce(tr("فعّلت ملف ${profile.name}", "Activated profile ${profile.name}"))
                    }, Modifier.weight(1f).heightIn(min = 52.dp)
                        .semantics { contentDescription = tr("فعّل ملف ${profile.name}", "Activate profile ${profile.name}") }) {
                        Text(tr("فعّل", "Activate"))
                    }
                    OutlinedButton(onClick = {
                        val newChain = if (inChain) chain - profile.id else chain + profile.id
                        settings.setFallbackChain(kind, newChain); bump()
                        announce(if (inChain) tr("شيلنا ${profile.name} من البدائل", "Removed ${profile.name} from fallbacks")
                                 else tr("ضفنا ${profile.name} للبدائل في الترتيب ${newChain.size}", "Added ${profile.name} to fallbacks at position ${newChain.size}"))
                    }, Modifier.weight(1f).heightIn(min = 52.dp)
                        .semantics {
                            contentDescription = if (inChain)
                                tr("شيل ملف ${profile.name} من سلسلة البدائل", "Remove profile ${profile.name} from the fallback chain")
                            else tr("ضيف ملف ${profile.name} لسلسلة البدائل", "Add profile ${profile.name} to the fallback chain")
                            selected = inChain
                            stateDescription = if (inChain)
                                tr("في البدائل، ترتيبه ${chain.indexOf(profile.id) + 1}", "In fallbacks, position ${chain.indexOf(profile.id) + 1}")
                            else tr("مش في البدائل", "Not in fallbacks")
                        }) { Text(if (inChain) tr("في البدائل ✓", "In fallbacks ✓") else tr("ضيف للبدائل", "Add to fallbacks")) }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = {
                        val copy = profile.copy(
                            id = "p_${System.currentTimeMillis()}",
                            name = profile.name + tr(" (نسخة)", " (copy)"))
                        settings.setProviderProfiles(kind, profiles + copy)
                        val key = settings.providerKey("profile_${kind}_${profile.id}")
                        if (key.isNotBlank())
                            settings.setProviderKey("profile_${kind}_${copy.id}", key)
                        bump(); announce(tr("عملنا نسخة: ${copy.name}", "Made a copy: ${copy.name}"))
                    }, Modifier.weight(1f).heightIn(min = 52.dp)
                        .semantics { contentDescription = tr("اعمل نسخة من ملف ${profile.name}", "Make a copy of profile ${profile.name}") }) {
                        Text(tr("نسخة", "Copy"))
                    }
                    OutlinedButton(onClick = {
                        settings.setProviderProfiles(kind, profiles.filter { it.id != profile.id })
                        settings.setFallbackChain(kind, chain - profile.id)
                        settings.setProviderKey("profile_${kind}_${profile.id}", "")
                        bump(); announce(tr("مسحنا ملف ${profile.name}", "Deleted profile ${profile.name}"))
                    }, Modifier.weight(1f).heightIn(min = 52.dp)
                        .semantics { contentDescription = tr("امسح ملف ${profile.name}", "Delete profile ${profile.name}") }) {
                        Icon(Icons.Filled.Delete, contentDescription = null)
                        Spacer(Modifier.width(6.dp)); Text(tr("امسح", "Delete"))
                    }
                }
            }
        }
        var newName by remember { mutableStateOf("") }
        OutlinedTextField(newName, { newName = it },
            label = { Text(tr("اسم ملف جديد من الإعدادات الحالية", "New profile name from current settings")) },
            modifier = Modifier.fillMaxWidth(), singleLine = true)
        Button(onClick = {
            if (newName.isNotBlank()) {
                val profile = currentAsProfile(settings, kind, newName.trim())
                settings.setProviderProfiles(kind, profiles + profile)
                val key = if (isSum) settings.sumKey(profile.presetId)
                    else settings.providerKey("tts_${profile.presetId}")
                if (key.isNotBlank())
                    settings.setProviderKey("profile_${kind}_${profile.id}", key)
                newName = ""; bump()
                announce(tr("اتحفظ ملف ${profile.name}", "Saved profile ${profile.name}"))
            }
        }, enabled = newName.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Spacer(Modifier.width(6.dp)); Text(tr("احفظ الحالي كملف", "Save current as profile"))
        }
    }
}

fun currentAsProfile(settings: Settings, kind: String, name: String): ProviderProfile {
    val isSum = kind == "sum"
    val presetId = if (isSum) settings.summarizerProvider else settings.ttsProvider
    return ProviderProfile(
        id = "p_${System.currentTimeMillis()}", name = name, presetId = presetId,
        baseUrl = if (isSum) settings.sumBaseUrl(presetId) else settings.ttsBaseUrl(presetId),
        model = if (isSum) settings.sumModel(presetId) else settings.ttsModelFor(presetId),
        voice = if (isSum) "" else settings.ttsVoiceFor(presetId),
        headers = if (isSum) settings.sumHeaders(presetId) else "",
        instructions = if (isSum) "" else settings.ttsInstructions(presetId),
        endpointPath = settings.advString(kind, presetId, "endpoint", ""),
        authHeader = settings.advString(kind, presetId, "authHeader", "Authorization"),
        authPrefix = settings.advString(kind, presetId, "authPrefix", "Bearer "),
        extraBody = settings.advString(kind, presetId, "extraBody", ""),
        temperature = settings.advFloat(kind, presetId, "temperature", 0.4f).toDouble(),
        topP = settings.advFloat(kind, presetId, "topP", -1f).toDouble(),
        maxTokens = settings.advInt(kind, presetId, "maxTokens", 0),
        timeoutSec = settings.advInt(kind, presetId, "timeout", 90),
        retryCount = settings.advInt(kind, presetId, "retry", 0),
        ttsFormat = settings.advString(kind, presetId, "format", "mp3"))
}

fun applyProviderProfile(settings: Settings, kind: String, profile: ProviderProfile) {
    val isSum = kind == "sum"
    if (isSum) {
        settings.summarizerProvider = profile.presetId
        settings.setSumBaseUrl(profile.presetId, profile.baseUrl)
        settings.setSumModel(profile.presetId, profile.model)
        settings.setSumHeaders(profile.presetId, profile.headers)
    } else {
        settings.ttsProvider = profile.presetId
        settings.setTtsBaseUrl(profile.presetId, profile.baseUrl)
        settings.setTtsModelFor(profile.presetId, profile.model)
        settings.setTtsVoiceFor(profile.presetId, profile.voice)
        settings.setTtsInstructions(profile.presetId, profile.instructions)
    }
    val key = settings.providerKey("profile_${kind}_${profile.id}")
    if (key.isNotBlank()) {
        if (isSum) settings.setSumKey(profile.presetId, key)
        else settings.setTtsKey(profile.presetId, key)
    }
    settings.setAdvString(kind, profile.presetId, "endpoint", profile.endpointPath)
    settings.setAdvString(kind, profile.presetId, "authHeader", profile.authHeader)
    settings.setAdvString(kind, profile.presetId, "authPrefix", profile.authPrefix)
    settings.setAdvString(kind, profile.presetId, "extraBody", profile.extraBody)
    settings.setAdvFloat(kind, profile.presetId, "temperature", profile.temperature.toFloat())
    settings.setAdvFloat(kind, profile.presetId, "topP", profile.topP.toFloat())
    settings.setAdvInt(kind, profile.presetId, "maxTokens", profile.maxTokens)
    settings.setAdvInt(kind, profile.presetId, "timeout", profile.timeoutSec)
    settings.setAdvInt(kind, profile.presetId, "retry", profile.retryCount)
    settings.setAdvString(kind, profile.presetId, "format", profile.ttsFormat)
}

// ---------- Briefing & prompts ----------

@Composable
fun BriefingSettings(settings: Settings, announce: (String) -> Unit, bump: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SettingsSection(Icons.Filled.Article, tr("النشرة", "Briefing")) {
            ChoiceRow(tr("لغة ولهجة الملخص", "Summary language & dialect"), ScriptPrompts.outputLanguages,
                settings.dialect, announce) { settings.dialect = it; bump() }
            Text(tr("لغة الملخص مستقلة عن لغة الأخبار: تقدر تقرا أخبار إنجليزي وتسمع ملخصها بالعربي، والعكس.", "The summary language is independent of the news language: read English news and hear its summary in Arabic, and vice versa."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
            ChoiceRow(tr("عدد الأخبار", "Number of stories"), listOf("5" to "5", "10" to "10", "15" to "15", "20" to "20"),
                settings.storyCount.toString(), announce) {
                settings.storyCount = it.toInt(); bump()
            }
            ChoiceRow(tr("طول ملخص كل خبر", "Summary length per story"), listOf(
                "short" to tr("قصير", "Short"), "medium" to tr("متوسط", "Medium"), "long" to tr("مفصّل", "Detailed")),
                settings.summaryLength, announce) { settings.summaryLength = it; bump() }
            ChoiceRow(tr("ترتيب الأخبار في النشرة", "Story order in the briefing"), listOf(
                "newest" to tr("الأحدث الأول", "Newest first"), "priority" to tr("أولوية المصدر", "Source priority"),
                "category" to tr("حسب القسم", "By category")),
                settings.ordering, announce) { settings.ordering = it; bump() }
            TextSetting(tr("نبرة النشرة (Tone)", "Briefing tone"), settings.tone, announce) {
                settings.tone = it; bump()
            }
            SwitchRow(tr("اقرأ تفاصيل الخبر من صفحته (تلخيص أغنى)", "Read story details from its page (richer summary)"),
                settings.extractArticles, announce) {
                settings.extractArticles = it; bump()
            }
            SwitchRow(tr("شيل الأخبار المكررة", "Remove duplicate stories"), settings.dedupeEnabled, announce) {
                settings.dedupeEnabled = it; bump()
            }
            ChoiceRow(tr("حساسية إزالة التكرار", "Deduplication sensitivity"), listOf(
                "0.4" to tr("قوية", "Strong"), "0.55" to tr("متوسطة", "Medium"), "0.7" to tr("خفيفة", "Light")),
                settings.dedupeSensitivity.toString(), announce) {
                settings.dedupeSensitivity = it.toFloat(); bump()
            }
            ChoiceRow(tr("الاحتفاظ بسجل النشرات", "Keep briefing history"), listOf(
                "7" to tr("أسبوع", "1 week"), "14" to tr("أسبوعين", "2 weeks"), "30" to tr("شهر", "1 month"), "90" to tr("3 شهور", "3 months")),
                settings.retentionDays.toString(), announce) {
                settings.retentionDays = it.toInt(); bump()
            }
        }
        SettingsSection(Icons.Filled.AutoAwesome, tr("محرر النشرة الذكي", "Briefing AI editor")) {
            Text(tr("بنجيب أخبار أكتر بكتير من عدد النشرة، والمحرر الذكي يختار الأهم ليك ويرتّبه، وبعدين نلخّص المختار بس. لو المحرر فشل، بنختار تلقائيًا حسب الأحدث والمصادر واهتماماتك.",
                    "We fetch far more stories than the briefing needs, the AI editor chooses and ranks what matters most to you, then only the selected stories are summarized. If the editor fails, we choose automatically by recency, sources and your interests."),
                style = MaterialTheme.typography.bodyMedium)
            ChoiceRow(tr("حجم مجموعة الأخبار المرشحة", "Candidate pool size"), listOf(
                "2" to tr("ضعف عدد النشرة", "2x briefing size"),
                "3" to tr("3 أضعاف", "3x"), "5" to tr("5 أضعاف (الافتراضي)", "5x (default)"),
                "8" to tr("8 أضعاف", "8x"), "10" to tr("10 أضعاف", "10x")),
                settings.poolMultiplier.toString(), announce) {
                settings.poolMultiplier = it.toInt(); bump()
            }
            SwitchRow(tr("فلترة الحشو (كليك بيت ومشاهير وإعلانات)", "Junk filter (clickbait, celebrity, ads)"),
                settings.junkFilterEnabled, announce) {
                settings.junkFilterEnabled = it; bump()
            }
            TextSetting(tr("نص المحرر الذكي (فاضي = الافتراضي). المتغيرات: {region} {interests} {count} {categories} {follow} {block} {strictness} {candidates}",
                    "AI editor prompt (empty = default). Variables: {region} {interests} {count} {categories} {follow} {block} {strictness} {candidates}"),
                settings.promptEditor, announce, singleLine = false) {
                settings.promptEditor = it; bump()
            }
            OutlinedButton(onClick = {
                settings.promptEditor = ""; bump()
                announce(tr("رجعنا نص المحرر الذكي للافتراضي", "AI editor prompt reset to default"))
            }, Modifier.fillMaxWidth().height(52.dp)
                .semantics { contentDescription = tr("رجّع نص المحرر الذكي للافتراضي", "Reset AI editor prompt to default") }) {
                Text(tr("رجوع للافتراضي: نص المحرر", "Reset to default: editor prompt"))
            }
        }
        SettingsSection(Icons.Filled.EditNote, tr("نصوص قابلة للتعديل (Prompts)", "Editable prompts")) {
            Text(tr("عدّل نص التلخيص بنفسك لو النتيجة مش عاجباك. المتغيرات المتاحة: ", "Edit the summary prompt yourself if you do not like the result. Available variables: ") +
                PromptTemplates.variables +
                tr(". سيب النص فاضي عشان يرجع للافتراضي، أو دوس زر الرجوع للافتراضي.", ". Leave the text empty to return to the default, or tap the reset-to-default button."),
                style = MaterialTheme.typography.bodyMedium)
            TextSetting(tr("نص تلخيص النشرة (فاضي = الافتراضي)", "Briefing summary prompt (empty = default)"), settings.promptBriefing,
                announce, singleLine = false) { settings.promptBriefing = it; bump() }
            OutlinedButton(onClick = {
                settings.promptBriefing = ""; bump()
                announce(tr("رجعنا نص تلخيص النشرة للافتراضي", "Briefing prompt reset to default"))
            }, Modifier.fillMaxWidth().height(52.dp)
                .semantics { contentDescription = tr("رجّع نص تلخيص النشرة للافتراضي", "Reset briefing prompt to default") }) {
                Text(tr("رجوع للافتراضي: نص النشرة", "Reset to default: briefing prompt"))
            }
            TextSetting(tr("نص ملخص الخبر الواحد (فاضي = الافتراضي)", "Single-story summary prompt (empty = default)"), settings.promptOne,
                announce, singleLine = false) { settings.promptOne = it; bump() }
            OutlinedButton(onClick = {
                settings.promptOne = ""; bump()
                announce(tr("رجعنا نص ملخص الخبر الواحد للافتراضي", "Single-story prompt reset to default"))
            }, Modifier.fillMaxWidth().height(52.dp)
                .semantics { contentDescription = tr("رجّع نص ملخص الخبر الواحد للافتراضي", "Reset single-story prompt to default") }) {
                Text(tr("رجوع للافتراضي: نص الخبر الواحد", "Reset to default: single-story prompt"))
            }
            TextSetting(tr("تحية بداية النشرة (فاضي = الافتراضية)", "Briefing opening greeting (empty = default)"), settings.greetingText,
                announce) { settings.greetingText = it; bump() }
            TextSetting(tr("خاتمة النشرة (فاضي = الافتراضية)", "Briefing sign-off (empty = default)"), settings.signOffText,
                announce) { settings.signOffText = it; bump() }
        }
        SettingsSection(Icons.Filled.AudioFile, tr("الصوت والتخزين المؤقت", "Audio & cache")) {
            ChoiceRow(tr("تقسيم النص الطويل لأجزاء صوت", "Split long text into audio chunks"), listOf(
                "0" to tr("من غير تقسيم", "No splitting"), "600" to tr("600 حرف", "600 characters"), "1200" to tr("1200 حرف", "1200 characters"),
                "2400" to tr("2400 حرف", "2400 characters")),
                settings.chunkMaxChars.toString(), announce) {
                settings.chunkMaxChars = it.toInt(); bump()
            }
            ChoiceRow(tr("تجهيز الصوت مقدمًا (Preload)", "Preload audio ahead"), listOf(
                "0" to tr("من غير", "None"), "1" to tr("جزء", "1 chunk"), "2" to tr("جزأين", "2 chunks"), "3" to tr("3 أجزاء", "3 chunks"), "4" to tr("4 أجزاء", "4 chunks")),
                settings.preloadCount.toString(), announce) {
                settings.preloadCount = it.toInt(); bump()
            }
            ChoiceRow(tr("أزرار التقديم والرجوع في المشغّل", "Player skip forward/back buttons"), listOf(
                "10" to tr("10 ثواني", "10 seconds"), "15" to tr("15 ثانية", "15 seconds"), "30" to tr("30 ثانية", "30 seconds"), "60" to tr("دقيقة", "1 minute")),
                settings.skipSeconds.toString(), announce) {
                settings.skipSeconds = it.toInt(); bump()
            }
            ChoiceRow(tr("الاحتفاظ بملفات الصوت المؤقتة", "Keep temporary audio files"), listOf(
                "7" to tr("أسبوع", "1 week"), "30" to tr("شهر", "1 month"), "90" to tr("3 شهور", "3 months")),
                settings.cacheRetentionDays.toString(), announce) {
                settings.cacheRetentionDays = it.toInt(); bump()
            }
            ChoiceRow(tr("أقصى حجم لملفات الصوت المؤقتة", "Max temporary audio size"), listOf(
                "50" to tr("50 ميجا", "50 MB"), "200" to tr("200 ميجا", "200 MB"), "500" to tr("500 ميجا", "500 MB"), "0" to tr("من غير حد", "No limit")),
                settings.cacheMaxMb.toString(), announce) {
                settings.cacheMaxMb = it.toInt(); bump()
            }
        }
    }
}

// ---------- Briefing profiles ----------

@Composable
fun ProfilesSettings(settings: Settings, announce: (String) -> Unit, bump: () -> Unit) {
    SettingsSection(Icons.Filled.Person, tr("الملفات الشخصية (Profiles)", "Profiles")) {
        Profiles.all(settings).forEach { p ->
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                Row(Modifier.weight(1f).heightIn(min = 56.dp)
                        .selectable(selected = settings.activeProfile == p.id,
                            role = Role.RadioButton) {
                            Profiles.apply(settings, p); bump()
                            announce(tr("فعّلت ملف ${p.name}: ${p.storyCount} خبر، ", "Activated profile ${p.displayName}: ${p.storyCount} stories, ") +
                                tr("${p.sources.size} مصدر", "${p.sources.size} sources") +
                                if (p.regionId.isNotBlank())
                                    tr("، دولة ${Regions.byId(p.regionId).displayName}", ", region ${Regions.byId(p.regionId).displayName}") else "")
                        }
                        .semantics(mergeDescendants = true) {
                            contentDescription = tr("ملف ${p.name}، ${p.storyCount} خبر، ", "Profile ${p.displayName}, ${p.storyCount} stories, ") +
                                tr("${p.sources.size} مصدر", "${p.sources.size} sources")
                            selected = settings.activeProfile == p.id
                            stateDescription = if (settings.activeProfile == p.id)
                                tr("الملف الحالي", "Current profile") else tr("مش مفعّل", "Not active")
                        },
                    verticalAlignment = Alignment.CenterVertically) {
                    RadioButton(selected = settings.activeProfile == p.id,
                        onClick = null, modifier = Modifier.clearAndSetSemantics { })
                    Column(Modifier.weight(1f)) {
                        Text(p.displayName, style = MaterialTheme.typography.titleMedium)
                        Text(tr("${p.storyCount} خبر • ${p.sources.size} مصدر", "${p.storyCount} stories • ${p.sources.size} sources") +
                            if (p.regionId.isNotBlank())
                                " • ${Regions.byId(p.regionId).displayName}" else "",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                }
                if (p.custom) IconButton(onClick = {
                    Profiles.deleteCustom(settings, p.id); bump()
                    announce(tr("مسحنا ملف ${p.name}", "Deleted profile ${p.displayName}"))
                }, Modifier.size(52.dp)
                    .semantics { contentDescription = tr("امسح ملف ${p.name}", "Delete profile ${p.displayName}") }) {
                    Icon(Icons.Filled.Delete, contentDescription = null)
                }
            }
        }
        var newName by remember { mutableStateOf("") }
        OutlinedTextField(newName, { newName = it },
            label = { Text(tr("اسم ملف جديد من إعداداتي الحالية", "New profile name from my current settings")) },
            modifier = Modifier.fillMaxWidth(), singleLine = true)
        Button(onClick = {
            if (newName.isNotBlank()) {
                val n = newName.trim()
                Profiles.saveCustom(settings, n); newName = ""; bump()
                announce(tr("اتحفظ ملف $n وبقى هو الملف الحالي", "Saved profile $n; it is now the current profile"))
            }
        }, enabled = newName.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(52.dp)) {
            Icon(Icons.Filled.Add, contentDescription = null)
            Spacer(Modifier.width(6.dp)); Text(tr("احفظ الإعدادات الحالية كملف", "Save current settings as a profile"))
        }
        Text(tr("إعدادات جاهزة حسب الاستخدام:", "Ready-made setups by use:"), style = MaterialTheme.typography.titleMedium,
            modifier = Modifier.semantics { heading() })
        OutlinedButton(onClick = {
            settings.verboseSource = true; settings.verboseTime = true
            settings.verbosePosition = true; settings.hapticsEnabled = true
            settings.completionStyle = "full"; bump()
            announce(tr("فعّلت إعداد قارئ الشاشة: وصف كامل واهتزاز وتأكيد صوتي", "Screen-reader setup on: full detail, haptics and spoken confirmation"))
        }, Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .semantics { contentDescription = tr("فعّل إعداد قارئ الشاشة: وصف كامل لكل خبر وتأكيد صوتي واهتزاز", "Turn on screen-reader setup: full detail for every story, spoken confirmation and haptics") }) {
            Text(tr("♿ قارئ شاشة: وصف كامل", "♿ Screen reader: full detail"))
        }
        OutlinedButton(onClick = {
            settings.fontScale = 1.3f; settings.boldText = true
            settings.largeTargets = true; settings.uiMode = "simple"; bump()
            announce(tr("فعّلت إعداد كبار السن: خط كبير وعريض وأزرار كبيرة ووضع بسيط", "Senior setup on: large bold font, big buttons and simple mode"))
        }, Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .semantics { contentDescription = tr("فعّل إعداد كبار السن: خط كبير وعريض وأزرار كبيرة ووضع بسيط", "Turn on senior setup: large bold font, big buttons and simple mode") }) {
            Text(tr("👴 كبار السن: خط وأزرار كبيرة", "👴 Seniors: large font & buttons"))
        }
        OutlinedButton(onClick = {
            settings.uiMode = "advanced"; bump()
            announce(tr("فعّلت الوضع المتقدم: كل الإعدادات ظاهرة", "Advanced mode on: all settings visible"))
        }, Modifier.fillMaxWidth().heightIn(min = 56.dp)
            .semantics { contentDescription = tr("فعّل إعداد المستخدم المتقدم: إظهار كل الإعدادات", "Turn on advanced-user setup: show all settings") }) {
            Text(tr("🛠 مستخدم متقدم: كل حاجة", "🛠 Advanced user: everything"))
        }
    }
}

// ---------- Appearance & accessibility ----------

@Composable
fun AppearanceSettings(settings: Settings, onThemeChange: (String) -> Unit,
                       announce: (String) -> Unit, bump: () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SettingsSection(Icons.Filled.Palette, tr("المظهر", "Appearance")) {
            ChoiceRow(tr("المظهر", "Theme"), listOf(
                "system" to tr("حسب النظام", "System"),
                "light" to tr("فاتح", "Light"), "dark" to tr("غامق", "Dark")),
                settings.themeMode, announce) {
                settings.themeMode = it; onThemeChange(it); bump()
            }
            SwitchRow(tr("ألوان الجهاز (Material You)", "Dynamic color (Material You)"),
                settings.dynamicColor, announce) {
                settings.dynamicColor = it; bump()
            }
            ChoiceRow(tr("لون التمييز (لو ألوان الجهاز مقفولة)", "Accent color"), listOf(
                "teal" to tr("أخضر مزرق", "Teal"), "blue" to tr("أزرق", "Blue"),
                "purple" to tr("بنفسجي", "Purple"), "green" to tr("أخضر", "Green"),
                "amber" to tr("كهرماني", "Amber")),
                settings.accent, announce) { settings.accent = it; bump() }
            SwitchRow(tr("تباين عالي (لضعاف البصر)", "High contrast"),
                settings.highContrast, announce) {
                settings.highContrast = it; bump()
            }
            SwitchRow(tr("خط عريض", "Bold text"), settings.boldText, announce) {
                settings.boldText = it; bump()
            }
            ChoiceRow(tr("حجم الخط داخل التطبيق", "In-app font size"), listOf(
                "0.9" to tr("أصغر", "Smaller"), "1.0" to tr("عادي", "Normal"),
                "1.15" to tr("كبير", "Large"), "1.3" to tr("كبير جدًا", "Extra large"),
                "1.5" to tr("الأكبر", "Largest")),
                settings.fontScale.toString(), announce) {
                settings.fontScale = it.toFloat(); bump()
            }
            Text(tr("حجم خط النظام في موبايلك بيتحترم دايمًا، وده بيكبّر فوقه لو حبيت.", "Your phone system font size is always respected; this enlarges on top of it if you wish."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        SettingsSection(Icons.Filled.Accessibility, tr("إمكانية الوصول", "Accessibility")) {
            SwitchRow(tr("أزرار أكبر", "Larger buttons"), settings.largeTargets, announce) {
                settings.largeTargets = it; bump()
            }
            SwitchRow(tr("تقليل الحركة", "Reduce motion"), settings.reducedMotion, announce) {
                settings.reducedMotion = it; bump()
            }
            SwitchRow(tr("الاهتزاز عند اكتمال التجهيز", "Haptics on completion"),
                settings.hapticsEnabled, announce) {
                settings.hapticsEnabled = it; bump()
            }
            Text(tr("وصف قارئ الشاشة للأخبار:", "Screen-reader detail for stories:"),
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.semantics { heading() })
            SwitchRow(tr("قول مصدر الخبر", "Announce story source"),
                settings.verboseSource, announce) { settings.verboseSource = it; bump() }
            SwitchRow(tr("قول وقت الخبر", "Announce story time"),
                settings.verboseTime, announce) { settings.verboseTime = it; bump() }
            SwitchRow(tr("قول ترتيب الخبر (خبر 3 من 20)", "Announce story position"),
                settings.verbosePosition, announce) { settings.verbosePosition = it; bump() }
            ChoiceRow(tr("تأكيد اكتمال التجهيز", "Completion signal"), listOf(
                "full" to tr("صوت واهتزاز", "Spoken + haptic"),
                "short" to tr("مختصر", "Short"),
                "visual" to tr("نص واهتزاز بس", "Text + haptic only")),
                settings.completionStyle, announce) {
                settings.completionStyle = it; bump()
            }
            Text(tr("نص كل نشرة وكل خبر موجود دايمًا تحت الصوت، فاللي مش سامع يقدر يقرا كل حاجة. ", "The text of every briefing and story is always under the audio, so anyone who cannot hear can read everything. ") +
                tr("ومفيش أي حركة إجبارية: كل سحب أو تمرير له زر بديل.", "There is no required gesture: every swipe or scroll has a button alternative."),
                style = MaterialTheme.typography.bodyMedium)
        }
    }
}

// ---------- Schedule ----------

@Composable
fun ScheduleSettings(settings: Settings, announce: (String) -> Unit, bump: () -> Unit) {
    val ctx = LocalContext.current
    fun reschedule() { Scheduler.schedule(ctx, settings) }
    SettingsSection(Icons.Filled.Notifications, tr("التنبيه اليومي", "Daily schedule")) {
        SwitchRow(tr("تنبيه يومي بالنشرة", "Daily briefing notification"),
            settings.dailyEnabled, announce) {
            settings.dailyEnabled = it; reschedule(); bump()
        }
        ChoiceRow(tr("الساعة", "Hour"),
            (5..12).map { it.toString() to tr("$it صباحًا", if (it == 12) "12 noon" else "$it AM") } +
                listOf("18" to tr("6 مساءً", "6 PM"), "21" to tr("9 مساءً", "9 PM")),
            settings.notifyHour.toString(), announce) {
            settings.notifyHour = it.toInt(); reschedule(); bump()
        }
        ChoiceRow(tr("الدقيقة", "Minute"),
            listOf("0" to ":00", "15" to ":15", "30" to ":30", "45" to ":45"),
            settings.notifyMinute.toString(), announce) {
            settings.notifyMinute = it.toInt(); reschedule(); bump()
        }
        SwitchRow(tr("ميعاد تاني في نفس اليوم", "Second daily time"),
            settings.daily2Enabled, announce) {
            settings.daily2Enabled = it; reschedule(); bump()
        }
        if (settings.daily2Enabled) {
            ChoiceRow(tr("ساعة الميعاد التاني", "Second time hour"),
                (5..12).map { it.toString() to tr("$it صباحًا", if (it == 12) "12 noon" else "$it AM") } +
                    listOf("15" to tr("3 عصرًا", "3 PM"), "18" to tr("6 مساءً", "6 PM"), "21" to tr("9 مساءً", "9 PM")),
                settings.notify2Hour.toString(), announce) {
                settings.notify2Hour = it.toInt(); reschedule(); bump()
            }
            ChoiceRow(tr("دقيقة الميعاد التاني", "Second time minute"),
                listOf("0" to ":00", "15" to ":15", "30" to ":30", "45" to ":45"),
                settings.notify2Minute.toString(), announce) {
                settings.notify2Minute = it.toInt(); reschedule(); bump()
            }
        }
        MultiChoiceRow(tr("أيام التنبيه (الكل مقفول = كل يوم)", "Notification days"),
            listOf("7" to tr("السبت", "Saturday"), "1" to tr("الأحد", "Sunday"), "2" to tr("الاثنين", "Monday"), "3" to tr("الثلاثاء", "Tuesday"),
                "4" to tr("الأربعاء", "Wednesday"), "5" to tr("الخميس", "Thursday"), "6" to tr("الجمعة", "Friday")),
            settings.scheduleDays.map { it.toString() }.toSet(), announce) { id, on ->
            val cur = settings.scheduleDays.toMutableList()
            val day = id.toInt()
            if (on && day !in cur) cur.add(day)
            if (!on) cur.remove(day)
            settings.scheduleDays = cur; reschedule(); bump()
        }
        Text(tr("التنبيه فيه أزرار: اسمع، بعد ساعة، تخطي النهارده. وبييجي حوالين الميعاد ", "The notification has buttons: listen, in one hour, skip today. It arrives around the set time ") +
            tr("(أندرويد مبيضمنش الدقيقة بالظبط). لو اتأخر على شاومي/سامسونج، اسمح للتطبيق ", "(Android does not guarantee the exact minute). If it is late on Xiaomi/Samsung, allow the app ") +
            tr("بالنشاط في الخلفية من إعدادات البطارية.", "background activity in battery settings."),
            style = MaterialTheme.typography.bodyMedium)
    }
}

// ---------- Backup / OPML / reset ----------

@Composable
fun BackupSettings(settings: Settings, announce: (String) -> Unit, bump: () -> Unit) {
    val ctx = LocalContext.current
    var includeKeys by remember { mutableStateOf(false) }
    var confirmReset by remember { mutableStateOf(false) }
    fun shareText(title: String, text: String) {
        val share = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, title)
            putExtra(Intent.EXTRA_TEXT, text)
        }
        ctx.startActivity(Intent.createChooser(share, title))
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) {
            try {
                val text = ctx.contentResolver.openInputStream(uri)
                    ?.bufferedReader()?.readText() ?: ""
                val applied = settings.importJson(text)
                if (applied >= 0) { bump(); announce(tr("استوردنا $applied إعداد من الملف", "Imported $applied settings from the file")) }
                else {
                    val feeds = Opml.parse(text)
                    if (feeds.isNotEmpty()) {
                        val existing = settings.customFeeds.map { it.url }.toSet()
                        val added = feeds.filter { it.url !in existing }
                        settings.customFeeds = settings.customFeeds + added
                        bump(); announce(tr("استوردنا ${added.size} مصدر من ملف OPML", "Imported ${added.size} sources from the OPML file"))
                    } else announce(tr("الملف ده مش ملف إعدادات ولا OPML معروف", "This file is neither a settings file nor recognized OPML"))
                }
            } catch (e: Exception) {
                announce(tr("معرفناش نقرا الملف: ${e.message}", "Could not read the file: ${e.message}"))
            }
        }
    }
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SettingsSection(Icons.Filled.Backup, tr("تصدير واستيراد الإعدادات", "Export & import settings")) {
            Text(tr("صدّر إعداداتك كملف JSON وابعته لنفسك أو لجهاز تاني. ", "Export your settings as a JSON file and send it to yourself or another device. ") +
                tr("مفاتيح API مش بتتصدّر إلا لو فعّلت الاختيار اللي تحت بنفسك.", "API keys are not exported unless you turn on the option below yourself."),
                style = MaterialTheme.typography.bodyMedium)
            SwitchRow(tr("⚠ ضمّن مفاتيح API في التصدير", "⚠ Include API keys in the export"), includeKeys, announce) {
                includeKeys = it
            }
            if (includeKeys) Text(tr("تحذير: الملف هيحتوي مفاتيحك بنص صريح. ", "Warning: the file will contain your keys in plain text. ") +
                tr("متشاركهوش مع أي حد، وامسحه بعد ما تخلص.", "Do not share it with anyone, and delete it when you are done."),
                color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodyMedium)
            Button(onClick = {
                shareText(tr("إعدادات صوت الأخبار", "Sawt Al-Akhbar settings"), settings.exportJson(includeKeys))
                announce(tr("جهزنا ملف الإعدادات للمشاركة", "Settings file ready to share") +
                    if (includeKeys) tr(" ومعاه المفاتيح", " including the keys") else tr(" من غير مفاتيح", " without keys"))
            }, Modifier.fillMaxWidth().height(56.dp)
                .semantics { contentDescription = tr("صدّر الإعدادات وشاركها", "Export and share settings") }) {
                Icon(Icons.Filled.Share, contentDescription = null)
                Spacer(Modifier.width(6.dp)); Text(tr("صدّر الإعدادات", "Export settings"))
            }
            var paste by remember { mutableStateOf("") }
            OutlinedTextField(paste, { paste = it },
                label = { Text(tr("الصق إعدادات JSON أو OPML هنا للاستيراد", "Paste JSON settings or OPML here to import")) },
                modifier = Modifier.fillMaxWidth(), minLines = 3)
            Button(onClick = {
                val applied = settings.importJson(paste)
                if (applied >= 0) {
                    paste = ""; bump(); announce(tr("استوردنا $applied إعداد", "Imported $applied settings"))
                } else {
                    val feeds = Opml.parse(paste)
                    if (feeds.isNotEmpty()) {
                        val existing = settings.customFeeds.map { it.url }.toSet()
                        val added = feeds.filter { it.url !in existing }
                        settings.customFeeds = settings.customFeeds + added
                        paste = ""; bump()
                        announce(tr("استوردنا ${added.size} مصدر من OPML", "Imported ${added.size} sources from OPML"))
                    } else announce(tr("النص الملصوق مش إعدادات ولا OPML معروف", "The pasted text is neither settings nor recognized OPML"))
                }
            }, enabled = paste.isNotBlank(),
                modifier = Modifier.fillMaxWidth().height(52.dp)) {
                Text(tr("استورد من النص الملصوق", "Import from pasted text"))
            }
            OutlinedButton(onClick = {
                importLauncher.launch(arrayOf("application/json", "text/*", "*/*"))
            }, Modifier.fillMaxWidth().height(56.dp)
                .semantics { contentDescription = tr("استورد الإعدادات أو المصادر من ملف", "Import settings or sources from a file") }) {
                Icon(Icons.Filled.FolderOpen, contentDescription = null)
                Spacer(Modifier.width(6.dp)); Text(tr("استورد من ملف", "Import from file"))
            }
        }
        SettingsSection(Icons.Filled.RssFeed, tr("مصادري كملف OPML", "My sources as an OPML file")) {
            Text(tr("OPML هو الصيغة القياسية لقوائم مصادر RSS، بيشتغل مع قارئات أخبار تانية.", "OPML is the standard format for RSS source lists and works with other news readers."),
                style = MaterialTheme.typography.bodyMedium)
            Button(onClick = {
                shareText(tr("مصادر صوت الأخبار OPML", "Sawt Al-Akhbar sources OPML"), Opml.build(settings.customFeeds))
                announce(tr("جهزنا ملف OPML فيه ${settings.customFeeds.size} مصدر للمشاركة", "OPML file with ${settings.customFeeds.size} sources ready to share"))
            }, Modifier.fillMaxWidth().height(56.dp)
                .semantics { contentDescription = tr("صدّر مصادري الخاصة كملف OPML", "Export my custom sources as an OPML file") }) {
                Icon(Icons.Filled.Share, contentDescription = null)
                Spacer(Modifier.width(6.dp)); Text(tr("صدّر المصادر OPML", "Export sources (OPML)"))
            }
        }
        SettingsSection(Icons.Filled.RestartAlt, tr("إعادة الضبط", "Reset")) {
            Text(tr("بيرجع كل الإعدادات للافتراضي ويمسح كل مفاتيح API المحفوظة. ", "Restores all settings to defaults and deletes all saved API keys. ") +
                tr("سجل النشرات بيبقى زي ما هو.", "Briefing history stays as it is."),
                style = MaterialTheme.typography.bodyMedium)
            if (!confirmReset) {
                OutlinedButton(onClick = { confirmReset = true },
                    Modifier.fillMaxWidth().height(56.dp)
                        .semantics { contentDescription = tr("إعادة ضبط كل الإعدادات والمفاتيح", "Reset all settings and keys") }) {
                    Icon(Icons.Filled.RestartAlt, contentDescription = null)
                    Spacer(Modifier.width(6.dp)); Text(tr("إعادة ضبط كل حاجة", "Reset everything"))
                }
            } else {
                Text(tr("متأكد؟ المفاتيح والإعدادات هتتمسح ومش هترجع.", "Are you sure? Keys and settings will be deleted and cannot be recovered."),
                    color = MaterialTheme.colorScheme.error,
                    style = MaterialTheme.typography.titleMedium)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Button(onClick = {
                        settings.resetAll(); confirmReset = false; bump()
                        announce(tr("رجعنا كل الإعدادات للافتراضي ومسحنا المفاتيح", "All settings reset to defaults and keys deleted"))
                    }, Modifier.weight(1f).height(56.dp)
                        .semantics { contentDescription = tr("أيوه، إعادة ضبط نهائية", "Yes, final reset") }) {
                        Text(tr("أيوه، امسح", "Yes, delete"))
                    }
                    OutlinedButton(onClick = { confirmReset = false },
                        Modifier.weight(1f).height(56.dp)) { Text(tr("لأ، إلغاء", "No, cancel")) }
                }
            }
        }
    }
}

// ---------- Usage ----------

@Composable
fun UsageSettings(settings: Settings) {
    SettingsSection(Icons.Filled.Payments, tr("الاستخدام والتكلفة التقديرية", "Usage & estimated cost")) {
        Text(tr("خدمة التلخيص الحالية: ${Summarizers.displayName(settings)} (${Summarizers.modelAr(settings)})", "Current summarizer: ${Summarizers.displayName(settings)} (${Summarizers.modelAr(settings)})"))
        Text(tr("خدمة الصوت الحالية: ${TtsProviders.displayName(settings)}", "Current voice provider: ${TtsProviders.displayName(settings)}"))
        Text(tr("نشرات اتعملت: ${settings.usageBriefings}", "Briefings made: ${settings.usageBriefings}"))
        Text(tr("توكنز تلخيص (تقديري): دخل ${settings.usageInputTokens} • خرج ${settings.usageOutputTokens}", "Summary tokens (estimated): in ${settings.usageInputTokens} • out ${settings.usageOutputTokens}"))
        Text(tr("صوت اتولّد (تقديري): حوالي ${settings.usageAudioSeconds / 60} دقيقة", "Audio generated (estimated): about ${settings.usageAudioSeconds / 60} minutes"))
        if (settings.lastUsageNote.isNotBlank()) Text(settings.lastUsageNote)
        Text(tr("التقدير بالدولار بيظهر لخدمة Gemini بس لأن أسعارها معروفة لينا؛ ", "A dollar estimate is shown for Gemini only, because its prices are known to us; ") +
            tr("باقي الخدمات بنوريك التوكنز والدقائق من غير ما نخترع سعر. ", "for other providers we show tokens and minutes without inventing a price. ") +
            tr("الفوترة الفعلية دايمًا على حسابك عند الخدمة نفسها.", "Actual billing is always on your account with the provider itself."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

// ---------- Diagnostics ----------

@Composable
fun DiagnosticsSettings(settings: Settings, announce: (String) -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<String>>(emptyList()) }
    var logRefresh by remember { mutableIntStateOf(0) }
    @Suppress("UNUSED_EXPRESSION") logRefresh
    Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
        SettingsSection(Icons.Filled.HealthAndSafety, tr("فحص شامل", "Full check")) {
            Text(tr("صوت الأخبار 2.0.2 • الدولة: ${Regions.byId(settings.regionId).displayName} • ", "Sawt Al-Akhbar 2.0.1 • Region: ${Regions.byId(settings.regionId).displayName} • ") +
                tr("الملخّص: ${Summarizers.displayName(settings)} • الصوت: ${TtsProviders.displayName(settings)}", "Summarizer: ${Summarizers.displayName(settings)} • Voice: ${TtsProviders.displayName(settings)}"),
                style = MaterialTheme.typography.bodyMedium)
            Button(onClick = {
                if (busy) return@Button
                busy = true; results = emptyList()
                announce(tr("بنفحص كل المصادر المفعّلة والخدمتين…", "Checking all enabled sources and both providers…"))
                scope.launch {
                    val out = mutableListOf<String>()
                    val feeds = NewsFeeds.enabledFeeds(settings)
                    if (feeds.isEmpty()) out.add(tr("⚠ مفيش مصادر مفعّلة أصلًا.", "⚠ No sources are enabled at all."))
                    for (src in feeds) {
                        val line = withContext(Dispatchers.IO) {
                            try {
                                val parsed = FeedParser.parse(
                                    Net.getText(src.url), src.displayName, src.displayCategory)
                                val newest = parsed.maxOfOrNull { it.publishedAt } ?: 0
                                settings.setSourceHealth(src.id,
                                    "ok|${System.currentTimeMillis()}|$newest|${parsed.size}")
                                tr("✓ ${src.displayName}: ${parsed.size} خبر", "✓ ${src.displayName}: ${parsed.size} stories") +
                                    if (newest > 0) tr("، أحدثهم ${fmtTime(newest)}", ", newest ${fmtTime(newest)}") else ""
                            } catch (e: Exception) {
                                settings.setSourceHealth(src.id,
                                    "fail|${System.currentTimeMillis()}|0|${e.message}")
                                ErrorLog.log(ctx, "Diagnostics feed ${src.displayName}: ${e.message}")
                                tr("⚠ ${src.displayName}: فشل — ${e.message}", "⚠ ${src.displayName}: failed — ${e.message}")
                            }
                        }
                        out.add(line); results = out.toList()
                    }
                    val sumLine = try {
                        tr("✓ الملخّص: ", "✓ Summarizer: ") + withContext(Dispatchers.IO) {
                            Summarizers.testConnection(settings)
                        }
                    } catch (e: Exception) {
                        ErrorLog.log(ctx, "Diagnostics summarizer: ${e.message}")
                        tr("⚠ الملخّص (${Summarizers.displayName(settings)}): ${e.message}", "⚠ Summarizer (${Summarizers.displayName(settings)}): ${e.message}")
                    }
                    out.add(sumLine); results = out.toList()
                    val ttsCfg = TtsProviders.config(settings)
                    val ttsLine = when {
                        !ttsCfg.ready("tts") ->
                            tr("⚠ الصوت (${ttsCfg.displayName}): ${ttsCfg.missingAr("tts")}.", "⚠ Voice (${ttsCfg.displayName}): ${ttsCfg.missingAr("tts")}.")
                        ttsCfg.presetId == "android" -> try {
                            tr("✓ الصوت (${ttsCfg.displayName}): ", "✓ Voice (${ttsCfg.displayName}): ") +
                                AndroidTts.testVoice(ctx, settings.dialect,
                                    Regions.byId(settings.regionId),
                                    ttsCfg.voice, settings.speed)
                        } catch (e: Exception) {
                            ErrorLog.log(ctx, "Diagnostics device voice: ${e.message}")
                            tr("⚠ الصوت (${ttsCfg.displayName}): ${e.message}", "⚠ Voice (${ttsCfg.displayName}): ${e.message}")
                        }
                        else -> tr("✓ الصوت (${ttsCfg.displayName}): الإعدادات كاملة. جرّب «اسمع معاينة» من صفحة الصوت للتأكيد السمعي.", "✓ Voice (${ttsCfg.displayName}): settings complete. Try Hear preview on the Voice page for audible confirmation.")
                    }
                    out.add(ttsLine)
                    results = out.toList()
                    busy = false
                    val okCount = out.count { it.startsWith("✓") }
                    announce(tr("خلص الفحص: $okCount من ${out.size} حاجة شغالة. التفاصيل تحت.", "Check finished: $okCount of ${out.size} things working. Details below."))
                }
            }, enabled = !busy, modifier = Modifier.fillMaxWidth().height(60.dp)
                .semantics { contentDescription = tr("افحص كل المصادر المفعّلة وخدمتي التلخيص والصوت", "Check all enabled sources and the summarizer and voice providers") }) {
                Icon(Icons.Filled.HealthAndSafety, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(if (busy) tr("بنفحص…", "Checking…") else tr("افحص كل حاجة", "Check everything"), style = MaterialTheme.typography.titleLarge)
            }
            results.forEach { line ->
                Text(line, style = MaterialTheme.typography.bodyMedium,
                    color = if (line.startsWith("✓")) MaterialTheme.colorScheme.onSurface
                    else MaterialTheme.colorScheme.error)
            }
            Text(tr("لو مصدر وقع: اقفله من صفحة الأخبار أو بدّله بمصدر مخصص. ", "If a source is down: turn it off on the News page or replace it with a custom source. ") +
                tr("لو خدمة وقعت: راجع المفتاح واسم النموذج، أو فعّل بديل من ملفات الخدمة، ", "If a provider is down: check the key and model name, enable a fallback from provider profiles, ") +
                tr("أو صوت الجهاز من غير مفتاح.", "or use the device voice with no key."),
                style = MaterialTheme.typography.bodyMedium)
        }
        SettingsSection(Icons.Filled.RecordVoiceOver, tr("اختبار صوت الجهاز", "Device voice test")) {
            var testResult by remember { mutableStateOf("") }
            Text(tr("بيجهّز جملة قصيرة بصوت الجهاز فعلًا، بنفس طريقة النشرة، ويقولك النتيجة وسبب أي فشل.",
                    "Prepares a short sentence with the device voice for real, the same way the briefing does, and reports the result and the reason for any failure."),
                style = MaterialTheme.typography.bodyMedium)
            OutlinedButton(onClick = {
                announce(tr("بنختبر صوت الجهاز…", "Testing the device voice…"))
                scope.launch {
                    testResult = try {
                        AndroidTts.testVoice(ctx, settings.dialect,
                            Regions.byId(settings.regionId),
                            settings.ttsVoiceFor("android"), settings.speed)
                    } catch (e: Exception) {
                        ErrorLog.log(ctx, "Device voice test: ${e.message}")
                        e.message ?: tr("فشل الاختبار", "The test failed")
                    }
                    announce(testResult)
                }
            }, Modifier.fillMaxWidth().height(56.dp)
                .semantics { contentDescription = tr("اختبر صوت الجهاز دلوقتي", "Test the device voice now") }) {
                Icon(Icons.Filled.PlayArrow, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(tr("اختبر صوت الجهاز", "Test device voice"))
            }
            if (testResult.isNotBlank()) Text(testResult,
                style = MaterialTheme.typography.bodyMedium)
        }
        SettingsSection(Icons.Filled.BugReport, tr("سجل الأخطاء الأخير", "Recent error log")) {
            val entries = ErrorLog.read(ctx).takeLast(50).reversed()
            if (entries.isEmpty()) Text(tr("مفيش أخطاء مسجلة. 🎉", "No errors recorded. 🎉"),
                style = MaterialTheme.typography.bodyMedium)
            entries.forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = {
                    val share = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"
                        putExtra(Intent.EXTRA_SUBJECT, tr("سجل أخطاء صوت الأخبار", "Sawt Al-Akhbar error log"))
                        putExtra(Intent.EXTRA_TEXT, ErrorLog.read(ctx).joinToString("\n"))
                    }
                    ctx.startActivity(Intent.createChooser(share, tr("شارك سجل الأخطاء", "Share error log")))
                }, Modifier.weight(1f).heightIn(min = 52.dp)
                    .semantics { contentDescription = tr("شارك سجل الأخطاء (من غير مفاتيح)", "Share the error log (no keys)") }) {
                    Text(tr("شارك السجل", "Share log"))
                }
                OutlinedButton(onClick = {
                    ErrorLog.clear(ctx); logRefresh++
                    announce(tr("مسحنا سجل الأخطاء", "Error log cleared"))
                }, Modifier.weight(1f).heightIn(min = 52.dp)
                    .semantics { contentDescription = tr("امسح سجل الأخطاء", "Clear the error log") }) {
                    Text(tr("امسح السجل", "Clear log"))
                }
            }
            Text(tr("السجل عمره ما بيحتوي مفاتيح API — بتتشال تلقائيًا قبل الحفظ.", "The log never contains API keys — they are stripped automatically before saving."),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
    }
}

// ---------- Updates (kept from v1.1.0: the app updates itself) ----------

/**
 * The self-update screen. The app reads `latest.json` from its own latest
 * GitHub Release, checks the APK's SHA-256, then hands it to the system
 * installer. Every status line is also spoken, and the progress dialog holds
 * plain readable text so a screen-reader user can browse it.
 */
@Composable
private fun UpdatesSettings(settings: Settings, announce: (String) -> Unit, bump: () -> Unit) {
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
        checking = true
        status = tr("بدور على تحديث…", "Checking for an update…")
        scope.launch {
            val info = withContext(Dispatchers.IO) { Updater.checkForUpdate(ctx) }
            settings.lastUpdateCheck = System.currentTimeMillis()
            found = info
            status = if (info == null) tr("إنت على آخر إصدار.", "You are on the latest version.")
                     else tr("فيه إصدار جديد: ${info.versionName}",
                             "A new version is available: ${info.versionName}")
            checking = false
            announce(status)
        }
    }

    fun downloadAndInstall(info: UpdateInfo) {
        if (downloading) return
        downloading = true
        var shown = -1
        progress = tr("بنزّل التحديث…", "Downloading the update…")
        downloadJob = scope.launch {
            try {
                val apk = withContext(Dispatchers.IO) {
                    Updater.download(ctx, info) { done, total ->
                        // Speak at 10% steps: a live region on every chunk would
                        // interrupt TalkBack constantly.
                        val pct = if (total > 0) (done * 100 / total).toInt() else 0
                        if (pct / 10 != shown) {
                            shown = pct / 10
                            progress = tr("بنزّل التحديث… $pct%",
                                "Downloading the update… $pct%")
                        }
                    }
                }
                progress = tr("خلص التحميل. بنفتح المثبّت…",
                    "Download finished. Opening the installer…")
                if (!Updater.canInstall(ctx)) {
                    progress = tr("لازم تسمح للتطبيق إنه يثبّت تطبيقات. فتحت لك الإعداد.",
                        "The app needs permission to install apps. The setting is open for you.")
                    ctx.startActivity(Updater.unknownSourcesIntent(ctx))
                } else {
                    ctx.startActivity(Updater.installIntent(ctx, apk))
                    progress = tr("المثبّت اتفتح. كمّل التثبيت من الشاشة اللي ظهرت.",
                        "The installer is open. Finish the install on the screen that appeared.")
                }
                announce(progress)
            } catch (e: Exception) {
                progress = tr("التحديث فشل: ${e.message}",
                    "The update failed: ${e.message}")
                announce(progress)
            } finally {
                downloading = false
                bump()
            }
        }
    }

    val version = tr("الإصدار الحالي: ${Updater.currentVersionName(ctx)} " +
        "(${Updater.currentVersionCode(ctx)})",
        "Current version: ${Updater.currentVersionName(ctx)} " +
        "(${Updater.currentVersionCode(ctx)})")

    SettingsSection(Icons.Filled.Update, tr("التحديثات", "Updates")) {
        Text(version, style = MaterialTheme.typography.bodyLarge,
            modifier = Modifier.semantics { contentDescription = version })
        SwitchRow(tr("دور على تحديثات لوحدك كل يوم",
                "Check for updates on your own every day"),
            settings.autoUpdate, announce) {
            settings.autoUpdate = it
            UpdateScheduler.schedule(ctx, settings)
            bump()
        }
        Button(onClick = { check() }, enabled = !checking,
            modifier = Modifier.fillMaxWidth().height(60.dp)) {
            Icon(Icons.Filled.Refresh, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text(if (checking) tr("بدور…", "Checking…")
                 else tr("دور على تحديث دلوقتي", "Check for an update now"),
                style = MaterialTheme.typography.titleMedium)
        }
        if (status.isNotBlank())
            Text(status, style = MaterialTheme.typography.bodyLarge,
                modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
        val info = found
        if (info != null) {
            Text(tr("إصدار ${info.versionName}", "Version ${info.versionName}"),
                style = MaterialTheme.typography.titleLarge,
                modifier = Modifier.semantics { heading() })
            if (info.notes.isNotBlank())
                Text(info.notes, style = MaterialTheme.typography.bodyMedium)
            Button(onClick = { downloadAndInstall(info) }, enabled = !downloading,
                modifier = Modifier.fillMaxWidth().height(64.dp)) {
                Icon(Icons.Filled.Download, contentDescription = null)
                Spacer(Modifier.width(8.dp))
                Text(tr("نزّل وثبّت ${info.versionName}",
                        "Download and install ${info.versionName}"),
                    style = MaterialTheme.typography.titleMedium)
            }
        }
        Text(tr("التحديث بيتنزّل من صفحة إصدارات التطبيق الرسمية على GitHub، " +
                "وبيتأكد من بصمة الملف قبل التثبيت.",
                "The update comes from the app's official GitHub releases page, " +
                "and the file's checksum is verified before installing."),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant)
    }

    if (downloading) {
        AlertDialog(onDismissRequest = { },
            title = { Text(tr("تحديث صوت الأخبار", "Sawt Al-Akhbar update"),
                Modifier.semantics { heading() }) },
            text = {
                Text(progress, style = MaterialTheme.typography.bodyLarge,
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite })
            },
            confirmButton = {
                TextButton(onClick = {
                    downloadJob?.cancel()
                    downloading = false
                    progress = tr("اتلغى التحميل.", "Download cancelled.")
                    announce(progress)
                }, Modifier.heightIn(min = 52.dp)) { Text(tr("إلغاء", "Cancel")) }
            })
    }
}
