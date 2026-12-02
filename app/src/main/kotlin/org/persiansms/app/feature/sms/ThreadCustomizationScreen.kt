package org.persiansms.app.feature.sms

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.DrawableRes
import androidx.annotation.StringRes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import org.json.JSONObject
import org.persiansms.app.R
import org.persiansms.app.data.AppLanguage
import org.persiansms.app.data.ConversationStyle
import org.persiansms.app.data.ConversationWallpapers
import org.persiansms.app.data.ThreadAppearance
import org.persiansms.app.design.AppPanel
import org.persiansms.app.design.LocalAppDarkTheme
import org.persiansms.app.design.LocalAppLocale
import org.persiansms.app.design.PageToolbar
import org.persiansms.app.design.Space
import org.persiansms.app.design.chatPalette
import org.persiansms.app.design.primaryButtonColors

private val styleSaver = Saver<ConversationStyle, String>(
    save = { it.json().toString() },
    restore = { runCatching { ConversationStyle.read(JSONObject(it)) }.getOrNull() },
)

private enum class StyleSection(@StringRes val title: Int, @DrawableRes val icon: Int) {
    Wallpaper(R.string.thread_style_wallpaper, R.drawable.ic_image),
    Colors(R.string.thread_style_colors, R.drawable.ic_palette),
    Layout(R.string.thread_style_layout, R.drawable.ic_thread_appearance),
}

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
    var cropping by rememberSaveable { mutableStateOf(false) }
    var saveRequested by rememberSaveable { mutableStateOf(false) }
    var importing by remember { mutableStateOf(false) }
    var importFailed by remember { mutableStateOf(false) }
    val enabled = !importing && !saving

    fun currentStyle() = if (inherit) globalStyle ?: draft else draft
    val style = currentStyle()
    val styleToSave = draft.takeUnless { inherit }
    val hasChanges = styleToSave != savedStyle
    val canCrop = section == StyleSection.Wallpaper && style.photo != null
    val resetLabel = if (globalStyle == null) R.string.thread_style_reset else R.string.thread_style_restore_global

    fun update(next: ConversationStyle, useGlobal: Boolean = false) {
        if (!useGlobal && next == currentStyle()) return
        val old = draft.photo
        draft = next
        inherit = useGlobal
        saveRequested = false
        if (old != next.photo) {
            cropping = false
            if (old != null) scope.launch { wallpapers.discardDraft(old) }
        }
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

    val controlScroll = rememberSaveableStateHolder()
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(Space.small)) {
        PageToolbar(title, onBack = close)
        BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
            val regularText = LocalDensity.current.fontScale <= 1.35f
            val split = regularText && maxWidth >= 560.dp && maxHeight >= 264.dp
            val pinPreview = split || regularText && maxHeight >= 400.dp
            val previewHeight = if (split) (maxHeight - 108.dp).coerceIn(128.dp, 192.dp) else 120.dp
            val preview: @Composable (Modifier) -> Unit = { modifier ->
                StylePreview(
                    style = style,
                    defaultScale = defaultScale,
                    messageAreaHeight = previewHeight,
                    crop = cropping && canCrop && enabled,
                    cropEnabled = canCrop && enabled,
                    onToggleCrop = { cropping = !cropping },
                    onCrop = { zoom, x, y ->
                        val current = currentStyle()
                        update(current.copy(
                            zoom = (current.zoom * zoom).coerceIn(1f, 3f),
                            cropX = (current.cropX - x).coerceIn(-1f, 1f),
                            cropY = (current.cropY - y).coerceIn(-1f, 1f),
                        ))
                    },
                    modifier = modifier,
                )
            }
            val controls: @Composable () -> Unit = {
                StyleSectionTabs(section) {
                    if (section != it) {
                        section = it
                        cropping = false
                    }
                }
                controlScroll.SaveableStateProvider(section.name) {
                    Column(
                        Modifier.fillMaxWidth()
                            .then(if (pinPreview) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                            .padding(bottom = Space.small),
                        verticalArrangement = Arrangement.spacedBy(Space.medium),
                    ) {
                        when (section) {
                            StyleSection.Wallpaper -> WallpaperOptions(
                                style, enabled, importing, importFailed, choosePhoto, { colorTarget = ColorTarget.Background },
                            ) { update(it) }
                            StyleSection.Colors -> ColorOptions(style, enabled) { colorTarget = it }
                            StyleSection.Layout -> LayoutOptions(style, defaultScale, enabled) { update(it) }
                        }
                        AppearanceScope(
                            global = globalStyle == null,
                            inherit = inherit,
                            resetLabel = resetLabel,
                            resetEnabled = enabled && !inherit && (globalStyle != null || style != ConversationStyle()),
                        ) {
                            update(globalStyle ?: ConversationStyle(), useGlobal = globalStyle != null)
                            importFailed = false
                        }
                    }
                }
            }
            if (split) {
                Row(Modifier.fillMaxSize(), horizontalArrangement = Arrangement.spacedBy(Space.medium)) {
                    preview(Modifier.weight(1f))
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(Space.compact)) { controls() }
                }
            } else {
                val scroll = if (pinPreview) Modifier else Modifier.verticalScroll(rememberScrollState())
                Column(Modifier.fillMaxSize().then(scroll), verticalArrangement = Arrangement.spacedBy(Space.compact)) {
                    preview(Modifier.fillMaxWidth())
                    controls()
                }
            }
        }
        StyleFooter(
            saveEnabled = enabled && hasChanges,
            saving = saving,
            saved = saveRequested && !saving && !saveFailed && !hasChanges,
            failed = saveFailed,
            onClose = close,
        ) {
            saveRequested = true
            onSave(styleToSave)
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
private fun StyleSectionTabs(selected: StyleSection, onSelect: (StyleSection) -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        color = colors.surfaceContainerLow,
    ) {
        Row(
            Modifier.selectableGroup().padding(Space.tiny),
            horizontalArrangement = Arrangement.spacedBy(Space.tiny),
        ) {
            for (section in StyleSection.entries) {
                val current = selected == section
                val shape = MaterialTheme.shapes.medium
                Surface(
                    modifier = Modifier.weight(1f).clip(shape).selectable(current, role = Role.Tab) { onSelect(section) },
                    shape = shape,
                    color = if (current) colors.primaryContainer else Color.Transparent,
                    contentColor = if (current) colors.onPrimaryContainer else colors.onSurfaceVariant,
                ) {
                    Column(
                        Modifier.heightIn(min = Space.touch).padding(Space.small),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(Space.tiny, Alignment.CenterVertically),
                    ) {
                        Icon(painterResource(section.icon), contentDescription = null, modifier = Modifier.size(18.dp))
                        Text(stringResource(section.title), style = MaterialTheme.typography.labelMedium, textAlign = TextAlign.Center)
                    }
                }
            }
        }
    }
}

