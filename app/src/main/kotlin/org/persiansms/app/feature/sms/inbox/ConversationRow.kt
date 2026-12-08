package org.persiansms.app.feature.sms.inbox

import androidx.compose.animation.VectorConverter
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector4D
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.DividerDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.contentColorFor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.layout.Layout
import androidx.compose.ui.layout.MeasurePolicy
import androidx.compose.ui.layout.layout
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.constrainHeight
import androidx.compose.ui.unit.constrainWidth
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.persiansms.app.R
import org.persiansms.app.design.AppIconButton
import org.persiansms.app.design.AppMotion
import org.persiansms.app.design.LocalAppDarkTheme
import org.persiansms.app.design.Space
import org.persiansms.app.design.unreadBadgeColor
import org.persiansms.app.design.vazirmatn
import org.persiansms.app.feature.sms.InboxConversationMenu
import org.persiansms.app.feature.sms.SmsAction
import org.persiansms.app.feature.sms.SmsAvatar
import org.persiansms.app.feature.sms.SmsIdentity
import org.persiansms.app.feature.sms.SmsTextCache
import org.persiansms.app.feature.sms.inboxOverlayActive
import org.persiansms.app.feature.sms.inboxTarget
import org.persiansms.app.feature.sms.smsPreviewText
import org.persiansms.app.feature.sms.title
import org.persiansms.app.sms.SmsContact
import org.persiansms.app.sms.SmsConversation
import org.persiansms.app.sms.SmsMessageRow
import org.persiansms.app.sms.smsDisplayIdentity

internal data class ConversationRowStyles(val title: TextStyle, val phone: TextStyle, val date: TextStyle, val preview: TextStyle)

@Composable
internal fun conversationRowStyles(spam: Boolean): ConversationRowStyles {
    val type = MaterialTheme.typography
    return remember(type, spam) {
        val title = type.titleMedium.copy(
            fontSize = if (spam) 16.sp else 18.sp,
            lineHeight = 24.sp, fontWeight = FontWeight.SemiBold,
        )
        ConversationRowStyles(
            title, title.copy(textDirection = androidx.compose.ui.text.style.TextDirection.Ltr),
            if (spam) type.labelMedium else type.bodyMedium.copy(lineHeight = 20.sp),
            type.bodyMedium.copy(
                fontSize = 14.sp, lineHeight = 22.sp,
                fontWeight = if (spam) FontWeight.Normal else FontWeight.Light,
            ),
        )
    }
}

private val conversationSelectionSpec = tween<Color>(AppMotion.feedbackMillis, easing = AppMotion.standard)
private val conversationSectionShape = RoundedCornerShape(Space.gutter)
private val conversationSectionStartShape = RoundedCornerShape(topStart = Space.gutter, topEnd = Space.gutter)
private val conversationSectionEndShape = RoundedCornerShape(bottomStart = Space.gutter, bottomEnd = Space.gutter)

