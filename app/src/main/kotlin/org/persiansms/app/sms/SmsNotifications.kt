package org.persiansms.app.sms

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.res.Configuration
import android.net.Uri
import android.os.Build
import androidx.core.app.LocaleManagerCompat
import org.persiansms.app.MainActivity
import org.persiansms.app.R

internal class SmsNotifications(private val context: Context) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun incoming(message: SmsMessageRow) {
        post(
            tag = smsTag(message.id),
            title = R.string.sms_notification_title,
            body = R.string.sms_notification_body,
            path = "thread",
            destination = message.threadId.toString(),
        )
    }

    fun mms(key: String) {
        post("mms-$key", R.string.mms_title, R.string.mms_received_notification, "media", key)
    }

    fun problem() {
        post("sms-storage", R.string.sms_notification_title, R.string.sms_storage_error, "inbox", "0")
    }

    fun dismissSms(id: Long) {
        manager?.cancel(smsTag(id), 0)
    }

    fun dismissMms(key: String) {
        manager?.cancel("mms-$key", 0)
    }

    private fun post(tag: String, title: Int, body: Int, path: String, destination: String) {
        val manager = manager ?: return
        if (!manager.areNotificationsEnabled()) return
        if (Build.VERSION.SDK_INT >= 33 &&
            context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) !=
            android.content.pm.PackageManager.PERMISSION_GRANTED
        ) return

        val locales = LocaleManagerCompat.getApplicationLocales(context)
        val localized = if (locales.isEmpty) context else context.createConfigurationContext(
            Configuration(context.resources.configuration).apply {
                setLocales(locales.unwrap() as android.os.LocaleList)
            },
        )
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL, localized.getString(R.string.sms_channel), NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
        val link = Uri.Builder().scheme("persiansms").authority("message")
            .appendPath(path).appendPath(destination).build()
        val intent = Intent(Intent.ACTION_VIEW, link, context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        val pending = PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(localized, CHANNEL)
        } else {
            Notification.Builder(localized)
        }
        manager.notify(
            tag,
            0,
            builder.setSmallIcon(R.drawable.ic_mark)
                .setContentTitle(localized.getString(title))
                .setContentText(localized.getString(body))
                .setVisibility(Notification.VISIBILITY_PRIVATE)
                .setCategory(Notification.CATEGORY_MESSAGE)
                .setContentIntent(pending)
                .setAutoCancel(true)
                .setOnlyAlertOnce(true)
                .build(),
        )
    }

    private fun smsTag(id: Long) = "sms-$id"

    private companion object {
        const val CHANNEL = "incoming_messages"
    }
}
