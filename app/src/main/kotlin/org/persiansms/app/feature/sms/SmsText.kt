package org.persiansms.app.feature.sms

import android.text.SpannableString
import android.text.style.URLSpan
import android.text.util.Linkify
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.produceState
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.persiansms.app.design.vazirmatn

private val previewWhitespace = Regex("""[\s\p{Z}\u0085]+""")
private val persianMessageRun = Regex("""\p{sc=Arabic}[\p{sc=Arabic}\p{M}\u200C\u200D]*""")
private val persianMessageStyle = SpanStyle(fontFamily = vazirmatn)

private fun AnnotatedString.Builder.appendMessageText(text: String) {
    val start = length
    append(text)
    persianMessageRun.findAll(text).forEach { match ->
        addStyle(persianMessageStyle, start + match.range.first, start + match.range.last + 1)
    }
}

internal data class SmsTextKey(
    val body: String,
    val preview: Boolean,
    val linkColor: Color,
    val activeLinks: Boolean,
    val previewNeedsArabicFont: Boolean,
)

internal class SmsTextCache : LruCache<SmsTextKey, AnnotatedString>(160) {
    override fun sizeOf(key: SmsTextKey, value: AnnotatedString): Int = maxOf(1, key.body.length / 512)
}

@Composable
internal fun smsText(
    body: String,
    cache: SmsTextCache,
    preview: Boolean = false,
    linkColor: Color = Color.Unspecified,
    activeLinks: Boolean = true,
    previewNeedsArabicFont: Boolean = true,
): AnnotatedString {
    val displayBody = remember(body, preview) { if (preview) body.take(1024) else body }
    val textKey = remember(displayBody, preview, linkColor, activeLinks, previewNeedsArabicFont) {
        SmsTextKey(displayBody, preview, linkColor, activeLinks, previewNeedsArabicFont)
    }
    val cached = remember(cache, textKey) { cache[textKey] }
    if (cached != null) return cached
    return key(textKey, cache) {
        val initial = remember { AnnotatedString(displayBody) }
        val text by produceState(initial) {
            value = cache[textKey] ?: withContext(Dispatchers.Default) {
                buildAnnotatedString {
                    if (preview) {
                        val text = previewWhitespace.replace(displayBody, " ").trim()
                        if (previewNeedsArabicFont) appendMessageText(text) else append(text)
                    } else {
                        appendMessageText(body)
                        var start = 0
                        body.splitToSequence('\n').forEach { line ->
                            val end = (start + line.length + 1).coerceAtMost(body.length)
                            if (line.any(Char::isDigit) && line.none(Char::isLetter)) {
                                addStyle(ParagraphStyle(textDirection = TextDirection.Ltr), start, end)
                            }
                            start = end
                        }
                        if (linkColor != Color.Unspecified) {
                            val linked = SpannableString(body)
                            if (Linkify.addLinks(linked, Linkify.WEB_URLS)) {
                                val style = SpanStyle(color = linkColor, textDecoration = TextDecoration.Underline)
                                val styles = TextLinkStyles(style = style)
                                linked.getSpans(0, linked.length, URLSpan::class.java).forEach { span ->
                                    val first = linked.getSpanStart(span)
                                    val last = linked.getSpanEnd(span)
                                    if (activeLinks) addLink(LinkAnnotation.Url(span.url, styles), first, last)
                                    else addStyle(style, first, last)
                                }
                            }
                        }
                    }
                }
            }.also { cache.put(textKey, it) }
        }
        text
    }
}