@Composable
internal fun ConversationRow(
    conversation: SmsConversation,
    contact: SmsContact?,
    textCache: SmsTextCache,
    date: String,
    startsSection: Boolean,
    endsSection: Boolean,
    sectionGap: Boolean,
    selecting: Boolean,
    checked: Boolean,
    muted: Boolean,
    blocked: Boolean?,
    folder: String?,
    actionsEnabled: Boolean,
    hasRole: Boolean,
    badgeLabel: (Int) -> String,
    styles: ConversationRowStyles,
    spam: Boolean,
    onAction: (SmsAction) -> Unit,
    modifier: Modifier = Modifier,
) {
    val row = conversation.latest
    var menuOpen by remember { mutableStateOf<Boolean?>(null) }
    val toggle = { onAction(SmsAction.SelectInboxThread(conversation.inboxTarget())) }
    val colors = MaterialTheme.colorScheme
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    val previewUsesVazirmatn = styles.preview.fontFamily == vazirmatn
    val shape = when {
        spam -> MaterialTheme.shapes.large
        startsSection && endsSection -> conversationSectionShape
        startsSection -> conversationSectionStartShape
        endsSection -> conversationSectionEndShape
        else -> RectangleShape
    }
    val baseColor = colors.surfaceContainerLow
    val selectedColor = colors.secondaryContainer
    val animation = remember(baseColor, selectedColor) { mutableStateOf<Animatable<Color, AnimationVector4D>?>(null) }
    if (checked || animation.value != null) {
        LaunchedEffect(checked, animation) {
            val animatable = animation.value ?: Animatable(baseColor, Color.VectorConverter(baseColor.colorSpace))
                .also { animation.value = it }
            animatable.animateTo(if (checked) selectedColor else baseColor, conversationSelectionSpec)
        }
    }
    val inheritedContentColor = LocalContentColor.current
    val activeAnimation = animation.value
    val contentColor = if (activeAnimation == null) colors.contentColorFor(baseColor).takeUnless { it == Color.Unspecified } ?: inheritedContentColor else {
        val animatedContentColor by remember(activeAnimation, colors, inheritedContentColor) {
            derivedStateOf {
                colors.contentColorFor(activeAnimation.value)
                    .takeUnless { it == Color.Unspecified } ?: inheritedContentColor
            }
        }
        animatedContentColor
    }
    val divider = !spam && !endsSection
    val dividerColor = colors.outlineVariant
    val dividerThickness = DividerDefaults.Thickness
    Layout(
        modifier = modifier.fillMaxWidth()
            .padding(top = if (sectionGap && !spam) Space.medium else 0.dp, bottom = if (spam) Space.small else 0.dp)
            .clip(shape)
            .drawWithCache {
                val lineWidth = dividerThickness.toPx()
                val startInset = 68.dp.roundToPx().toFloat()
                val endInset = Space.compact.roundToPx().toFloat()
                val left = if (rtl) endInset else startInset
                val right = size.width - if (rtl) startInset else endInset
                val y = size.height - dividerThickness.roundToPx() + lineWidth / 2
                onDrawBehind {
                    drawRect(animation.value?.value ?: baseColor)
                    if (divider && right > left) {
                        drawLine(dividerColor, Offset(left, y), Offset(right, y), strokeWidth = lineWidth)
                    }
                }
            }
            .then(if (selecting) Modifier.semantics { selected = checked } else Modifier)
            .combinedClickable(
                onLongClickLabel = stringResource(if (selecting) R.string.sms_inbox_select else R.string.sms_inbox_row_actions),
                onLongClick = {
                    if (selecting) toggle() else {
                        if (!spam) onAction(SmsAction.LoadInboxBlockStatus(conversation.inboxTarget()))
                        menuOpen = true
                    }
                },
                onClick = {
                    if (selecting) toggle()
                    else onAction(SmsAction.OpenThread(row, fromSearch = conversation.searchQuery.isNotBlank(), spam = spam))
                },
            ),
        content = {
            val noPreviewIndicators = !conversation.pinned && conversation.unread == 0
            val preview: @Composable (Modifier) -> Unit = { width ->
                ConversationPreview(
                    row, conversation.previewText, textCache, previewUsesVazirmatn,
                    styles.preview, colors.onSurfaceVariant, rtl, width,
                )
            }
            val heading: @Composable () -> Unit = {
                ConversationRowHeading(contact, row.address, date, muted, styles, contentColor, colors.onSurfaceVariant, rtl)
            }
            val avatar: @Composable () -> Unit = {
                if (checked) {
                    Box(
                        Modifier.size(44.dp).background(colors.primary, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(painterResource(R.drawable.ic_check), contentDescription = null, tint = colors.onPrimary)
                    }
                } else SmsAvatar(contact, size = if (spam) Space.extraLarge else 44.dp)
            }
            val previewGroup: @Composable () -> Unit = {
                if (noPreviewIndicators) {
                    preview(Modifier.fillMaxWidth())
                } else {
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(Space.small),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        preview(Modifier.weight(1f))
                        when {
                            conversation.pinned && conversation.unread > 0 -> Column(
                                horizontalAlignment = Alignment.End,
                                verticalArrangement = Arrangement.spacedBy(Space.tiny),
                            ) {
                                ConversationPin()
                                ConversationUnreadBadge(conversation.unread, badgeLabel)
                            }
                            conversation.pinned -> ConversationPin(Modifier.align(Alignment.Bottom))
                            else -> ConversationUnreadBadge(conversation.unread, badgeLabel)
                        }
                    }
                }
            }
            if (!spam) {
                Layout(
                    modifier = Modifier.padding(Space.compact),
                    content = {
                        avatar()
                        heading()
                        previewGroup()
                    },
                    measurePolicy = conversationRowMeasurePolicy,
                )
            } else {
                Row(
                    Modifier.padding(
                        start = Space.compact, end = if (!selecting) Space.tiny else Space.compact,
                        top = Space.compact, bottom = Space.compact,
                    ),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(Space.small),
                ) {
                    avatar()
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        heading()
                        previewGroup()
                    }
                    if (!selecting) {
                        Box {
                            CompositionLocalProvider(LocalContentColor provides contentColor) {
                                AppIconButton(
                                    R.drawable.ic_more,
                                    R.string.sms_message_actions,
                                    onClick = { menuOpen = true },
                                    animateIconChanges = false,
                                )
                            }
                            if (menuOpen != null && inboxOverlayActive { menuOpen = null }) {
                                InboxConversationMenu(
                                    conversation, true, menuOpen == true, { menuOpen = false }, onAction,
                                    actionsEnabled = actionsEnabled, hasRole = hasRole,
                                )
                            }
                        }
                    }
                }
            }
            if (!spam && menuOpen != null && inboxOverlayActive { menuOpen = null }) {
                InboxConversationMenu(
                    conversation, false, menuOpen == true && !selecting, { menuOpen = false }, onAction,
                    actionsEnabled = actionsEnabled, hasRole = hasRole, muted = muted, blocked = blocked, folder = folder,
                )
            }
        },
    ) { children, constraints ->
        val row = children[0].measure(constraints.copy(minHeight = 0))
        val anchor = children.getOrNull(1)?.measure(Constraints())
        val height = row.height + if (divider) dividerThickness.roundToPx() else 0
        layout(row.width, constraints.constrainHeight(height)) {
            row.placeRelative(0, 0)
            anchor?.placeRelative(0, 0)
        }
    }
}

