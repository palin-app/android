package org.persiansms.app.feature.sms

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.Saver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.persiansms.app.R
import org.persiansms.app.data.AppLanguage
import org.persiansms.app.data.ConversationStyle
import org.persiansms.app.data.ConversationWallpapers
import org.persiansms.app.data.ThreadAppearance
import org.persiansms.app.data.ThreadTheme
import org.persiansms.app.data.messageTextScaleRange
import org.persiansms.app.design.AppAlertDialog
import org.persiansms.app.design.AppDropdownMenu
import org.persiansms.app.design.AppPanel
import org.persiansms.app.design.AppPanelDivider
import org.persiansms.app.design.LocalAppDarkTheme
import org.persiansms.app.design.LocalAppLocale
import org.persiansms.app.design.PageToolbar
import org.persiansms.app.design.Space
import org.persiansms.app.design.chatPalette
import org.persiansms.app.design.primaryButtonColors
import java.util.Locale
import kotlin.math.roundToInt

private val styleSaver = Saver<ConversationStyle, String>(
    save = { it.json().toString() },
    restore = { runCatching { ConversationStyle.read(JSONObject(it)) }.getOrNull() },
)

private enum class StyleSection(@StringRes val title: Int) {
    Wallpaper(R.string.thread_style_wallpaper), Colors(R.string.thread_style_colors), Layout(R.string.thread_style_layout),
}

private enum class ColorTarget(@StringRes val title: Int) {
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
internal fun ThreadCustomizationScreen(
    @StringRes title: Int,
    savedStyle: ConversationStyle?,
    globalStyle: ConversationStyle?,
    defaultScale: Float,
    saving: Boolean,
    saveFailed: Boolean,
    onSave: (ConversationStyle?) -> Unit,
    onClose: (String?) -> Unit,
    active: Boolean = true,
) {
    val context = LocalContext.current
    val wallpapers = remember(context) { ConversationWallpapers.get(context) }
    val scope = rememberCoroutineScope()
    var draft by rememberSaveable(stateSaver = styleSaver) { mutableStateOf(savedStyle ?: globalStyle ?: ConversationStyle()) }
    var inherit by rememberSaveable { mutableStateOf(savedStyle == null && globalStyle != null) }
    var section by rememberSaveable { mutableStateOf(StyleSection.Wallpaper) }
    var colorTarget by rememberSaveable { mutableStateOf<ColorTarget?>(null) }
    var importing by remember { mutableStateOf(false) }
    var importFailed by remember { mutableStateOf(false) }
    val enabled = !importing && !saving

    fun currentStyle() = if (inherit) globalStyle ?: draft else draft
    val style = currentStyle()

    fun update(next: ConversationStyle, useGlobal: Boolean = false) {
        val old = draft.photo
        draft = next
        inherit = useGlobal
        if (old != null && old != next.photo) scope.launch { wallpapers.discardDraft(old) }
    }

    val close = {
        if (!saving) onClose(draft.photo)
    }
    BackHandler(enabled = active, onBack = close)
    val picker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
        if (uri != null && !importing) scope.launch {
            importing = true
            importFailed = false
            try {
                val photo = wallpapers.import(uri)
                update(currentStyle().copy(photo = photo, background = null, zoom = 1f, cropX = 0f, cropY = 0f))
            } catch (error: Exception) {
                if (error is CancellationException) throw error
                importFailed = true
            } finally {
                importing = false
            }
        }
    }
    val choosePhoto: () -> Unit = {
        try {
            picker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        } catch (_: RuntimeException) {
            importFailed = true
        }
    }

