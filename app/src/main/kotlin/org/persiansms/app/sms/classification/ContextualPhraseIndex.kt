package org.persiansms.app.sms.classification

internal class ContextualPhraseIndex(entries: String) {
    private class Node {
        val children = mutableMapOf<String, Node>()
        var terminal = false
    }

    private val root = Node()

    init {
        for (entry in entries.splitToSequence('،')) {
            val words = tokenPattern.findAll(ClassificationText.normalizeLine(entry))
            var node = root
            for (word in words) {
                node = node.children.getOrPut(word.value) { Node() }
            }
            if (node !== root) node.terminal = true
        }
    }

    fun hasMatchOutside(tokens: List<MatchResult>, vararg evidence: IntRange): Boolean {
        for (start in tokens.indices) {
            val phraseStart = tokens[start].range.first
            var node = root
            for (index in start until tokens.size) {
                val token = tokens[index]
                node = node.children[token.value] ?: break
                if (node.terminal && evidence.none { phraseStart <= it.last && it.first <= token.range.last }) {
                    return true
                }
            }
        }
        return false
    }

    companion object {
        private val tokenPattern = Regex("""[0-9]+(?:[./][0-9]+)+|[\p{L}\p{M}\p{N}]+|[.!؟؛;!?،\n\ufffc]""")

        fun tokenize(text: String): List<MatchResult> = tokenPattern.findAll(text).toList()
    }
}
