package org.persiansms.app.feature.sms

import android.util.LruCache
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.text.LocalBackgroundTextMeasurementExecutor
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.ParagraphStyle
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLinkStyles
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextDirection
import androidx.compose.material3.MaterialTheme
import org.persiansms.app.design.vazirmatn
import org.persiansms.app.diagnostics.performance.Perf
import org.persiansms.app.diagnostics.performance.perfOperation
import org.persiansms.app.sms.SmsMessageRow
import org.persiansms.app.sms.SmsWebLink
import org.persiansms.app.sms.prepareSmsBody
import org.persiansms.app.sms.normalizeSmsPreview
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

private val persianMessageRun = Regex("""\p{sc=Arabic}[\p{sc=Arabic}\p{M}\u200C\u200D]*""")
private val persianMessageStyle = SpanStyle(fontFamily = vazirmatn)
private val numericLineStyle = ParagraphStyle(textDirection = TextDirection.Ltr)
private val textMeasurementExecutor by lazy {
    ThreadPoolExecutor(
        1, 1, 15, TimeUnit.SECONDS, ArrayBlockingQueue(16),
        { task -> Thread(task, "sms-text-measurement").apply { priority = Thread.MIN_PRIORITY } },
        ThreadPoolExecutor.DiscardPolicy(),
    ).apply { allowCoreThreadTimeOut(true) }
}

@Composable
@OptIn(ExperimentalFoundationApi::class)
internal fun SmsListTextMeasurement(content: @Composable () -> Unit) {
    CompositionLocalProvider(LocalBackgroundTextMeasurementExecutor provides textMeasurementExecutor, content = content)
}

private data class SmsTextKey(
    val body: String,
    val arabicRuns: List<IntRange>?,
    val numericLines: List<IntRange> = emptyList(),
    val links: List<SmsWebLink> = emptyList(),
    val linkColor: Color = Color.Unspecified,
)

internal class SmsTextCache {
    private class CachedText(val text: AnnotatedString?)

    private val annotated = object : LruCache<SmsTextKey, CachedText>(256 * 1024) {
        override fun sizeOf(key: SmsTextKey, value: CachedText): Int =
            if (value.text == null) 96 + 2 * key.body.length else
                240 + 2 * key.body.length + 96 * ((key.arabicRuns?.size ?: value.text.spanStyles.size) +
                    key.numericLines.size + key.links.size) + key.links.sumOf { 2 * it.url.length }
    }
    private val previews = object : LruCache<String, String>(192 * 1024) {
        override fun sizeOf(key: String, value: String): Int = 96 + 2 * (key.length + value.length)
    }

    fun preview(body: String): String {
        val source = body.take(1024)
        val cached = previews[source]
        if (Perf.isEnabled()) Perf.event("preview.cache", source.length, if (cached == null) "miss" else "hit")
        return cached ?: perfOperation("preview.normalize") {
            normalizeSmsPreview(source).also { previews.put(source, it) }
        }
    }

    fun annotatedPreview(body: String): AnnotatedString? =
        annotated(SmsTextKey(body, arabicRuns = null))

    fun messageText(row: SmsMessageRow, baseUsesVazirmatn: Boolean, linkColor: Color): AnnotatedString? {
        val format = row.bodyFormat ?: prepareSmsBody(row.body, withLinks = linkColor != Color.Unspecified)
        val arabic = if (baseUsesVazirmatn) emptyList() else format.arabicRuns
        val links = if (linkColor == Color.Unspecified) emptyList() else format.links
        if (arabic.isEmpty() && format.numericLines.isEmpty() && links.isEmpty()) return null
        val color = if (links.isEmpty()) Color.Unspecified else linkColor
        return annotated(SmsTextKey(row.body, arabic, format.numericLines, links, color))
    }

    private fun annotated(key: SmsTextKey): AnnotatedString? {
        val cached = annotated[key]
        if (Perf.isEnabled()) Perf.event("text.cache", key.body.length, if (cached == null) "miss" else "hit")
        if (cached != null) return cached.text
        return perfOperation("text.prepare") {
            val arabic = key.arabicRuns
            val first = if (arabic == null) persianMessageRun.find(key.body) else null
            val text = if (arabic == null && first == null) null else buildAnnotatedString {
                append(key.body)
                if (arabic == null) {
                    var match = first
                    while (match != null) {
                        addStyle(persianMessageStyle, match.range.first, match.range.last + 1)
                        match = match.next()
                    }
                } else for (range in arabic) {
                    addStyle(persianMessageStyle, range.first, range.last + 1)
                }
                key.numericLines.forEach { addStyle(numericLineStyle, it.first, it.last + 1) }
                if (key.links.isNotEmpty()) {
                    val styles = TextLinkStyles(style = SpanStyle(color = key.linkColor, textDecoration = TextDecoration.Underline))
                    for (link in key.links) addLink(LinkAnnotation.Url(link.url, styles), link.start, link.end)
                }
            }
            annotated.put(key, CachedText(text))
            text
        }
    }
}

@Composable
internal fun smsPreviewText(body: String, cache: SmsTextCache): AnnotatedString? =
    remember(cache, body) { cache.annotatedPreview(body) }

@Composable
internal fun smsBodyText(row: SmsMessageRow, cache: SmsTextCache, linkColor: Color): AnnotatedString? {
    val baseUsesVazirmatn = MaterialTheme.typography.bodyLarge.fontFamily == vazirmatn
    return remember(cache, row.body, row.bodyFormat, baseUsesVazirmatn, linkColor) {
        cache.messageText(row, baseUsesVazirmatn, linkColor)
    }
}