    Column(Modifier.fillMaxSize()) {
        PageToolbar(title, onBack = close)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val wide = maxWidth >= 640.dp
            val availableHeight = maxHeight
            val crop = section == StyleSection.Wallpaper && style.photo != null && enabled
            val editCrop: (Float, Float, Float) -> Unit = { zoom, x, y ->
                val current = currentStyle()
                update(current.copy(
                    zoom = (current.zoom * zoom).coerceIn(1f, 3f),
                    cropX = (current.cropX - x).coerceIn(-1f, 1f),
                    cropY = (current.cropY - y).coerceIn(-1f, 1f),
                ))
            }
            val controls: @Composable (Modifier) -> Unit = { modifier ->
                Column(modifier, verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), modifier = Modifier.selectableGroup()) {
                        for (item in StyleSection.entries) {
                            FilterChip(
                                selected = section == item,
                                onClick = { section = item },
                                label = { Text(stringResource(item.title)) },
                            )
                        }
                    }
                    if (importing) LinearProgressIndicator(Modifier.fillMaxWidth())
                    val scroll = rememberScrollState()
                    Column(
                        Modifier.weight(1f).fillMaxWidth().verticalScroll(scroll).padding(bottom = Space.small),
                        verticalArrangement = Arrangement.spacedBy(Space.medium),
                    ) {
                        when (section) {
                            StyleSection.Wallpaper -> WallpaperOptions(style, enabled, choosePhoto, { colorTarget = ColorTarget.Background }) { update(it) }
                            StyleSection.Colors -> ColorOptions(style, enabled) { colorTarget = it }
                            StyleSection.Layout -> LayoutOptions(style, defaultScale, enabled) { update(it) }
                        }
                    }
                }
            }
            if (wide) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Space.medium)) {
                    StylePreview(
                        style, defaultScale, crop, editCrop,
                        Modifier.weight(1f).height(minOf(324.dp, availableHeight)),
                    )
                    controls(Modifier.weight(1f))
                }
            } else {
                val previewHeight = (availableHeight * 0.48f).coerceIn(112.dp, 238.dp)
                Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
                    StylePreview(style, defaultScale, crop, editCrop, Modifier.fillMaxWidth().height(previewHeight))
                    controls(Modifier.weight(1f))
                }
            }
        }
        if (importFailed || saveFailed) {
            Text(
                stringResource(if (importFailed) R.string.thread_style_photo_error else R.string.settings_write_error),
                Modifier.padding(vertical = Space.tiny), color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall,
            )
        }
        HorizontalDivider()
        FlowRow(
            Modifier.fillMaxWidth().padding(vertical = Space.tiny),
            horizontalArrangement = Arrangement.spacedBy(Space.tiny, Alignment.End),
            itemVerticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(
                onClick = {
                    update(globalStyle ?: ConversationStyle(), useGlobal = globalStyle != null)
                    importFailed = false
                },
                enabled = enabled && !inherit,
            ) {
                Text(stringResource(if (globalStyle == null) R.string.thread_style_reset else R.string.thread_style_restore_global))
            }
            TextButton(onClick = close, enabled = !saving) { Text(stringResource(R.string.sms_cancel_send)) }
            val styleToSave = draft.takeUnless { inherit }
            Button(
                onClick = { onSave(styleToSave) },
                enabled = enabled && styleToSave != savedStyle,
                colors = primaryButtonColors(),
            ) {
                Text(stringResource(if (saving) R.string.thread_style_saving else R.string.thread_style_save))
            }
        }
    }
    colorTarget?.let { target ->
        StyleColorDialog(target, style.color(target), onDismiss = { colorTarget = null }) { color ->
            update(currentStyle().withColor(target, color))
            colorTarget = null
        }
    }
}

