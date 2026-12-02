package org.persiansms.app.feature.sms

import android.content.res.AssetManager
import android.graphics.Paint
import org.persiansms.app.text.PersianSearch

internal data class EmojiSearchEntry(
    val emoji: String,
    val english: String,
    val persian: String,
    val keywords: String,
)

internal fun loadEmojiSearch(assets: AssetManager): List<EmojiSearchEntry> =
    assets.open("emoji/search.tsv").bufferedReader().useLines { lines ->
        lines.map { line ->
            val fields = line.split('\t', limit = 5)
            EmojiSearchEntry(fields[0], fields[1], fields[2], PersianSearch.normalize(fields.drop(1).joinToString(" ")))
        }.toList()
    }

internal fun List<EmojiSearchEntry>.searchEmoji(query: String): List<EmojiSearchEntry> {
    val raw = query.trim()
    if (raw.isEmpty()) return emptyList()
    val normalized = PersianSearch.normalize(raw)
    val terms = normalized.split(' ').filter(String::isNotEmpty)
    val font = Paint()
    return asSequence()
        .filter { it.emoji.contains(raw) || terms.isNotEmpty() && terms.all(it.keywords::contains) }
        .sortedBy {
            when {
                it.emoji == raw || it.english.equals(normalized, ignoreCase = true) ||
                    PersianSearch.normalize(it.persian) == normalized -> 0
                it.english.startsWith(normalized, ignoreCase = true) ||
                    PersianSearch.normalize(it.persian).startsWith(normalized) -> 1
                else -> 2
            }
        }
        .filter { font.hasGlyph(it.emoji) }
        .take(72)
        .toList()
}
