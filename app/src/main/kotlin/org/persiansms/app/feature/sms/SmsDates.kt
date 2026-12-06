package org.persiansms.app.feature.sms

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.icu.text.DateFormat
import android.icu.text.DateFormat as LocalizedDateFormat
import android.icu.text.SimpleDateFormat
import android.icu.util.Calendar
import android.icu.util.TimeZone
import android.util.LruCache
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.persiansms.app.design.LocalAppDateLocale
import org.persiansms.app.design.LocalAppLocale
import java.text.NumberFormat
import java.util.Date

internal data class SmsDateContext(val zone: TimeZone, val today: Int)

private fun currentSmsDateContext(): SmsDateContext {
    val zone = TimeZone.getDefault()
    val today = Calendar.getInstance(zone).get(Calendar.JULIAN_DAY)
    return SmsDateContext(zone, today)
}

@Composable
internal fun rememberSmsDateContext(): SmsDateContext {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val configuration = LocalConfiguration.current
    var date by remember(configuration) { mutableStateOf(currentSmsDateContext()) }
    DisposableEffect(context, lifecycle, configuration) {
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context, intent: Intent) {
                date = currentSmsDateContext()
            }
        }
        val filter = IntentFilter(Intent.ACTION_DATE_CHANGED).apply {
            addAction(Intent.ACTION_TIME_CHANGED)
            addAction(Intent.ACTION_TIMEZONE_CHANGED)
        }
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) date = currentSmsDateContext()
        }
        ContextCompat.registerReceiver(context, receiver, filter, ContextCompat.RECEIVER_NOT_EXPORTED)
        lifecycle.addObserver(observer)
        date = currentSmsDateContext()
        onDispose {
            lifecycle.removeObserver(observer)
            context.unregisterReceiver(receiver)
        }
    }
    return date
}

internal class SmsDayLabels(
    private val calendar: Calendar,
    today: Int,
    private val short: DateFormat,
    private val full: DateFormat,
) {
    private val labels = LruCache<Int, String>(96)
    private val currentYear = setDay(today).get(Calendar.YEAR)

    fun day(timestamp: Long): Int {
        calendar.timeInMillis = timestamp
        return calendar.get(Calendar.JULIAN_DAY)
    }

    fun label(day: Int): String = labels[day] ?: setDay(day).let {
        val format = if (calendar.get(Calendar.YEAR) == currentYear) short else full
        format.format(calendar.time).also { labels.put(day, it) }
    }

    private fun setDay(day: Int): Calendar = calendar.apply {
        clear()
        set(Calendar.JULIAN_DAY, day)
        set(Calendar.HOUR_OF_DAY, 12)
    }
}

@Composable
internal fun rememberSmsDayLabels(date: SmsDateContext, detailed: Boolean = false): SmsDayLabels {
    val locale = LocalAppDateLocale.current
    val short = if (detailed) rememberSmsDateFormatter("MMMMEEEEd", "EEEE، d MMMM", date.zone)
    else rememberSmsDateFormatter("MMMd", zone = date.zone)
    val full = if (detailed) rememberSmsDateFormatter("yMMMMEEEEd", "EEEE، d MMMM y", date.zone)
    else rememberSmsDateFormatter("yMMMd", zone = date.zone)
    return remember(locale, date, short, full) {
        SmsDayLabels(Calendar.getInstance(date.zone, locale), date.today, short, full)
    }
}

@Composable
internal fun localizedNumber(number: Int): String {
    val locale = LocalAppLocale.current
    return remember(number, locale) { NumberFormat.getIntegerInstance(locale).format(number) }
}

@Composable
internal fun rememberSmsDateFormatter(
    skeleton: String,
    persianPattern: String? = null,
    zone: TimeZone? = null,
): LocalizedDateFormat {
    val locale = LocalAppDateLocale.current
    return remember(skeleton, locale, persianPattern, zone) {
        val pattern = when {
            locale.hasEnglishPersianDates() -> when (skeleton) {
                "MMMd" -> "d MMM"
                "yMMMd" -> "d MMM y"
                "yMMMMd" -> "d MMMM y"
                "MMMMEEEEd" -> "EEEE, d MMMM"
                "yMMMMEEEEd" -> "EEEE, d MMMM y"
                "yMMMdHm" -> "d MMM y, HH:mm"
                "yMMMdhm" -> "d MMM y, h:mm a"
                else -> null
            }
            locale.language == "fa" -> persianPattern
            else -> null
        }
        val formatter = if (pattern == null) LocalizedDateFormat.getInstanceForSkeleton(skeleton, locale)
        else SimpleDateFormat(pattern, locale)
        if (zone != null) formatter.timeZone = zone
        formatter
    }
}

private fun java.util.Locale.hasEnglishPersianDates(): Boolean =
    language == "en" && getUnicodeLocaleType("ca") == "persian"

@Composable
internal fun rememberMessageClock(zone: TimeZone? = null): LocalizedDateFormat {
    val context = LocalContext.current
    val clock = if (android.text.format.DateFormat.is24HourFormat(context)) "Hm" else "hm"
    return rememberSmsDateFormatter(clock, zone = zone)
}

@Composable
internal fun rememberMessageTimeLabel(zone: TimeZone? = null): (Long) -> String {
    val clock = rememberMessageClock(zone)
    return remember(clock) {
        val labels = LruCache<Long, String>(96)
        val format: (Long) -> String = { timestamp: Long ->
            labels[timestamp] ?: clock.format(Date(timestamp)).also { labels.put(timestamp, it) }
        }
        format
    }
}

@Composable
internal fun smsTime(timestamp: Long): String {
    val locale = LocalAppDateLocale.current
    if (locale.hasEnglishPersianDates()) {
        val skeleton = if (android.text.format.DateFormat.is24HourFormat(LocalContext.current)) "yMMMdHm" else "yMMMdhm"
        val formatter = rememberSmsDateFormatter(skeleton)
        return remember(timestamp, formatter) { formatter.format(Date(timestamp)) }
    }
    return remember(timestamp, locale) {
        LocalizedDateFormat.getDateTimeInstance(LocalizedDateFormat.SHORT, LocalizedDateFormat.SHORT, locale)
            .format(Date(timestamp))
    }
}
