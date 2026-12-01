package org.persiansms.app.data

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.LocaleManagerCompat

private val launcherNames = mapOf(
    AppLanguage.Persian to "PersianLauncher",
    AppLanguage.English to "EnglishLauncher",
    AppLanguage.Device to "DeviceLanguageLauncher",
)

@Synchronized
internal fun updateLauncherLanguage(context: Context, language: AppLanguage) {
    val manager = context.packageManager
    val changes = launcherNames.mapNotNull { (option, name) ->
        val component = ComponentName(context.packageName, "${context.packageName}.$name")
        val current = manager.getComponentEnabledSetting(component)
        val enabled = when (current) {
            PackageManager.COMPONENT_ENABLED_STATE_DEFAULT -> option == AppLanguage.Persian
            else -> current == PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        }
        val desired = option == language
        if (enabled == desired) null else component to if (desired) {
            PackageManager.COMPONENT_ENABLED_STATE_ENABLED
        } else PackageManager.COMPONENT_ENABLED_STATE_DISABLED
    }
    if (changes.isEmpty()) return
    val flags = PackageManager.DONT_KILL_APP
    if (Build.VERSION.SDK_INT >= 33) {
        manager.setComponentEnabledSettings(changes.map { (component, state) ->
            PackageManager.ComponentEnabledSetting(component, state, flags)
        })
    } else {
        changes.sortedBy { (_, state) -> state != PackageManager.COMPONENT_ENABLED_STATE_ENABLED }
            .forEach { (component, state) -> manager.setComponentEnabledSetting(component, state, flags) }
    }
}

class LauncherLocaleReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_LOCALE_CHANGED ||
            intent.getStringExtra(Intent.EXTRA_PACKAGE_NAME) != context.packageName
        ) return
        val language = LocaleManagerCompat.getApplicationLocales(context).get(0)?.language
        val selected = AppLanguage.entries.firstOrNull { it.tag == language } ?: AppLanguage.Device
        updateLauncherLanguage(context, selected)
    }
}