@Composable
private fun StylePreview(
    style: ConversationStyle, defaultScale: Float, crop: Boolean,
    onCrop: (Float, Float, Float) -> Unit, modifier: Modifier,
) {
    val latestCrop by rememberUpdatedState(onCrop)
    ConversationTheme(style.theme) {
        val palette = chatPalette()
        val colors = MaterialTheme.colorScheme
        val base = conversationBackground(style.theme, LocalAppDarkTheme.current)
        val background = style.background?.let(::Color) ?: when (style.appearance) {
            ThreadAppearance.Default -> base
            ThreadAppearance.Calm -> colors.surfaceContainerLow
            ThreadAppearance.Contrast -> colors.surfaceContainer
        }
        Surface(
            modifier = modifier,
            color = base,
            contentColor = colors.onBackground,
            shape = MaterialTheme.shapes.extraLarge,
            border = BorderStroke(1.dp, colors.outlineVariant),
        ) {
            Column(Modifier.clipToBounds()) {
                ConversationHeaderColor(style.header) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = Space.compact, vertical = Space.tiny),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.small),
                    ) {
                        Icon(painterResource(R.drawable.ic_person), null, Modifier.size(18.dp))
                        Text(
                            stringResource(R.string.thread_style_preview), Modifier.weight(1f).semantics { heading() },
                            style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        Icon(painterResource(R.drawable.ic_more), null, Modifier.size(16.dp))
                    }
                }
                Box(
                    Modifier.weight(1f).fillMaxWidth().clipToBounds().background(background)
                        .then(if (!crop) Modifier else Modifier.pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                latestCrop(zoom, 2 * pan.x / size.width.coerceAtLeast(1), 2 * pan.y / size.height.coerceAtLeast(1))
                            }
                        }),
                ) {
                    ConversationWallpaper(style, Modifier.matchParentSize(), preview = true)
                    val incomingOnStart = LocalAppLocale.current.language != AppLanguage.Persian.tag
                    Column(
                        Modifier.fillMaxSize().padding(horizontal = Space.compact, vertical = Space.tiny)
                            .verticalScroll(rememberScrollState(), enabled = !crop),
                        verticalArrangement = Arrangement.spacedBy(style.spacing.dp, Alignment.CenterVertically),
                    ) {
                        for (incoming in listOf(true, false)) {
                            val leading = incoming == incomingOnStart
                            val bubble = conversationBubbleColors(style, incoming)
                            Surface(
                                Modifier.align(if (leading) Alignment.Start else Alignment.End),
                                shape = messageBubbleShape(leading, style.radius),
                                color = bubble.background,
                                contentColor = bubble.content,
                            ) {
                                SmsBubbleText(
                                    AnnotatedString(stringResource(
                                        if (incoming) R.string.thread_style_preview_received else R.string.thread_style_preview_sent,
                                    )),
                                    style.textScale ?: defaultScale,
                                    Modifier.padding(horizontal = Space.compact, vertical = Space.tiny),
                                )
                            }
                        }
                    }
                }
                val composer = style.composer?.let(::Color) ?: palette.composer
                Surface(
                    Modifier.fillMaxWidth().padding(horizontal = Space.small, vertical = Space.tiny),
                    shape = MaterialTheme.shapes.medium, color = composer, contentColor = readableColor(composer),
                ) {
                    Row(
                        Modifier.padding(horizontal = Space.compact, vertical = Space.tiny),
                        horizontalArrangement = Arrangement.spacedBy(Space.small), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.sms_body_label), Modifier.weight(1f), maxLines = 1,
                            overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall,
                        )
                        Icon(painterResource(R.drawable.ic_send), null, Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun WallpaperOptions(
    style: ConversationStyle, enabled: Boolean, photo: () -> Unit, solid: () -> Unit,
    update: (ConversationStyle) -> Unit,
) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.small), modifier = Modifier.selectableGroup()) {
        FilterChip(
            selected = style.photo == null && style.background == null,
            onClick = { update(style.withBackground()) }, enabled = enabled,
            label = { Text(stringResource(R.string.thread_style_default)) },
        )
        FilterChip(
            selected = style.background != null, onClick = solid, enabled = enabled,
            label = { Text(stringResource(R.string.thread_style_solid)) },
        )
        FilterChip(
            selected = style.photo != null, onClick = photo, enabled = enabled,
            label = { Text(stringResource(if (style.photo == null) R.string.thread_style_gallery else R.string.thread_style_replace_photo)) },
        )
    }
    if (style.photo != null) {
        AppPanel {
            Column(Modifier.padding(Space.medium)) {
                Text(stringResource(R.string.thread_style_crop_hint), style = MaterialTheme.typography.bodySmall)
                StyleSlider(R.string.thread_style_zoom, style.zoom, 1f..3f, enabled, percent = true) { update(style.copy(zoom = it)) }
                StyleSlider(R.string.thread_style_horizontal, style.cropX, -1f..1f, enabled, percent = true) { update(style.copy(cropX = it)) }
                StyleSlider(R.string.thread_style_vertical, style.cropY, -1f..1f, enabled, percent = true) { update(style.copy(cropY = it)) }
                HorizontalDivider()
                StyleSlider(R.string.thread_style_blur, style.blur.toFloat(), 0f..6f, enabled, steps = 5) { update(style.copy(blur = it.roundToInt())) }
                StyleSlider(R.string.thread_style_brightness, style.brightness, 0.55f..1.45f, enabled, percent = true) { update(style.copy(brightness = it)) }
                StyleSlider(R.string.thread_style_dim, style.dim, 0f..0.8f, enabled, percent = true) { update(style.copy(dim = it)) }
            }
        }
    }
}