@Composable
private fun AppearanceScope(
    global: Boolean,
    inherit: Boolean,
    @StringRes resetLabel: Int,
    resetEnabled: Boolean,
    onReset: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    AppPanel {
        Row(
            Modifier.padding(start = Space.medium, end = Space.medium, top = Space.compact),
            horizontalArrangement = Arrangement.spacedBy(Space.small),
        ) {
            Icon(
                painterResource(if (global || inherit) R.drawable.ic_people else R.drawable.ic_chat_tab),
                contentDescription = null,
                modifier = Modifier.padding(top = Space.tiny).size(18.dp),
                tint = colors.onSurfaceVariant,
            )
            Text(
                stringResource(when {
                    global -> R.string.thread_style_scope_global
                    inherit -> R.string.thread_style_scope_inherited
                    else -> R.string.thread_style_scope_thread
                }),
                modifier = Modifier.weight(1f),
                style = MaterialTheme.typography.bodyMedium,
                color = colors.onSurfaceVariant,
            )
        }
        TextButton(
            onClick = onReset,
            enabled = resetEnabled,
            modifier = Modifier.padding(horizontal = Space.small).heightIn(min = Space.touch),
        ) {
            Icon(painterResource(R.drawable.ic_resend), contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(Space.small))
            Text(stringResource(resetLabel))
        }
    }
}

