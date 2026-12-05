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
import org.persiansms.app.design.vazirmatn
import org.persiansms.app.diagnostics.performance.Perf
import org.persiansms.app.diagnostics.performance.perfOperation
import org.persiansms.app.sms.SmsWebLink
import org.persiansms.app.sms.normalizeSmsPreview
import org.persiansms.app.sms.smsWebLinks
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

private fun AnnotatedString.Builder.appendMessageText(text: String) {
    append(text)
    persianMessageRun.findAll(text).forEach { match ->
        addStyle(persianMessageStyle, match.range.first, match.range.last + 1)
    }
}

private fun AnnotatedString.Builder.styleNumericLines(body: String) {
    var start = 0
    var hasDigit = false
    var hasLetter = false
    for (index in body.indices) {
        val character = body[index]
        if (character == '\n') {
            if (hasDigit && !hasLetter) addStyle(numericLineStyle, start, index + 1)
            start = index + 1
            hasDigit = false
            hasLetter = false
        } else if (!hasLetter) {
            hasLetter = character.isLetter()
            if (!hasDigit && !hasLetter) hasDigit = character.isDigit()
        }
    }
    if (hasDigit && !hasLetter) addStyle(numericLineStyle, start, body.length)
}

internal data class SmsTextKey(
    val body: String,
    val preview: Boolean,
    val linkColor: Color,
)

internal class SmsTextCache : LruCache<SmsTextKey, AnnotatedString>(160) {
    private val previews = LruCache<String, String>(96)

    override fun sizeOf(key: SmsTextKey, value: AnnotatedString): Int = maxOf(1, key.body.length / 512)

    fun preview(body: String): String {
        val source = body.take(1024)
        val cached = previews[source]
        Perf.event("preview.cache", source.length, if (cached == null) "miss" else "hit")
        return cached ?: perfOperation("preview.normalize") {
            normalizeSmsPreview(source).also { previews.put(source, it) }
        }
    }
}

@Composable
internal fun smsText(
    body: String,
    cache: SmsTextCache,
    preview: Boolean = false,
    linkColor: Color = Color.Unspecified,
    webLinks: List<SmsWebLink>? = null,
): AnnotatedString = remember(cache, body, preview, linkColor) {
    val key = SmsTextKey(body, preview, linkColor)
    val cached = cache[key]
    Perf.event("text.cache", body.length, if (cached == null) "miss" else "hit")
    cached ?: perfOperation("text.prepare") {
        buildAnnotatedString {
            appendMessageText(body)
            if (!preview) styleNumericLines(body)
            if (linkColor != Color.Unspecified) {
                val links = webLinks ?: smsWebLinks(body)
                if (links.isNotEmpty()) {
                    val styles = TextLinkStyles(style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline))
                    for (link in links) addLink(LinkAnnotation.Url(link.url, styles), link.start, link.end)
                }
            }
        }.also { cache.put(key, it) }
    }
}
