package org.persiansms.app.feature.sms

import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.ui.unit.dp
import org.persiansms.app.R
import org.persiansms.app.data.ConversationStyle
import org.persiansms.app.data.ThreadAppearance
import org.persiansms.app.data.ThreadTheme
import org.persiansms.app.data.messageTextScaleRange
import org.persiansms.app.design.AppDropdownMenu
import org.persiansms.app.design.AppPanel
import org.persiansms.app.design.AppPanelDivider
import org.persiansms.app.design.InlineLoadingProgress
import org.persiansms.app.design.LocalAppDarkTheme
import org.persiansms.app.design.SheetHeader
import org.persiansms.app.design.SlidingSheet
import org.persiansms.app.design.Space
import org.persiansms.app.design.chatPalette
import org.persiansms.app.design.primaryButtonColors
import java.util.Locale
import kotlin.math.roundToInt

internal enum class ColorTarget(@StringRes val title: Int) {
    Background(R.string.thread_style_solid),
    Incoming(R.string.thread_style_incoming),
    Outgoing(R.string.thread_style_outgoing),
    IncomingText(R.string.thread_style_incoming_text),
    OutgoingText(R.string.thread_style_outgoing_text),
    Header(R.string.thread_style_header),
    Composer(R.string.thread_style_composer),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun WallpaperOptions(
    style: ConversationStyle,
    enabled: Boolean,
    importing: Boolean,
    importFailed: Boolean,
    photo: () -> Unit,
    solid: () -> Unit,
    update: (ConversationStyle) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val hasPhoto = style.photo != null
    val hasColor = style.background != null
    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        StyleGroupHeading(R.string.thread_style_wallpaper_source)
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val columns = if (maxWidth >= 270.dp * LocalDensity.current.fontScale) 3 else 2
            FlowRow(
                modifier = Modifier.fillMaxWidth().selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(Space.small),
                verticalArrangement = Arrangement.spacedBy(Space.small),
                maxItemsInEachRow = columns,
            ) {
                StyleTile(
                    R.string.thread_style_default, !hasPhoto && !hasColor, enabled,
                    Modifier.weight(1f).fillMaxRowHeight(),
                    onClick = { update(style.withBackground()) },
                ) {
                    MiniConversation(style.theme)
                }
                StyleTile(
                    R.string.thread_style_solid, hasColor, enabled,
                    Modifier.weight(1f).fillMaxRowHeight(), onClick = solid,
                ) {
                    ColorSwatch(style.background?.let(::Color) ?: chatPalette().outgoing)
                }
                StyleTile(
                    if (hasPhoto) R.string.thread_style_replace_photo else R.string.thread_style_gallery,
                    hasPhoto, enabled, Modifier.weight(1f).fillMaxRowHeight(), onClick = photo,
                ) {
                    Icon(painterResource(R.drawable.ic_image), contentDescription = null, modifier = Modifier.size(24.dp))
                }
            }
        }
        if (importing) InlineLoadingProgress(loading = true, label = R.string.thread_style_photo_loading)
        if (importFailed) {
            Text(
                stringResource(R.string.thread_style_photo_error),
                modifier = Modifier.padding(horizontal = Space.tiny).semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodyMedium,
                color = colors.error,
            )
        }
    }

    if (hasPhoto) {
        StyleGroup(R.string.thread_style_crop_group) {
            Text(
                stringResource(R.string.thread_style_crop_hint),
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            StyleSlider(R.string.thread_style_zoom, style.zoom, 1f..3f, enabled, percent = true) { update(style.copy(zoom = it)) }
            StyleSlider(R.string.thread_style_horizontal, style.cropX, -1f..1f, enabled, percent = true) { update(style.copy(cropX = it)) }
            StyleSlider(R.string.thread_style_vertical, style.cropY, -1f..1f, enabled, percent = true) { update(style.copy(cropY = it)) }
        }
        StyleGroup(R.string.thread_style_photo_adjustments) {
            StyleSlider(R.string.thread_style_blur, style.blur.toFloat(), 0f..6f, enabled, steps = 5) { update(style.copy(blur = it.roundToInt())) }
            StyleSlider(R.string.thread_style_brightness, style.brightness, 0.55f..1.45f, enabled, percent = true) { update(style.copy(brightness = it)) }
            StyleSlider(R.string.thread_style_dim, style.dim, 0f..0.8f, enabled, percent = true) { update(style.copy(dim = it)) }
        }
    }
}

