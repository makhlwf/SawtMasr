package com.sawtmasr.app

import androidx.compose.foundation.focusable
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import kotlinx.coroutines.delay
import java.util.Locale

/**
 * UI language (axis a) — separate from news region/language (axis b) and
 * summary/output language (axis c). Arabic and English ship complete for
 * the main flows; every user-facing string in the home, onboarding,
 * settings navigation and latest-news flows goes through [tr]. Deep
 * advanced-settings field labels are Arabic-first with English glosses.
 * Layout direction follows the UI language (RTL for Arabic, LTR for
 * English); dates/numbers format per the selected region locale.
 */
object UiLang {
    /** Current resolved UI language, set by MainActivity on every recomposition. */
    @Volatile var current: String = "ar"
    /** Resolve "system" against the device locale; default Arabic. */
    fun resolve(setting: String): String = when (setting) {
        "ar", "en" -> setting
        else -> if (Locale.getDefault().language == "en") "en" else "ar"
    }
    fun isRtl(lang: String) = lang == "ar"
}

val LocalUiLang = compositionLocalOf { "ar" }

/**
 * Bilingual string: Arabic first (the app's home language), English second.
 * Plain function reading [UiLang.current] so it works in lists, semantics
 * lambdas and announcements alike; language changes recompose the whole UI.
 */
fun tr(ar: String, en: String): String = if (UiLang.current == "en") en else ar

/** Non-composable variant for logic/announcements. */
fun tr(lang: String, ar: String, en: String): String = if (lang == "en") en else ar

/**
 * Accessibility focus helper (v2.0.1): when a screen/step appears, move
 * TalkBack focus to its heading AFTER the screen transition finishes.
 * Requesting focus during AnimatedContent's fade races the outgoing
 * screen, which still owns the accessibility node tree — that race is
 * why the highlight used to stay on the previously selected tab.
 * The delay lets the incoming screen fully attach before we request.
 */
@Composable
fun Modifier.focusHeadingOnAppear(key: Any): Modifier {
    val requester = remember(key) { FocusRequester() }
    LaunchedEffect(key) {
        delay(380)
        try { requester.requestFocus() } catch (e: Exception) { /* best-effort */ }
    }
    return this.focusRequester(requester).focusable()
        .semantics { heading() }
}

/** Same, for returning focus to a specific control (e.g. a menu row). */
@Composable
fun Modifier.focusOnAppear(key: Any, enabled: Boolean = true): Modifier {
    val requester = remember(key) { FocusRequester() }
    LaunchedEffect(key, enabled) {
        if (enabled) {
            delay(380)
            try { requester.requestFocus() } catch (e: Exception) { /* best-effort */ }
        }
    }
    return this.focusRequester(requester)
}