@Composable
private fun StyleFooter(
    saveEnabled: Boolean,
    saving: Boolean,
    saved: Boolean,
    failed: Boolean,
    onClose: () -> Unit,
    onSave: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    AppPanel {
        if (failed) {
            Text(
                stringResource(R.string.settings_write_error),
                modifier = Modifier.padding(start = Space.medium, end = Space.medium, top = Space.compact)
                    .semantics { liveRegion = LiveRegionMode.Polite },
                style = MaterialTheme.typography.bodySmall,
                color = colors.error,
            )
        }
        Row(
            Modifier.fillMaxWidth().padding(Space.small),
            horizontalArrangement = Arrangement.spacedBy(Space.small),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Button(
                onClick = onSave,
                enabled = saveEnabled,
                modifier = Modifier.weight(1f).heightIn(min = Space.touch),
                shape = MaterialTheme.shapes.medium,
                colors = primaryButtonColors(),
            ) {
                if (saving) {
                    CircularProgressIndicator(Modifier.size(18.dp), color = LocalContentColor.current, strokeWidth = 2.dp)
                } else {
                    Icon(painterResource(R.drawable.ic_check), contentDescription = null, modifier = Modifier.size(18.dp))
                }
                Spacer(Modifier.width(Space.small))
                Text(
                    stringResource(when {
                        saving -> R.string.thread_style_saving
                        saved -> R.string.thread_style_saved
                        else -> R.string.thread_style_save
                    }),
                    modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite },
                    textAlign = TextAlign.Center,
                )
            }
            TextButton(
                onClick = onClose,
                enabled = !saving,
                modifier = Modifier.heightIn(min = Space.touch),
            ) {
                Text(stringResource(R.string.sms_cancel_send))
            }
        }
    }
}

@Composable
private fun StylePreview(
    style: ConversationStyle,
    defaultScale: Float,
    messageAreaHeight: Dp,
    crop: Boolean,
    cropEnabled: Boolean,
    onToggleCrop: () -> Unit,
    onCrop: (Float, Float, Float) -> Unit,
    modifier: Modifier,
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
                        Modifier.fillMaxWidth().heightIn(min = Space.touch)
                            .padding(horizontal = Space.compact, vertical = Space.tiny),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(Space.small),
                    ) {
                        SmsAvatar(null, size = Space.large)
                        Text(
                            stringResource(R.string.thread_style_preview), Modifier.weight(1f).semantics { heading() },
                            style = MaterialTheme.typography.titleSmall,
                        )
                        if (cropEnabled) {
                            TextButton(
                                onClick = onToggleCrop,
                                modifier = Modifier.heightIn(min = Space.touch),
                                colors = ButtonDefaults.textButtonColors(contentColor = LocalContentColor.current),
                            ) {
                                Text(stringResource(if (crop) R.string.thread_style_crop_done else R.string.thread_style_crop))
                            }
                        }
                    }
                }
                Box(
                    Modifier.fillMaxWidth().height(messageAreaHeight).roundedMessagePane(style).clipToBounds().background(background)
                        .then(if (!crop) Modifier else Modifier.pointerInput(Unit) {
                            detectTransformGestures { _, pan, zoom, _ ->
                                latestCrop(zoom, 2 * pan.x / size.width.coerceAtLeast(1), 2 * pan.y / size.height.coerceAtLeast(1))
                            }
                        }),
                ) {
                    ConversationWallpaper(style, Modifier.matchParentSize(), preview = true)
                    val incomingOnStart = LocalAppLocale.current.language != AppLanguage.Persian.tag
                    Column(
                        Modifier.fillMaxSize().padding(horizontal = style.messageSideInset, vertical = Space.tiny)
                            .verticalScroll(rememberScrollState(), enabled = !crop),
                        verticalArrangement = Arrangement.spacedBy(style.spacing.dp, Alignment.CenterVertically),
                    ) {
                        repeat(2) { index ->
                            val incoming = index == 0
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
                    Modifier.fillMaxWidth().padding(Space.small),
                    shape = MaterialTheme.shapes.medium, color = composer, contentColor = readableColor(composer),
                ) {
                    Row(
                        Modifier.heightIn(min = Space.large).padding(horizontal = Space.compact, vertical = Space.tiny),
                        horizontalArrangement = Arrangement.spacedBy(Space.small), verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            stringResource(R.string.sms_body_label), Modifier.weight(1f),
                            style = MaterialTheme.typography.bodySmall,
                        )
                        Icon(painterResource(R.drawable.ic_send), null, Modifier.size(16.dp))
                    }
                }
            }
        }
    }
}
