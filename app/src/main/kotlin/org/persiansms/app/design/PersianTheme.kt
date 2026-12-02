package org.persiansms.app.design

import android.text.TextUtils
import android.view.View
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.Typography
import androidx.compose.material3.ColorScheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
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
internal val LocalAppDarkTheme = staticCompositionLocalOf { false }
@Composable
internal fun unreadBadgeColor() = if (LocalAppDarkTheme.current) Color(0xFFC44E1E) else Color(0xFFE65B17)
private val persianDateLocale = Locale.forLanguageTag("fa-IR-u-ca-persian")

internal data class ChatPalette(
    val background: Color,
    val incoming: Color,
    val outgoing: Color,
    val onOutgoing: Color,
    val link: Color,
    val metadata: Color,
    val composer: Color,
    val sim: Color,
)

private val darkChat = ChatPalette(
    background = Color.Black,
    incoming = Color(0xFF454545), outgoing = Color(0xFF00806B), onOutgoing = Color(0xFFF8F8F9),
    link = Color(0xFF85B6FF), metadata = Color(0xFF9E9E9E), composer = Color(0xFF262626), sim = Color(0xFFFFB33A),
)

private val lightChat = ChatPalette(
    background = Color(0xFFF8F8FA),
    incoming = Color(0xFFEFEFF0), outgoing = Color(0xFF008473), onOutgoing = Color.White,
    link = Color(0xFF1E42A6), metadata = Color(0xFF606064), composer = Color(0xFFEFEFF0), sim = Color(0xFF825015),
)

@Composable
internal fun chatPalette() = chatPalette(LocalAppDarkTheme.current)

internal fun chatPalette(dark: Boolean) = if (dark) darkChat else lightChat

@Composable
internal fun floatingBarTint() = if (LocalAppDarkTheme.current) Color(0xFF38383A) else MaterialTheme.colorScheme.surfaceContainerLow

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
    primary = Color(0xFF343438),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFDDDDE0),
    onPrimaryContainer = Color(0xFF202023),
    inversePrimary = Color(0xFFE2E2E4),
    secondary = Color(0xFF58585F),
    onSecondary = Color.White,
    secondaryContainer = Color(0xFFE1E1E5),
    onSecondaryContainer = Color(0xFF48484E),
    tertiary = Color(0xFF505056),
    onTertiary = Color.White,
    tertiaryContainer = Color(0xFFE4E4E7),
    onTertiaryContainer = Color(0xFF08080A),
    background = Color(0xFFF1F1F3),
    onBackground = Color(0xFF08080A),
    surface = Color(0xFFFCFCFF),
    onSurface = Color(0xFF08080A),
    surfaceVariant = Color(0xFFE2E2E6),
    onSurfaceVariant = Color(0xFF707076),
    surfaceTint = Color(0xFF343438),
    inverseSurface = Color(0xFF303033),
    inverseOnSurface = Color(0xFFF2F2F4),
    error = Color(0xFFA23240),
    onError = Color.White,
    errorContainer = Color(0xFFFFDADD),
    onErrorContainer = Color(0xFF61121F),
    surfaceBright = Color(0xFFFCFCFF),
    surfaceDim = Color(0xFFDADADD),
    surfaceContainerLowest = Color.White,
    surfaceContainerLow = Color(0xFFFCFCFF),
    surfaceContainer = Color(0xFFF2F2F4),
    surfaceContainerHigh = Color(0xFFE8E8EB),
    surfaceContainerHighest = Color(0xFFDADADD),
    outline = Color(0xFF74747B),
    outlineVariant = Color(0xFFE8E8EB),
)

private val dark = darkColorScheme(
    primary = Color(0xFFE2E2E4),
    onPrimary = Color(0xFF202022),
    primaryContainer = Color(0xFF4A4A4C),
    onPrimaryContainer = Color(0xFFF8F8F9),
    inversePrimary = Color(0xFF505052),
    secondary = Color(0xFFC5C5C8),
    onSecondary = Color(0xFF252527),
    secondaryContainer = Color(0xFF373739),
    onSecondaryContainer = Color(0xFFB8B8BB),
    tertiary = Color(0xFFBCBCBF),
    onTertiary = Color(0xFF262628),
    tertiaryContainer = Color(0xFF2D2D2F),
    onTertiaryContainer = Color(0xFFF8F8F9),
    background = Color.Black,
    onBackground = Color(0xFFF8F8F9),
    surface = Color(0xFF171719),
    onSurface = Color(0xFFF8F8F9),
    surfaceVariant = Color(0xFF323234),
    onSurfaceVariant = Color(0xFFA9A9AD),
    surfaceTint = Color(0xFFE2E2E4),
    inverseSurface = Color(0xFFE5E5E7),
    inverseOnSurface = Color(0xFF29292B),
    surfaceBright = Color(0xFF4A4A4C),
    surfaceDim = Color(0xFF171719),
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF171719),
    surfaceContainer = Color(0xFF262628),
    surfaceContainerHigh = Color(0xFF3A3A3C),
    surfaceContainerHighest = Color(0xFF4A4A4C),
    outline = Color(0xFF858589),
    outlineVariant = Color(0xFF3A3A3C),
)

private val amoled = dark.copy(
    surface = Color.Black,
    surfaceContainerLow = Color(0xFF101012),
)

@Composable
internal fun PersianTheme(settings: AppSettings, content: @Composable (Boolean) -> Unit) {
    val systemDark = isSystemInDarkTheme()
    val isDark = when (settings.theme) {
        ThemeMode.System -> systemDark
        ThemeMode.Light -> false
        ThemeMode.Dark, ThemeMode.Amoled -> true
    }
    val scheme = appColorScheme(settings.theme, systemDark)

    val language = stringResource(R.string.app_locale)
    val configuredLocales = LocalConfiguration.current.locales
    val locale = remember(language, configuredLocales) {
        (0 until configuredLocales.size())
            .firstNotNullOfOrNull { index -> configuredLocales[index]?.takeIf { it.language == language } }
            ?: Locale.forLanguageTag(language)
    }
    val dateLocale = remember(locale, settings.calendar) {
        val type = settings.calendar.calendarType
        when {
            locale.language == "fa" && (type == null || type == "persian") -> persianDateLocale
            type == null -> locale
            else -> Locale.Builder().setLocale(locale).setUnicodeLocaleKeyword("ca", type).build()
        }
    }
    val isRtl = TextUtils.getLayoutDirectionFromLocale(locale) == View.LAYOUT_DIRECTION_RTL
    val layoutDirection = if (isRtl) LayoutDirection.Rtl else LayoutDirection.Ltr
    val type = remember(locale, isRtl) { typography(locale, isRtl) }

    CompositionLocalProvider(
        LocalAppLocale provides locale,
        LocalAppDateLocale provides dateLocale,
        LocalAppDarkTheme provides isDark,
        LocalLayoutDirection provides layoutDirection,
    ) {
        MaterialTheme(colorScheme = scheme, typography = type, shapes = shape) {
            content(isDark)
        }
    }
}

internal fun appColorScheme(theme: ThemeMode, systemDark: Boolean): ColorScheme = when (theme) {
    ThemeMode.System -> if (systemDark) dark else light
    ThemeMode.Light -> light
    ThemeMode.Dark -> dark
    ThemeMode.Amoled -> amoled
}
