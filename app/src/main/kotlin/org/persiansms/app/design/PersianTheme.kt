package org.persiansms.app.design

import android.os.Build
import android.text.TextUtils
import android.view.View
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
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.intl.Locale as TextLocale
import androidx.compose.ui.text.intl.LocaleList
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import java.util.Locale
import org.persiansms.app.R
import org.persiansms.app.data.AppSettings
import org.persiansms.app.data.ThemeMode

internal object Space {
    val tiny = 4.dp
    val small = 8.dp
    val compact = 12.dp
    val medium = 16.dp
    val gutter = 24.dp
    val large = 32.dp
    val extraLarge = 40.dp
    val touch = 48.dp
    val contentWidth = 640.dp
}

private val shape = Shapes(
    extraSmall = RoundedCornerShape(8.dp),
    small = RoundedCornerShape(12.dp),
    medium = RoundedCornerShape(16.dp),
    large = RoundedCornerShape(24.dp),
    extraLarge = RoundedCornerShape(32.dp),
)

internal val vazirmatn = FontFamily(
    Font(R.font.vazirmatn_regular, FontWeight.Normal),
    Font(R.font.vazirmatn_medium, FontWeight.Medium),
)

internal val LocalAppLocale = staticCompositionLocalOf { Locale.ENGLISH }
internal val LocalAppDateLocale = staticCompositionLocalOf { Locale.ENGLISH }
private val persianDateLocale = Locale.forLanguageTag("fa-IR-u-ca-persian")

private fun typography(locale: Locale, isRtl: Boolean): Typography {
    val persian = locale.language == "fa"
    val font = if (persian) vazirmatn else FontFamily.Default
    val locales = LocaleList(TextLocale(locale.toLanguageTag()))
    val direction = if (isRtl) TextDirection.ContentOrRtl else TextDirection.ContentOrLtr

    val defaults = Typography()
    fun type(style: TextStyle, size: Int, height: Int) = TextStyle(
        fontFamily = font,
        fontWeight = style.fontWeight,
        fontSize = size.sp,
        lineHeight = height.sp,
        localeList = locales,
        textDirection = direction,
    )

    return Typography(
        displayLarge = type(defaults.displayLarge, 44, 66),
        displayMedium = type(defaults.displayMedium, 38, 56),
        displaySmall = type(defaults.displaySmall, 33, 50),
        headlineLarge = type(defaults.headlineLarge, 30, 45),
        headlineMedium = type(defaults.headlineMedium, 26, 39),
        headlineSmall = type(defaults.headlineSmall, 23, 35),
        titleLarge = type(defaults.titleLarge, 20, 30),
        titleMedium = type(defaults.titleMedium, 16, 26),
        titleSmall = type(defaults.titleSmall, 14, 23),
        bodyLarge = type(defaults.bodyLarge, 16, 28),
        bodyMedium = type(defaults.bodyMedium, 14, 25),
        bodySmall = type(defaults.bodySmall, 12, 21),
        labelLarge = type(defaults.labelLarge, 15, 24),
        labelMedium = type(defaults.labelMedium, 13, 21),
        labelSmall = type(defaults.labelSmall, 11, 18),
    )
}

private val light = lightColorScheme(
    primary = Color(0xFF1757A5),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFC8DEFF),
    onPrimaryContainer = Color(0xFF092D59),
    inversePrimary = Color(0xFFADC9FF),
    secondary = Color(0xFF405D7E),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFD9E7F9),
    onSecondaryContainer = Color(0xFF213A55),
    tertiary = Color(0xFF21637E),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFC6EAF8),
    onTertiaryContainer = Color(0xFF173E51),
    background = Color(0xFFF8FAFF),
    onBackground = Color(0xFF19283A),
    surface = Color(0xFFF8FAFF),
    onSurface = Color(0xFF19283A),
    surfaceVariant = Color(0xFFDFE8F5),
    onSurfaceVariant = Color(0xFF40536B),
    inverseSurface = Color(0xFF253449),
    inverseOnSurface = Color(0xFFEEF4FF),
    error = Color(0xFFA23240),
    onError = Color.White,
    errorContainer = Color(0xFFFFDADD),
    onErrorContainer = Color(0xFF61121F),
    surfaceBright = Color(0xFFF8FAFF),
    surfaceDim = Color(0xFFD5E0F0),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFEFF5FF),
    surfaceContainer = Color(0xFFE7EFFC),
    surfaceContainerHigh = Color(0xFFDEE9FA),
    surfaceContainerHighest = Color(0xFFD6E4F7),
    outline = Color(0xFF596D87),
    outlineVariant = Color(0xFFBACAE0),
)

