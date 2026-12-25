package com.sawtmasr.app

import android.app.Activity
import android.os.Build
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.dynamicDarkColorScheme
import androidx.compose.material3.dynamicLightColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat

/**
 * Sawt Masr visual identity: deep Nile teal + warm amber on a soft sand
 * background (light) / deep teal-charcoal (dark). Dynamic color (Material
 * You) is used on Android 12+; the brand schemes below are the fallback and
 * also define the hero gradient colors so the identity survives dynamic color.
 */
object Brand {
    val TealDeep = Color(0xFF07332F)
    val Teal = Color(0xFF0B4F4A)
    val TealBright = Color(0xFF12836F)
    val Amber = Color(0xFFF2C14E)
    val AmberDeep = Color(0xFF8A6100)
    val Sand = Color(0xFFFBF6EA)
}

private val BrandLight = lightColorScheme(
    primary = Brand.Teal, onPrimary = Color.White,
    primaryContainer = Color(0xFFC9EDE4), onPrimaryContainer = Color(0xFF04211D),
    secondary = Brand.AmberDeep, onSecondary = Color.White,
    secondaryContainer = Color(0xFFFFE3A3), onSecondaryContainer = Color(0xFF3A2A00),
    tertiary = Color(0xFF9A3B2E), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFFFDAD2), onTertiaryContainer = Color(0xFF3E0A04),
    background = Brand.Sand, onBackground = Color(0xFF1B1C17),
    surface = Color(0xFFFFFCF4), onSurface = Color(0xFF1B1C17),
    surfaceVariant = Color(0xFFE7E2D0), onSurfaceVariant = Color(0xFF47483E),
    surfaceContainerLow = Color(0xFFF5EFE0), surfaceContainer = Color(0xFFEEE7D4),
    surfaceContainerHigh = Color(0xFFE7DFC9),
    outline = Color(0xFF77786B), outlineVariant = Color(0xFFC9C6B4)
)

private val BrandDark = darkColorScheme(
    primary = Color(0xFF7FD8CC), onPrimary = Color(0xFF04211D),
    primaryContainer = Brand.Teal, onPrimaryContainer = Color(0xFFC9EDE4),
    secondary = Brand.Amber, onSecondary = Color(0xFF3A2A00),
    secondaryContainer = Color(0xFF5C4300), onSecondaryContainer = Color(0xFFFFE3A3),
    tertiary = Color(0xFFFFB4A3), onTertiary = Color(0xFF5F160A),
    tertiaryContainer = Color(0xFF7E2A1B), onTertiaryContainer = Color(0xFFFFDAD2),
    background = Color(0xFF081A18), onBackground = Color(0xFFE7E4D6),
    surface = Color(0xFF0D2421), onSurface = Color(0xFFE7E4D6),
    surfaceVariant = Color(0xFF3F4946), onSurfaceVariant = Color(0xFFC3CDC8),
    surfaceContainerLow = Color(0xFF0A1F1C), surfaceContainer = Color(0xFF122B27),
    surfaceContainerHigh = Color(0xFF1A3631),
    outline = Color(0xFF899390), outlineVariant = Color(0xFF3F4946)
)

/** Arabic-friendly type scale: generous line heights for Arabic script. */
private val AppTypography = Typography(
    displaySmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold, fontSize = 36.sp, lineHeight = 44.sp),
    headlineLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold, fontSize = 30.sp, lineHeight = 38.sp),
    headlineMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold, fontSize = 25.sp, lineHeight = 33.sp),
    headlineSmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold, fontSize = 21.sp, lineHeight = 29.sp),
    titleLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Bold, fontSize = 20.sp, lineHeight = 28.sp),
    titleMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold, fontSize = 17.sp, lineHeight = 25.sp),
    titleSmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 22.sp),
    bodyLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal, fontSize = 17.sp, lineHeight = 27.sp),
    bodyMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal, fontSize = 15.sp, lineHeight = 24.sp),
    bodySmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.Normal, fontSize = 13.sp, lineHeight = 20.sp),
    labelLarge = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold, fontSize = 15.sp, lineHeight = 21.sp),
    labelMedium = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold, fontSize = 13.sp, lineHeight = 18.sp),
    labelSmall = TextStyle(fontFamily = FontFamily.Default, fontWeight = FontWeight.SemiBold, fontSize = 11.sp, lineHeight = 16.sp)
)

private val AppShapes = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(18.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp)
)

