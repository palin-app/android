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

internal object Motion {
    const val ScreenFadeMillis = 160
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
    primary = Color(0xFF205844),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFD9EFE1),
    onPrimaryContainer = Color(0xFF133D2E),
    secondary = Color(0xFF405B4D),
    secondaryContainer = Color(0xFFE1EBDF),
    onSecondaryContainer = Color(0xFF233D30),
    tertiary = Color(0xFF6E5125),
    tertiaryContainer = Color(0xFFF6E7CD),
    onTertiaryContainer = Color(0xFF553D17),
    background = Color(0xFFF7F8F3),
    onBackground = Color(0xFF19261E),
    surface = Color(0xFFF7F8F3),
    onSurface = Color(0xFF19261E),
    surfaceVariant = Color(0xFFE8EDE4),
    onSurfaceVariant = Color(0xFF46574C),
    surfaceContainerLowest = Color(0xFFFFFFFF),
    surfaceContainerLow = Color(0xFFF0F3EB),
    surfaceContainer = Color(0xFFEBEFE6),
    surfaceContainerHigh = Color(0xFFE5EBE1),
    surfaceContainerHighest = Color(0xFFDFE8DD),
    outline = Color(0xFF67786C),
    outlineVariant = Color(0xFFCDD8CE),
)

private val dark = darkColorScheme(
    primary = Color(0xFFD9C0FF),
    onPrimary = Color(0xFF2C1548),
    primaryContainer = Color(0xFF563A79),
    onPrimaryContainer = Color(0xFFF6ECFF),
    secondary = Color(0xFFCABBD9),
    secondaryContainer = Color(0xFF332941),
    onSecondaryContainer = Color(0xFFEFE2FA),
    tertiary = Color(0xFFF6C6A3),
    tertiaryContainer = Color(0xFF563923),
    onTertiaryContainer = Color(0xFFFFE4D0),
    background = Color(0xFF110F15),
    onBackground = Color(0xFFF4EFF7),
    surface = Color(0xFF110F15),
    onSurface = Color(0xFFF4EFF7),
    surfaceVariant = Color(0xFF342F3B),
    onSurfaceVariant = Color(0xFFC9C0CE),
    surfaceContainerLowest = Color(0xFF0D0B10),
    surfaceContainerLow = Color(0xFF1A171F),
    surfaceContainer = Color(0xFF231F29),
    surfaceContainerHigh = Color(0xFF2C2733),
    surfaceContainerHighest = Color(0xFF383240),
    outline = Color(0xFF968B9F),
    outlineVariant = Color(0xFF413948),
)

private val amoled = dark.copy(
    background = Color.Black,
    surface = Color.Black,
    surfaceContainerLowest = Color.Black,
    surfaceContainerLow = Color(0xFF141217),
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