private val dark = darkColorScheme(
    primary = Color(0xFFADC9FF),
    onPrimary = Color(0xFF092D59),
    primaryContainer = Color(0xFF204878),
    onPrimaryContainer = Color(0xFFEAF2FF),
    secondary = Color(0xFFB8CFEA),
    secondaryContainer = Color(0xFF273D57),
    onSecondaryContainer = Color(0xFFDAE9FC),
    tertiary = Color(0xFF9FD4EA),
    tertiaryContainer = Color(0xFF1D4357),
    onTertiaryContainer = Color(0xFFD0EEFA),
    background = Color(0xFF0F1622),
    onBackground = Color(0xFFE8EFF9),
    surface = Color(0xFF0F1622),
    onSurface = Color(0xFFE8EFF9),
    surfaceVariant = Color(0xFF2C394D),
    onSurfaceVariant = Color(0xFFBBC9DC),
    surfaceContainerLowest = Color(0xFF0B111B),
    surfaceContainerLow = Color(0xFF151E2C),
    surfaceContainer = Color(0xFF1C2839),
    surfaceContainerHigh = Color(0xFF243247),
    surfaceContainerHighest = Color(0xFF2D3C52),
    outline = Color(0xFF8D9FBA),
    outlineVariant = Color(0xFF40516B),
    inversePrimary = Color(0xFF1757A5),
    onSecondary = Color(0xFF20374E),
    onTertiary = Color(0xFF14394D),
    inverseSurface = Color(0xFFE8EFF9),
    inverseOnSurface = Color(0xFF253449),
    surfaceBright = Color(0xFF334258),
    surfaceDim = Color(0xFF0F1622),
)

private val amoled = dark.copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF101A29),
)

@Composable
internal fun PersianTheme(settings: AppSettings, content: @Composable (Boolean) -> Unit) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (settings.theme) {
        ThemeMode.System -> systemDark
        ThemeMode.Light -> false
        ThemeMode.Dark, ThemeMode.Amoled -> true
    }
    val context = LocalContext.current
    val scheme = remember(settings.theme, settings.dynamicColor, isDark, context) {
        when {
            settings.theme == ThemeMode.Amoled -> amoled
            settings.dynamicColor && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S ->
                if (isDark) dynamicDarkColorScheme(context) else dynamicLightColorScheme(context)
            isDark -> dark
            else -> light
        }
    }

    val language = stringResource(R.string.app_locale)
    val configuredLocales = LocalConfiguration.current.locales
    val locale = remember(language, configuredLocales) {
        (0 until configuredLocales.size())
            .firstNotNullOfOrNull { index -> configuredLocales[index]?.takeIf { it.language == language } }
            ?: Locale.forLanguageTag(language)
    }
    val isRtl = TextUtils.getLayoutDirectionFromLocale(locale) == View.LAYOUT_DIRECTION_RTL
    val layoutDirection = if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    val type = remember(locale, isRtl) { typography(locale, isRtl) }

    CompositionLocalProvider(
        LocalAppLocale provides locale,
        LocalAppDateLocale provides if (locale.language == "fa") persianDateLocale else locale,
        LocalLayoutDirection provides layoutDirection,
    ) {
        MaterialTheme(colorScheme = scheme, typography = type, shapes = shape) {
            content(isDark)
        }
    }
}
