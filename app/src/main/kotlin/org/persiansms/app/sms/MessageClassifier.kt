package org.persiansms.app.sms

internal fun interface MessageClassifier {
    fun classify(sender: String, body: String): Classification
}

internal enum class Classification {
    Unclassified,
    Legitimate,
    Spam,
}