@Composable
private fun StyleTile(
    @StringRes label: Int,
    selected: Boolean,
    enabled: Boolean,
    modifier: Modifier,
    onClick: () -> Unit,
    sample: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val shape = MaterialTheme.shapes.medium
    val foreground = if (selected) colors.onPrimaryContainer else colors.onSurface
    Surface(
        modifier = modifier.clip(shape).selectable(selected, enabled = enabled, role = Role.RadioButton, onClick = onClick),
        shape = shape,
        color = if (selected) colors.primaryContainer else colors.surfaceContainerLow,
        contentColor = if (enabled) foreground else foreground.copy(alpha = 0.60f),
        border = BorderStroke(1.dp, if (selected) colors.outline else colors.outlineVariant),
    ) {
        Column(
            Modifier.heightIn(min = Space.touch).padding(Space.small),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(Space.tiny, Alignment.CenterVertically),
        ) {
            Box(Modifier.fillMaxWidth().height(Space.large), contentAlignment = Alignment.Center) {
                sample()
                if (selected) {
                    Icon(
                        painterResource(R.drawable.ic_check),
                        contentDescription = null,
                        modifier = Modifier.align(Alignment.TopEnd).size(14.dp),
                    )
                }
            }
            Text(stringResource(label), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
        }
    }
}

@Composable
private fun MiniConversation(theme: ThreadTheme) {
    val appDark = LocalAppDarkTheme.current
    val palette = chatPalette(theme.isDark(appDark))
    Surface(
        modifier = Modifier.size(width = Space.touch, height = Space.large),
        shape = MaterialTheme.shapes.extraSmall,
        color = conversationBackground(theme, appDark),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {
        Column(
            Modifier.padding(vertical = Space.small, horizontal = Space.tiny),
            verticalArrangement = Arrangement.spacedBy(Space.tiny),
        ) {
            Box(Modifier.size(20.dp, 6.dp).background(palette.incoming, CircleShape))
            Box(Modifier.align(Alignment.End).size(16.dp, 6.dp).background(palette.outgoing, CircleShape))
        }
    }
}

@Composable
internal fun ColorOptions(style: ConversationStyle, enabled: Boolean, select: (ColorTarget) -> Unit) {
    ColorOptionGroup(
        R.string.thread_style_colors_incoming, style, enabled, ColorTarget.Incoming, ColorTarget.IncomingText, select,
    )
    ColorOptionGroup(
        R.string.thread_style_colors_outgoing, style, enabled, ColorTarget.Outgoing, ColorTarget.OutgoingText, select,
    )
    ColorOptionGroup(
        R.string.thread_style_colors_frame, style, enabled, ColorTarget.Header, ColorTarget.Composer, select,
    )
    Text(
        stringResource(R.string.thread_style_contrast_hint),
        modifier = Modifier.padding(horizontal = Space.tiny),
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun ColorOptionGroup(
    @StringRes title: Int,
    style: ConversationStyle,
    enabled: Boolean,
    first: ColorTarget,
    second: ColorTarget,
    select: (ColorTarget) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        StyleGroupHeading(title)
        AppPanel {
            for ((index, target) in listOf(first, second).withIndex()) {
                if (index != 0) AppPanelDivider()
                val current = style.color(target)
                Surface(
                    onClick = { select(target) },
                    enabled = enabled,
                    modifier = Modifier.fillMaxWidth(),
                    color = Color.Transparent,
                ) {
                    Row(
                        Modifier.heightIn(min = Space.touch).padding(horizontal = Space.medium, vertical = Space.small),
                        horizontalArrangement = Arrangement.spacedBy(Space.small),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(stringResource(target.title), style = MaterialTheme.typography.bodyMedium)
                            Text(
                                current?.rgbHex() ?: stringResource(R.string.thread_style_default),
                                style = if (current == null) MaterialTheme.typography.labelSmall
                                else MaterialTheme.typography.labelSmall.copy(textDirection = TextDirection.Ltr),
                                color = colors.onSurfaceVariant,
                            )
                        }
                        current?.let { ColorSwatch(Color(it)) }
                        Icon(
                            painterResource(R.drawable.ic_arrow_forward), contentDescription = null,
                            modifier = Modifier.size(18.dp), tint = colors.onSurfaceVariant,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun LayoutOptions(style: ConversationStyle, defaultScale: Float, enabled: Boolean, update: (ConversationStyle) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        StyleGroupHeading(R.string.thread_style_theme)
        FlowRow(
            modifier = Modifier.fillMaxWidth().selectableGroup(),
            maxItemsInEachRow = 2,
            horizontalArrangement = Arrangement.spacedBy(Space.small),
            verticalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            for (theme in ThreadTheme.entries) {
                StyleTile(
                    theme.label(), style.theme == theme, enabled, Modifier.weight(1f).fillMaxRowHeight(),
                    onClick = { update(style.copy(theme = theme)) },
                ) { MiniConversation(theme) }
            }
        }
    }
    StyleGroup(R.string.thread_style_message_layout) {
        StyleChoice(style.appearance, enabled) { update(style.copy(appearance = it)) }
        StyleSlider(R.string.thread_style_radius, style.radius.toFloat(), 0f..32f, enabled) { update(style.copy(radius = it.roundToInt())) }
        StyleSlider(R.string.thread_style_spacing, style.spacing.toFloat(), 4f..28f, enabled) { update(style.copy(spacing = it.roundToInt())) }
        StyleSlider(
            R.string.thread_style_font, style.textScale ?: defaultScale, messageTextScaleRange, enabled, percent = true,
        ) { update(style.copy(textScale = it)) }
        if (style.textScale != null) {
            TextButton(
                onClick = { update(style.copy(textScale = null)) },
                enabled = enabled,
                modifier = Modifier.heightIn(min = Space.touch),
            ) { Text(stringResource(R.string.sms_thread_reset_text)) }
        }
    }
}

@Composable
private fun StyleGroup(@StringRes title: Int, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
        StyleGroupHeading(title)
        AppPanel {
            Column(Modifier.padding(Space.medium), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                content()
            }
        }
    }
}

@Composable
private fun StyleGroupHeading(@StringRes title: Int) {
    Text(
        stringResource(title),
        modifier = Modifier.padding(horizontal = Space.tiny).semantics { heading() },
        style = MaterialTheme.typography.titleMedium,
    )
}

@Composable
private fun StyleChoice(selected: ThreadAppearance, enabled: Boolean, onSelect: (ThreadAppearance) -> Unit) {
    var open by rememberSaveable { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Box {
        Surface(
            onClick = { open = true },
            enabled = enabled,
            shape = MaterialTheme.shapes.small,
            color = colors.surfaceContainerHigh,
            contentColor = colors.onSurface,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Row(
                Modifier.heightIn(min = Space.touch).padding(horizontal = Space.compact, vertical = Space.small),
                horizontalArrangement = Arrangement.spacedBy(Space.small),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(Modifier.weight(1f)) {
                    Text(stringResource(R.string.thread_style_preset), style = MaterialTheme.typography.labelLarge)
                    Text(
                        stringResource(selected.label()),
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                }
                Icon(painterResource(R.drawable.ic_chevron_down), contentDescription = null, modifier = Modifier.size(18.dp))
            }
        }
        AppDropdownMenu(open && enabled, onDismissRequest = { open = false }) {
            for (option in ThreadAppearance.entries) {
                DropdownMenuItem(
                    text = { Text(stringResource(option.label())) },
                    trailingIcon = if (selected == option) {
                        { Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(18.dp)) }
                    } else null,
                    onClick = {
                        open = false
                        onSelect(option)
                    },
                )
            }
        }
    }
}

@Composable
private fun StyleSlider(
    @StringRes label: Int,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    enabled: Boolean,
    steps: Int = 0,
    percent: Boolean = false,
    change: (Float) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val number = localizedNumber((value * if (percent) 100 else 1).roundToInt())
    val description = stringResource(label)
    Column {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(Space.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(description, Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
            Surface(
                shape = MaterialTheme.shapes.extraSmall,
                color = colors.surfaceContainerHigh,
                contentColor = colors.onSurface,
            ) {
                Text(
                    if (percent) stringResource(R.string.thread_style_percent, number) else number,
                    modifier = Modifier.padding(horizontal = Space.small, vertical = Space.tiny),
                    style = MaterialTheme.typography.labelMedium,
                )
            }
        }
        Slider(
            value, change, valueRange = range, steps = steps, enabled = enabled,
            modifier = Modifier.semantics { contentDescription = description },
        )
    }
}

private val styleSwatches = listOf(0x171C26, 0x34446B, 0x1C6157, 0x613451, 0x893C35, 0xB37A41, 0xD6E4E1, 0xFFFFFF)
private val rgbHex = Regex("[0-9A-Fa-f]{6}")

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun StyleColorSheet(target: ColorTarget, initial: Int?, onDismiss: () -> Unit, onApply: (Int?) -> Unit) {
    var hex by rememberSaveable(target) { mutableStateOf(initial?.rgbHex().orEmpty()) }
    val parsed = hex.removePrefix("#").takeIf(rgbHex::matches)?.toIntOrNull(16)?.or(0xff000000.toInt())
    val invalid = hex.isNotEmpty() && parsed == null
    val colors = MaterialTheme.colorScheme
    SlidingSheet(onDismiss, maxWidth = 480.dp, showDragHandle = true) { enabled, dismissThen ->
        val focus = LocalFocusManager.current
        val close = {
            focus.clearFocus()
            dismissThen {}
        }
        val apply: (Int?) -> Unit = { color ->
            focus.clearFocus()
            dismissThen { onApply(color) }
        }
        SheetHeader(target.title, onClose = close, enabled = enabled)
        Column(
            Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())
                .padding(start = Space.medium, end = Space.medium, bottom = Space.medium),
            verticalArrangement = Arrangement.spacedBy(Space.medium),
        ) {
            val preview = parsed ?: initial
            val previewColor = preview?.let(::Color) ?: colors.surfaceContainerHigh
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.large,
                color = previewColor,
                contentColor = if (preview == null) colors.onSurface else readableColor(previewColor),
                border = BorderStroke(1.dp, colors.outlineVariant),
            ) {
                Column(Modifier.padding(Space.medium), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
                    Text(stringResource(R.string.thread_style_color_preview), style = MaterialTheme.typography.labelMedium)
                    Text(
                        preview?.rgbHex() ?: stringResource(R.string.thread_style_default),
                        style = if (preview == null) MaterialTheme.typography.titleLarge
                        else MaterialTheme.typography.titleLarge.copy(textDirection = TextDirection.Ltr),
                    )
                }
            }
            Column(verticalArrangement = Arrangement.spacedBy(Space.small)) {
                StyleGroupHeading(R.string.thread_style_palette_presets)
                FlowRow(
                    modifier = Modifier.fillMaxWidth().selectableGroup(),
                    horizontalArrangement = Arrangement.spacedBy(Space.small),
                    verticalArrangement = Arrangement.spacedBy(Space.small),
                ) {
                    for (preset in styleSwatches) {
                        val color = preset or 0xff000000.toInt()
                        val label = color.rgbHex()
                        Surface(
                            modifier = Modifier.size(Space.touch).clip(CircleShape)
                                .selectable(parsed == color, enabled = enabled, role = Role.RadioButton) { hex = label }
                                .semantics { contentDescription = label },
                            shape = CircleShape,
                            color = Color(color),
                            contentColor = readableColor(Color(color)),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            if (parsed == color) Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                                Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
            }
            OutlinedTextField(
                hex, { hex = it.take(7) }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                enabled = enabled,
                label = { Text(stringResource(R.string.thread_style_hex)) },
                textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = TextDirection.Ltr),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Ascii, imeAction = ImeAction.Done),
                isError = invalid,
                supportingText = if (invalid) {
                    { Text(stringResource(R.string.thread_style_hex_error)) }
                } else null,
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(start = Space.medium, end = Space.medium, bottom = Space.medium),
            horizontalArrangement = Arrangement.spacedBy(Space.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = { parsed?.let(apply) },
                enabled = enabled && parsed != null,
                modifier = Modifier.weight(1f).heightIn(min = Space.touch),
                shape = MaterialTheme.shapes.medium,
                colors = primaryButtonColors(),
            ) { Text(stringResource(R.string.sms_thread_apply)) }
            TextButton(
                onClick = { apply(null) },
                enabled = enabled,
                modifier = Modifier.heightIn(min = Space.touch),
            ) { Text(stringResource(R.string.thread_style_default)) }
        }
    }
}

@Composable
private fun ColorSwatch(color: Color) {
    Surface(
        Modifier.size(Space.large), color = color, shape = CircleShape,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {}
}

private fun Int.rgbHex() = String.format(Locale.ROOT, "#%06X", this and 0xffffff)

internal fun ConversationStyle.color(target: ColorTarget) = when (target) {
    ColorTarget.Background -> background
    ColorTarget.Incoming -> incoming
    ColorTarget.Outgoing -> outgoing
    ColorTarget.IncomingText -> incomingText
    ColorTarget.OutgoingText -> outgoingText
    ColorTarget.Header -> header
    ColorTarget.Composer -> composer
}

internal fun ConversationStyle.withColor(target: ColorTarget, color: Int?) = when (target) {
    ColorTarget.Background -> withBackground(color)
    ColorTarget.Incoming -> copy(incoming = color)
    ColorTarget.Outgoing -> copy(outgoing = color)
    ColorTarget.IncomingText -> copy(incomingText = color)
    ColorTarget.OutgoingText -> copy(outgoingText = color)
    ColorTarget.Header -> copy(header = color)
    ColorTarget.Composer -> copy(composer = color)
}

@StringRes
private fun ThreadTheme.label(): Int = when (this) {
    ThreadTheme.App -> R.string.sms_thread_appearance_default
    ThreadTheme.Light -> R.string.theme_light
    ThreadTheme.Dark -> R.string.theme_dark
    ThreadTheme.Amoled -> R.string.theme_amoled
}

@StringRes
private fun ThreadAppearance.label(): Int = when (this) {
    ThreadAppearance.Default -> R.string.thread_style_default
    ThreadAppearance.Calm -> R.string.sms_thread_appearance_calm
    ThreadAppearance.Contrast -> R.string.sms_thread_appearance_contrast
}
