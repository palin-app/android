package org.persiansms.app.feature.sms

import android.content.ClipboardManager
import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import org.persiansms.app.R
import org.persiansms.app.design.AppIconButton
import org.persiansms.app.design.Space
import org.persiansms.app.design.floatingBarTint
import org.persiansms.app.design.glassSurface
import org.persiansms.app.design.lightFloatingShadow
import org.persiansms.app.sms.SmsDelivery
import org.persiansms.app.sms.SmsMessageRow
import org.persiansms.app.sms.copySensitive
import java.util.Date

@Composable
internal fun FullMessageReader(
    message: SmsMessageRow,
    cache: SmsTextCache,
    textScale: Float,
    dateContext: SmsDateContext,
    clipboard: ClipboardManager?,
    onClose: () -> Unit,
) {
    val context = LocalContext.current
    val colors = MaterialTheme.colorScheme
    val copyLabel = stringResource(R.string.sms_clip_label)
    val codeLabel = stringResource(R.string.sms_copy_otp)
    val shareLabel = stringResource(R.string.sms_share_message)
    val sender = if (message.delivery == SmsDelivery.Received) message.address else stringResource(R.string.sms_notification_you)
    val formatter = rememberSmsDateFormatter("yMMMd", zone = dateContext.zone)
    val timeLabel = rememberMessageTimeLabel(dateContext.zone)
    val timestamp = remember(message.date, formatter, timeLabel) { "${timeLabel(message.date)} · ${formatter.format(Date(message.date))}" }
    Dialog(onDismissRequest = onClose, properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) {
        val view = LocalView.current
        val lightBars = colors.background.luminance() > 0.179f
        SideEffect {
            val window = (view.parent as? DialogWindowProvider)?.window ?: return@SideEffect
            WindowCompat.getInsetsController(window, view).apply {
                isAppearanceLightStatusBars = lightBars
                isAppearanceLightNavigationBars = lightBars
                show(WindowInsetsCompat.Type.systemBars())
            }
        }
        Surface(Modifier.fillMaxSize(), color = colors.background) {
            Box(Modifier.fillMaxSize().safeDrawingPadding(), contentAlignment = Alignment.TopCenter) {
                Column(Modifier.widthIn(max = 680.dp).fillMaxSize()) {
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = Space.small, vertical = Space.compact),
                        horizontalArrangement = Arrangement.spacedBy(Space.compact),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        AppIconButton(R.drawable.ic_back, R.string.sms_back, onClose, tonalContainerColor = colors.surfaceContainerHigh)
                        Column(Modifier.weight(1f)) {
                            Text(sender, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleLarge,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(timestamp, style = MaterialTheme.typography.bodySmall, color = colors.onSurfaceVariant)
                        }
                    }
                    HorizontalDivider(color = colors.outlineVariant)
                    Box(Modifier.weight(1f).fillMaxWidth()) {
                        val density = LocalDensity.current
                        var barHeight by remember { mutableIntStateOf(0) }
                        val bottomSpace = with(density) { barHeight.toDp() }
                        SelectionContainer(
                            Modifier.fillMaxSize()
                                .graphicsLayer { compositingStrategy = CompositingStrategy.Offscreen }
                                .drawWithCache {
                                    val fadeHeight = barHeight.toFloat().coerceIn(1f, size.height.coerceAtLeast(1f))
                                    val fade = Brush.verticalGradient(
                                        listOf(Color.Black, Color.Transparent),
                                        startY = size.height - fadeHeight,
                                        endY = size.height,
                                    )
                                    onDrawWithContent {
                                        drawContent()
                                        drawRect(fade, blendMode = BlendMode.DstIn)
                                    }
                                }
                                .verticalScroll(rememberScrollState()),
                        ) {
                            SmsBubbleText(
                                message, cache, textScale, colors.primary,
                                Modifier.fillMaxWidth().padding(horizontal = Space.medium, vertical = Space.small)
                                    .padding(bottom = bottomSpace),
                                codeClipboard = clipboard, codeLabel = codeLabel,
                            )
                        }
                        val fontScale = density.fontScale.coerceAtLeast(1f)
                        Surface(
                            modifier = Modifier.align(Alignment.BottomCenter).widthIn(max = 320.dp * fontScale)
                                .fillMaxWidth().onSizeChanged { barHeight = it.height }
                                .padding(start = Space.medium, top = Space.small, end = Space.medium, bottom = 20.dp)
                                .lightFloatingShadow().glassSurface(CircleShape, floatingBarTint()),
                            color = Color.Transparent,
                            shape = CircleShape,
                        ) {
                            Row(Modifier.padding(Space.tiny), horizontalArrangement = Arrangement.spacedBy(Space.small)) {
                                ReaderAction(R.drawable.ic_copy, stringResource(R.string.sms_copy_message), Modifier.weight(1f),
                                    enabled = clipboard != null) { clipboard?.copySensitive(copyLabel, message.body) }
                                ReaderAction(R.drawable.ic_send, shareLabel, Modifier.weight(1f)) {
                                    val intent = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, message.body)
                                    context.startActivity(Intent.createChooser(intent, shareLabel))
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun ReaderAction(icon: Int, label: String, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    TextButton(onClick = onClick, modifier = modifier.heightIn(min = Space.touch), enabled = enabled) {
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(Space.tiny)) {
            Icon(painterResource(icon), contentDescription = null)
            Text(label, style = MaterialTheme.typography.labelSmall, textAlign = TextAlign.Center)
        }
    }
}
