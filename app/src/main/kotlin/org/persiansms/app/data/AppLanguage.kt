package org.persiansms.app.data

import androidx.appcompat.app.AppCompatDelegate
import androidx.core.os.LocaleListCompat

internal enum class AppLanguage(val tag: String) {
    Persian("fa"),
    English("en"),
    Device("");

    fun apply() {
        AppCompatDelegate.setApplicationLocales(LocaleListCompat.forLanguageTags(tag))
    }

    companion object {
        fun current(): AppLanguage {
            val locales = AppCompatDelegate.getApplicationLocales()
            if (locales.isEmpty) return Device
            val language = locales.get(0)?.language
            return entries.firstOrNull { it.tag == language } ?: Device
        }
    }
}