@Composable
private fun ColorOptions(style: ConversationStyle, enabled: Boolean, select: (ColorTarget) -> Unit) {
    AppPanel {
        for (target in ColorTarget.entries.drop(1)) {
            if (target != ColorTarget.Incoming) AppPanelDivider()
            val current = style.color(target)
            Surface(
                onClick = { select(target) }, enabled = enabled, color = Color.Transparent,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    Modifier.heightIn(min = Space.touch).padding(horizontal = Space.medium, vertical = Space.small),
                    horizontalArrangement = Arrangement.spacedBy(Space.compact), verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(stringResource(target.title), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
                    if (current == null) {
                        Text(stringResource(R.string.thread_style_default), style = MaterialTheme.typography.labelMedium)
                    } else ColorSwatch(Color(current))
                    Icon(painterResource(R.drawable.ic_arrow_forward), null, Modifier.size(18.dp))
                }
            }
        }
    }
    Text(
        stringResource(R.string.thread_style_contrast_hint), style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}

@Composable
private fun LayoutOptions(style: ConversationStyle, defaultScale: Float, enabled: Boolean, update: (ConversationStyle) -> Unit) {
    AppPanel {
        Column(Modifier.padding(Space.medium), verticalArrangement = Arrangement.spacedBy(Space.small)) {
            StyleChoice(
                R.string.thread_style_theme, style.theme.label(), ThreadTheme.entries, { it.label() }, enabled,
            ) { update(style.copy(theme = it)) }
            StyleChoice(
                R.string.thread_style_preset, style.appearance.label(), ThreadAppearance.entries, { it.label() }, enabled,
            ) { update(style.copy(appearance = it)) }
            HorizontalDivider()
            StyleSlider(R.string.thread_style_radius, style.radius.toFloat(), 0f..32f, enabled) { update(style.copy(radius = it.roundToInt())) }
            StyleSlider(R.string.thread_style_spacing, style.spacing.toFloat(), 4f..28f, enabled) { update(style.copy(spacing = it.roundToInt())) }
            StyleSlider(
                R.string.thread_style_font, style.textScale ?: defaultScale, messageTextScaleRange, enabled, percent = true,
            ) { update(style.copy(textScale = it)) }
            TextButton(onClick = { update(style.copy(textScale = null)) }, enabled = enabled && style.textScale != null) {
                Text(stringResource(R.string.sms_thread_reset_text))
            }
        }
    }
}

@Composable
private fun <T> StyleChoice(
    @StringRes label: Int, @StringRes selected: Int, options: List<T>, labelFor: (T) -> Int,
    enabled: Boolean, onSelect: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(Space.small)) {
        Text(stringResource(label), Modifier.weight(1f), style = MaterialTheme.typography.bodyLarge)
        Box {
            OutlinedButton(onClick = { open = true }, enabled = enabled) { Text(stringResource(selected)) }
            AppDropdownMenu(open, onDismissRequest = { open = false }) {
                for (option in options) DropdownMenuItem(
                    text = { Text(stringResource(labelFor(option))) },
                    onClick = { open = false; onSelect(option) },
                )
            }
        }
    }
}