private fun accentScheme(accent: String, dark: Boolean): androidx.compose.material3.ColorScheme {
    val (primary, container) = when (accent) {
        "blue" -> Color(0xFF1D4ED8) to Color(0xFFDBEAFE)
        "purple" -> Color(0xFF6D28D9) to Color(0xFFEDE9FE)
        "green" -> Color(0xFF15803D) to Color(0xFFDCFCE7)
        "amber" -> Color(0xFFB45309) to Color(0xFFFEF3C7)
        else -> Brand.Teal to Color(0xFFC9EDE4)
    }
    val base = if (dark) BrandDark else BrandLight
    return if (dark) base.copy(primary = container, onPrimary = primary,
        primaryContainer = primary, onPrimaryContainer = Color.White)
    else base.copy(primary = primary, onPrimary = Color.White,
        primaryContainer = container, onPrimaryContainer = primary)
}

private fun highContrastScheme(dark: Boolean): androidx.compose.material3.ColorScheme =
    if (dark) darkColorScheme(
        primary = Color(0xFF7DF9FF), onPrimary = Color.Black,
        primaryContainer = Color(0xFF00363A), onPrimaryContainer = Color.White,
        secondary = Color(0xFFFFD54F), onSecondary = Color.Black,
        background = Color.Black, onBackground = Color.White,
        surface = Color.Black, onSurface = Color.White,
        surfaceVariant = Color(0xFF1A1A1A), onSurfaceVariant = Color.White,
        surfaceContainerLow = Color(0xFF0A0A0A), surfaceContainer = Color(0xFF111111),
        surfaceContainerHigh = Color(0xFF1A1A1A),
        outline = Color.White, outlineVariant = Color(0xFFBDBDBD),
        error = Color(0xFFFF8A80), onError = Color.Black)
    else lightColorScheme(
        primary = Color(0xFF003B8F), onPrimary = Color.White,
        primaryContainer = Color(0xFFD6E4FF), onPrimaryContainer = Color.Black,
        secondary = Color(0xFF7A4D00), onSecondary = Color.White,
        background = Color.White, onBackground = Color.Black,
        surface = Color.White, onSurface = Color.Black,
        surfaceVariant = Color(0xFFE8E8E8), onSurfaceVariant = Color.Black,
        surfaceContainerLow = Color(0xFFF2F2F2), surfaceContainer = Color(0xFFE8E8E8),
        surfaceContainerHigh = Color(0xFFDCDCDC),
        outline = Color.Black, outlineVariant = Color(0xFF424242),
        error = Color(0xFFB00020), onError = Color.White)

private fun Typography.boldened(): Typography {
    fun TextStyle.b() = copy(fontWeight = FontWeight.Bold)
    return copy(
        displaySmall = displaySmall.b(), headlineLarge = headlineLarge.b(),
        headlineMedium = headlineMedium.b(), headlineSmall = headlineSmall.b(),
        titleLarge = titleLarge.b(), titleMedium = titleMedium.b(),
        titleSmall = titleSmall.b(), bodyLarge = bodyLarge.b(),
        bodyMedium = bodyMedium.b(), bodySmall = bodySmall.b(),
        labelLarge = labelLarge.b(), labelMedium = labelMedium.b(),
        labelSmall = labelSmall.b())
}

/**
 * [themeMode]: "system" (default) | "light" | "dark".
 * [dynamicColor]: Material You on Android 12+ (user can turn it off).
 * [accent]: brand accent when dynamic color is off.
 * [highContrast]: maximum-contrast scheme for low vision (wins over dynamic).
 * [boldText]: bold type across the app.
 */
@Composable
fun SawtMasrTheme(themeMode: String, dynamicColor: Boolean = true,
                  accent: String = "teal", highContrast: Boolean = false,
                  boldText: Boolean = false, content: @Composable () -> Unit) {
    val dark = when (themeMode) {
        "dark" -> true
        "light" -> false
        else -> isSystemInDarkTheme()
    }
    val context = LocalContext.current
    val colorScheme = when {
        highContrast -> highContrastScheme(dark)
        dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
            if (dark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
        else -> accentScheme(accent, dark)
    }
    val view = LocalView.current
    if (!view.isInEditMode) {
        SideEffect {
            val window = (view.context as Activity).window
            val controller = WindowCompat.getInsetsController(window, view)
            controller.isAppearanceLightStatusBars = !dark
            controller.isAppearanceLightNavigationBars = !dark
        }
    }
    MaterialTheme(colorScheme = colorScheme,
        typography = if (boldText) AppTypography.boldened() else AppTypography,
        shapes = AppShapes, content = content)
}