private val conversationRowMeasurePolicy = MeasurePolicy { children, constraints ->
    val available = constraints.copy(minWidth = 0, minHeight = 0)
    val avatar = children[0].measure(available)
    val avatarGap = minOf(Space.compact.roundToPx(), available.maxWidth - avatar.width)
    val textX = avatar.width + avatarGap
    val textWidth = if (available.hasBoundedWidth) available.maxWidth - textX else Constraints.Infinity
    val heading = children[1].measure(available.copy(maxWidth = textWidth))
    val headingGap = minOf(2.dp.roundToPx(), available.maxHeight - heading.height)
    val preview = children[2].measure(
        available.copy(
            maxWidth = textWidth,
            maxHeight = if (available.hasBoundedHeight) available.maxHeight - heading.height - headingGap else Constraints.Infinity,
        ),
    )
    val contentHeight = heading.height + headingGap + preview.height
    val height = maxOf(avatar.height, contentHeight)
    val width = constraints.constrainWidth(textX + maxOf(heading.width, preview.width))
    layout(width, height) {
        avatar.placeRelative(0, Alignment.CenterVertically.align(avatar.height, height))
        val contentY = Alignment.CenterVertically.align(contentHeight, height)
        heading.placeRelative(textX, contentY)
        preview.placeRelative(textX, contentY + heading.height + headingGap)
    }
}

@Composable
private fun ConversationRowHeading(
    contact: SmsContact?,
    address: String,
    date: String,
    muted: Boolean,
    styles: ConversationRowStyles,
    titleColor: Color,
    secondaryColor: Color,
    rtl: Boolean,
) {
    Row(horizontalArrangement = Arrangement.spacedBy(Space.small)) {
        if (muted) {
            Icon(
                painterResource(R.drawable.ic_mute), stringResource(R.string.sms_inbox_muted),
                Modifier.align(Alignment.CenterVertically).size(16.dp), tint = secondaryColor,
            )
        }
        SmsIdentity(
            contact, address, Modifier.weight(1f).alignByBaseline(),
            style = styles.title, color = titleColor, phoneStyle = styles.phone,
        )
        Text(
            date,
            modifier = Modifier.widthIn(max = 104.dp).alignByBaseline(),
            style = styles.date,
            color = secondaryColor,
            textAlign = if (rtl) TextAlign.Left else TextAlign.Right,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
private fun ConversationPreview(
    row: SmsMessageRow,
    preparedPreview: String?,
    textCache: SmsTextCache,
    baseUsesVazirmatn: Boolean,
    style: TextStyle,
    color: Color,
    rtl: Boolean,
    modifier: Modifier,
) {
    val alignment = if (rtl) TextAlign.Right else TextAlign.Left
    val preview = preparedPreview ?: remember(textCache, row.body) { textCache.preview(row.body) }
    val display = remember(preview) { smsDisplayIdentity(preview) }
    val annotated = if (baseUsesVazirmatn || display.numeric) null else smsPreviewText(preview, textCache)
    if (annotated == null) {
        Text(if (display.numeric) display.text else preview, modifier, color = color, style = style,
            textAlign = alignment, maxLines = 2, overflow = TextOverflow.Ellipsis)
    } else {
        Text(annotated, modifier, color = color, style = style, textAlign = alignment, maxLines = 2, overflow = TextOverflow.Ellipsis)
    }
}

@Composable
private fun ConversationPin(modifier: Modifier = Modifier) {
    Icon(
        painterResource(R.drawable.ic_pin),
        stringResource(R.string.sms_inbox_pinned),
        modifier.size(16.dp),
        tint = if (LocalAppDarkTheme.current) MaterialTheme.colorScheme.onSurfaceVariant else Color(0xFF8C8C91),
    )
}

@Composable
private fun ConversationUnreadBadge(count: Int, format: (Int) -> String) {
    val number = remember(count, format) { format(count) }
    val label = pluralStringResource(R.plurals.sms_unread, count, number)
    Text(
        number,
        modifier = Modifier.clearAndSetSemantics { contentDescription = label }
            .background(unreadBadgeColor(), CircleShape)
            .layout { measurable, constraints ->
                val limit = minOf(constraints.maxWidth, constraints.maxHeight)
                val content = measurable.measure(Constraints(maxWidth = limit, maxHeight = limit))
                val diameter = maxOf(24.dp.roundToPx(), content.width, content.height).coerceAtMost(limit)
                layout(diameter, diameter) {
                    content.placeRelative((diameter - content.width) / 2, (diameter - content.height) / 2)
                }
            }
            .padding(horizontal = 5.dp, vertical = 2.dp),
        style = MaterialTheme.typography.labelSmall,
        color = Color.White,
        textAlign = TextAlign.Center,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
    )
}