@Composable
private fun StyleSlider(
    @StringRes label: Int, value: Float, range: ClosedFloatingPointRange<Float>, enabled: Boolean,
    steps: Int = 0, percent: Boolean = false, change: (Float) -> Unit,
) {
    val number = localizedNumber((value * if (percent) 100 else 1).roundToInt())
    val description = stringResource(label)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(description, style = MaterialTheme.typography.labelLarge)
        Text(if (percent) stringResource(R.string.thread_style_percent, number) else number,
            style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
    Slider(
        value, change, valueRange = range, steps = steps, enabled = enabled,
        modifier = Modifier.semantics { contentDescription = description },
    )
}

private val styleSwatches = listOf(0x171C26, 0x34446B, 0x1C6157, 0x613451, 0x893C35, 0xB37A41, 0xD6E4E1, 0xFFFFFF)
private val rgbHex = Regex("[0-9A-Fa-f]{6}")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun StyleColorDialog(target: ColorTarget, initial: Int?, onDismiss: () -> Unit, onApply: (Int?) -> Unit) {
    var hex by rememberSaveable(target) { mutableStateOf(initial?.rgbHex().orEmpty()) }
    val parsed = hex.removePrefix("#").takeIf(rgbHex::matches)?.toIntOrNull(16)?.or(0xff000000.toInt())
    AppAlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(stringResource(target.title)) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(Space.tiny), verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
                    for (preset in styleSwatches) {
                        val color = preset or 0xff000000.toInt()
                        Surface(
                            onClick = { hex = color.rgbHex() }, modifier = Modifier.size(Space.touch)
                                .semantics { contentDescription = color.rgbHex() },
                            shape = CircleShape, color = Color(color), contentColor = readableColor(Color(color)),
                            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
                        ) {
                            if (parsed == color) Box(contentAlignment = Alignment.Center) {
                                Icon(painterResource(R.drawable.ic_check), null, Modifier.size(20.dp))
                            }
                        }
                    }
                }
                OutlinedTextField(
                    hex, { hex = it.take(7) }, modifier = Modifier.fillMaxWidth(), singleLine = true,
                    label = { Text(stringResource(R.string.thread_style_hex)) },
                    textStyle = MaterialTheme.typography.bodyLarge.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr),
                    leadingIcon = { parsed?.let { ColorSwatch(Color(it)) } },
                    isError = hex.isNotEmpty() && parsed == null,
                )
                TextButton(onClick = { onApply(null) }) { Text(stringResource(R.string.thread_style_default)) }
            }
        },
        confirmButton = {
            TextButton(onClick = { onApply(parsed) }, enabled = parsed != null) { Text(stringResource(R.string.sms_thread_apply)) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text(stringResource(R.string.sms_cancel_send)) } },
    )
}

@Composable
private fun ColorSwatch(color: Color) {
    Surface(
        Modifier.size(Space.large), color = color, shape = CircleShape,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant),
    ) {}
}

private fun Int.rgbHex() = String.format(Locale.ROOT, "#%06X", this and 0xffffff)

private fun ConversationStyle.color(target: ColorTarget) = when (target) {
    ColorTarget.Background -> background
    ColorTarget.Incoming -> incoming
    ColorTarget.Outgoing -> outgoing
    ColorTarget.IncomingText -> incomingText
    ColorTarget.OutgoingText -> outgoingText
    ColorTarget.Header -> header
    ColorTarget.Composer -> composer
}

private fun ConversationStyle.withColor(target: ColorTarget, color: Int?) = when (target) {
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
