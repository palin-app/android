package org.persiansms.app.feature.sms

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import org.persiansms.app.data.ConversationStyle
import org.persiansms.app.data.ConversationWallpapers
import org.persiansms.app.data.ThemeMode
import org.persiansms.app.data.ThreadAppearance
import org.persiansms.app.data.ThreadTheme
import org.persiansms.app.design.LocalAppDarkTheme
import org.persiansms.app.design.Space
import org.persiansms.app.design.appColorScheme
import org.persiansms.app.design.chatPalette
import kotlin.math.roundToInt

internal fun conversationBackground(theme: ThreadTheme, appDark: Boolean): Color =
    if (theme == ThreadTheme.Dark) appColorScheme(ThemeMode.Dark, true).surface
    else chatPalette(theme.isDark(appDark)).background

private val defaultConversationStyle = ConversationStyle()

internal val ConversationStyle.messageSideInset: Dp
    get() = if (this == defaultConversationStyle) 0.dp else Space.small

@Composable
internal fun ConversationTheme(theme: ThreadTheme, content: @Composable () -> Unit) {
    val mode = when (theme) {
        ThreadTheme.App -> null
        ThreadTheme.Light -> ThemeMode.Light
        ThreadTheme.Dark -> ThemeMode.Dark
        ThreadTheme.Amoled -> ThemeMode.Amoled
    }
    if (mode == null) content()
    else CompositionLocalProvider(LocalAppDarkTheme provides (mode != ThemeMode.Light)) {
        MaterialTheme(colorScheme = appColorScheme(mode, mode != ThemeMode.Light), content = content)
    }
}

@Composable
internal fun ConversationHeaderColor(argb: Int?, content: @Composable () -> Unit) {
    if (argb == null) content()
    else {
        val color = Color(argb)
        Surface(
            Modifier.fillMaxWidth(),
            shape = CircleShape,
            color = color,
            contentColor = readableColor(color),
            content = content,
        )
    }
}

@Composable
internal fun Modifier.roundedMessagePane(style: ConversationStyle): Modifier =
    if (style.background != null || style.photo != null || style.appearance != ThreadAppearance.Default) {
        clip(MaterialTheme.shapes.large)
    } else this

internal data class BubbleColors(val background: Color, val content: Color, val link: Color)

@Composable
internal fun conversationBubbleColors(visual: ConversationStyle, incoming: Boolean): BubbleColors {
    val colors = MaterialTheme.colorScheme
    val palette = chatPalette()
    val appearance = visual.appearance
    val customBubble = if (incoming) visual.incoming else visual.outgoing
    val customText = if (incoming) visual.incomingText else visual.outgoingText
    val background = customBubble?.let(::Color) ?: when {
        appearance == ThreadAppearance.Default -> if (incoming) palette.incoming else palette.outgoing
        incoming -> colors.surfaceContainerHigh
        appearance == ThreadAppearance.Calm -> colors.tertiaryContainer
        else -> colors.primary
    }
    val defaultText = when {
        incoming -> colors.onSurface
        appearance == ThreadAppearance.Default -> palette.onOutgoing
        appearance == ThreadAppearance.Calm -> colors.onTertiaryContainer
        else -> colors.onPrimary
    }
    val custom = customBubble != null || customText != null
    val content = if (custom) readableColor(background, customText?.let(::Color) ?: defaultText) else defaultText
    val link = when {
        custom -> content
        !incoming -> content
        appearance == ThreadAppearance.Default -> palette.link
        else -> colors.primary
    }
    return BubbleColors(background, content, link)
}

internal fun readableColor(background: Color, preferred: Color = Color.Unspecified): Color {
    val luminance = background.luminance()
    if (preferred != Color.Unspecified) {
        val foreground = preferred.luminance()
        if ((maxOf(luminance, foreground) + 0.05f) / (minOf(luminance, foreground) + 0.05f) >= 4.5f) return preferred
    }
    return if (luminance >= 0.179f) Color.Black else Color.White
}

@Composable
internal fun ConversationWallpaper(
    visual: ConversationStyle, modifier: Modifier, preview: Boolean = false,
) {
    val photo = visual.photo ?: return
    val context = LocalContext.current
    val wallpapers = remember(context) { ConversationWallpapers.get(context) }
    key(photo, preview) {
        val bitmap by produceState<ImageBitmap?>(null, visual.blur) {
            value = try {
                wallpapers.image(photo, visual.blur, preview)?.asImageBitmap()
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                null
            }
        }
        val image = bitmap
        if (image != null) {
            val brightness = remember(visual.brightness) {
                ColorFilter.colorMatrix(ColorMatrix().apply {
                    setToScale(visual.brightness, visual.brightness, visual.brightness, 1f)
                })
            }
            val drawing = remember(image, visual.zoom, visual.cropX, visual.cropY, visual.dim, brightness) {
                Modifier.wallpaperDraw(image, visual.zoom, visual.cropX, visual.cropY, visual.dim, brightness)
            }
            Box(modifier.then(drawing))
        }
    }
}

private fun Modifier.wallpaperDraw(
    image: ImageBitmap,
    zoom: Float,
    cropX: Float,
    cropY: Float,
    dim: Float,
    brightness: ColorFilter,
): Modifier = drawWithCache {
    val canvasWidth = size.width.roundToInt()
    val canvasHeight = size.height.roundToInt()
    val dst = IntSize(canvasWidth, canvasHeight)
    val scale = maxOf(size.width / image.width, size.height / image.height).coerceAtLeast(0.001f) * zoom
    val width = (size.width / scale).roundToInt().coerceIn(1, image.width)
    val height = (size.height / scale).roundToInt().coerceIn(1, image.height)
    val crop = IntOffset(
        ((image.width - width) * (cropX + 1f) / 2f).roundToInt(),
        ((image.height - height) * (cropY + 1f) / 2f).roundToInt(),
    )
    val source = IntSize(width, height)
    onDrawBehind {
        if (canvasWidth > 0 && canvasHeight > 0) {
            drawImage(image, crop, source, dstSize = dst, colorFilter = brightness, filterQuality = FilterQuality.Medium)
            if (dim > 0f) drawRect(Color.Black.copy(alpha = dim))
        }
    }
}
