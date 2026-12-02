package org.persiansms.app.sms

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.media.AudioAttributes
import android.media.RingtoneManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import android.service.notification.StatusBarNotification
import android.widget.RemoteViews
import androidx.core.app.LocaleManagerCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.Person
import androidx.core.app.RemoteInput
import androidx.core.content.ContextCompat
import androidx.core.graphics.drawable.IconCompat
import androidx.core.text.BidiFormatter
import androidx.core.text.TextDirectionHeuristicsCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.persiansms.app.MainActivity
import org.persiansms.app.R
import org.persiansms.app.data.NotificationSettings
import org.persiansms.app.data.SettingsRepository
import org.persiansms.app.data.sms.SmsMetadataDao
import java.io.IOException
import org.persiansms.app.sms.classification.AuthenticationDetector
import java.util.UUID

internal class SmsNotifications(
    private val context: Context,
    private val access: SmsAccessManager,
    private val provider: SmsProvider,
    private val metadata: SmsMetadataDao,
    private val contacts: SmsContacts,
    private val settings: SettingsRepository,
) {
    private val manager = context.getSystemService(NotificationManager::class.java)
    private val mutex = Mutex()
    private var lastLauncherUnread: Int? = null

    fun enabled(): Boolean = manager.areNotificationsEnabled() &&
        (Build.VERSION.SDK_INT < 33 ||
            context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED)

    fun systemSettings(): Intent = if (Build.VERSION.SDK_INT >= 26) {
        Intent(Settings.ACTION_APP_NOTIFICATION_SETTINGS).putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
    } else {
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
    }

    fun channelSettings(options: NotificationSettings): Intent {
        if (Build.VERSION.SDK_INT < 26) return Intent(Settings.ACTION_SECURITY_SETTINGS)
        val channel = channel(options, localizedContext())
        return Intent(Settings.ACTION_CHANNEL_NOTIFICATION_SETTINGS)
            .putExtra(Settings.EXTRA_APP_PACKAGE, context.packageName)
            .putExtra(Settings.EXTRA_CHANNEL_ID, channel)
    }

    suspend fun incoming(message: SmsMessageRow) = mutex.withLock {
        if (message.read || !access.isDefault() || !enabled() || message.threadId <= 0 || isMuted(message.threadId)) {
            return@withLock
        }
        val snapshot = manager.activeNotifications
        val active = activeThreads(snapshot)
        val current = active.firstOrNull { it.threadId == message.threadId }
        val otherUnread = active.filter { it.threadId != message.threadId }.sumOf { it.notification.notification.number }
        val previousTailDate = current?.notification?.notification?.extras?.getLong(LAST_DATE) ?: 0L
        if (current != null && message.id in current.firstId..current.lastId &&
            (message.id != current.lastId || previousTailDate == 0L || previousTailDate == message.date)
        ) {
            updateSummary(otherUnread + current.notification.notification.number, snapshot)
            return@withLock
        }
        val firstId = current?.firstId?.coerceAtMost(message.id) ?: message.id
        val lastId = current?.lastId?.coerceAtLeast(message.id) ?: message.id
        val unread = if (current == null) UnreadWindow(listOf(message.id), 1, message.id)
        else unread(message.threadId, firstId, lastId, incomingId = message.id)
        val window = unread ?: return@withLock
        val posted = postConversation(
            message.threadId, window, loadOptions(), alert = window.includesIncoming || current == null,
            knownMessage = message.takeIf { current == null }, previous = current?.notification,
        )
        if (posted) {
            for (record in snapshot) {
                val id = record.tag?.removePrefix("sms-")?.toLongOrNull() ?: continue
                if (id == message.id || id in window.recent) manager.cancel(record.tag, record.id)
            }
        }
        updateSummary(otherUnread + if (posted) window.size else 0, snapshot)
    }

    suspend fun reconcile(
        refresh: Boolean = false,
        repliedThread: Long? = null,
        launcherUnread: Int? = null,
    ): Unit = mutex.withLock {
        val snapshot = manager.activeNotifications
        snapshot.filter { it.id == ID && it.tag?.startsWith("mms-") == true }.forEach { manager.cancel(it.tag, it.id) }
        val active = activeThreads(snapshot)
        if (!access.isDefault()) {
            active.forEach { manager.cancel(it.notification.tag, ID) }
            manager.cancel(GROUP_SUMMARY, ID)
            clearLauncherBadge(snapshot)
            return@withLock
        }
        if (!enabled()) {
            clearLauncherBadge(snapshot)
            return@withLock
        }
        val options = if (active.isEmpty()) null else loadOptions()
        var count = 0
        active.forEach { current ->
            val unread = unread(current.threadId, current.firstId, current.lastId)
            when {
                unread == null && repliedThread == current.threadId -> acknowledgeReply(current)
                unread == null || isMuted(current.threadId) -> manager.cancel(current.notification.tag, ID)
                refresh || repliedThread == current.threadId || unread.size != current.notification.notification.number ||
                    unread.first != current.firstId || unread.recent.last() != current.lastId -> {
                    if (postConversation(
                            current.threadId, unread, checkNotNull(options), alert = false, previous = current.notification,
                        )
                    ) count += unread.size
                }
                else -> count += unread.size
            }
        }
        val legacy = snapshot.mapNotNull { it.tag?.removePrefix("sms-")?.toLongOrNull() }
        var legacyUnread = 0
        if (legacy.isNotEmpty()) {
            val unread = provider.incomingMessages(legacy).filterValues { !it.read }
            val excluded = legacy.chunked(100).flatMap { metadata.notificationExcludedIds(it) }.toSet()
            for (id in legacy) {
                if (id in unread && id !in excluded) legacyUnread++
                else manager.cancel("sms-$id", ID)
            }
        }
        updateSummary(count, snapshot)
        if (Build.VERSION.SDK_INT >= 26 && launcherUnread != null) {
            updateLauncherBadge(launcherUnread, count + legacyUnread, snapshot, options)
        }
    }

    suspend fun markRead(threadId: Long, firstId: Long, lastId: Long, replied: Boolean) {
        visitUnread(threadId, firstId, lastId) { provider.markRead(threadId, it.toSet()) }
        reconcile(repliedThread = threadId.takeIf { replied })
    }

    fun problem() {
        postNotice("sms-storage", R.string.sms_notification_title, R.string.sms_storage_error, "inbox", "0")
    }

    fun replyFailed(threadId: Long) {
        postNotice("sms-reply-$threadId", R.string.sms_notification_title, R.string.sms_send_error, "thread", threadId.toString())
    }

    private data class UnreadWindow(
        val recent: List<Long>,
        val size: Int,
        val first: Long,
        val includesIncoming: Boolean = false,
    )

    private suspend fun unread(threadId: Long, firstId: Long, lastId: Long, incomingId: Long? = null): UnreadWindow? {
        var count = 0
        var first = 0L
        var includesIncoming = false
        val recent = ArrayDeque<Long>(MAX_MESSAGES)
        try {
            visitUnread(threadId, firstId, lastId) { ids ->
                for (id in ids) {
                    if (count++ == 0) first = id
                    if (id == incomingId) includesIncoming = true
                    if (recent.size == MAX_MESSAGES) recent.removeFirst()
                    recent.addLast(id)
                }
            }
        } catch (error: Exception) {
            if (error is CancellationException || incomingId == null) throw error
            return UnreadWindow(listOf(incomingId), 1, incomingId, includesIncoming = true)
        }
        return if (count == 0) null else UnreadWindow(recent.toList(), count, first, includesIncoming)
    }

    private suspend fun visitUnread(
        threadId: Long,
        firstId: Long,
        lastId: Long,
        visit: (List<Long>) -> Unit,
    ) {
        var after = firstId - 1
        do {
            val batch = provider.unreadWindow(listOf(threadId), null, after, 100, lastId).map(UnreadSms::id)
            if (batch.isEmpty()) break
            val excluded = metadata.notificationExcludedIds(batch).toSet()
            visit(batch.filterNot(excluded::contains))
            after = batch.last()
        } while (after < lastId && batch.size == 100)
    }

    private suspend fun postConversation(
        threadId: Long,
        unread: UnreadWindow,
        options: NotificationSettings,
        alert: Boolean,
        knownMessage: SmsMessageRow? = null,
        previous: StatusBarNotification? = null,
    ): Boolean {
        val messages = if (knownMessage != null) listOf(knownMessage) else {
            provider.incomingMessages(unread.recent).values.filter { !it.read }
                .sortedWith(compareBy(SmsMessageRow::date, SmsMessageRow::id))
        }
        val latest = messages.lastOrNull() ?: return false
        val localized = localizedContext()
        val baseChannel = channel(options, localized)
        val sound = if (options.sound) loadConversationSound(threadId) else null
        val tag = "$THREAD_PREFIX$threadId"
        val channel = if (Build.VERSION.SDK_INT >= 26 && sound != null) {
            conversationSoundChannel(baseChannel, threadId, latest.address, sound, localized)
        } else baseChannel
        if (Build.VERSION.SDK_INT >= 26 &&
            (manager.getNotificationChannel(baseChannel).importance == NotificationManager.IMPORTANCE_NONE ||
                manager.getNotificationChannel(channel).importance == NotificationManager.IMPORTANCE_NONE)
        ) {
            manager.cancel(tag, ID)
            return false
        }
        val contact = contacts.find(latest.address)
        val name = contact?.name?.takeIf(String::isNotBlank) ?: latest.address.takeIf(String::isNotBlank)?.let {
            if (smsDestination(it) == null) it else BidiFormatter.getInstance(localized.resources.configuration.locales[0])
                .unicodeWrap(it, TextDirectionHeuristicsCompat.LTR)
        } ?: localized.getString(R.string.sms_notification_unknown_sender)
        val avatar = contact?.photo ?: fallbackAvatar(contact?.name.orEmpty())
        val sender = Person.Builder().setName(name).setKey(threadId.toString())
            .setUri(contact?.lookupUri?.toString())
            .setIcon(IconCompat.createWithBitmap(avatar)).build()
        val self = Person.Builder().setName(localized.getString(R.string.sms_notification_you)).build()
        val style = NotificationCompat.MessagingStyle(self).setGroupConversation(false)
        val generic = localized.getString(R.string.sms_notification_body)
        messages.forEach { style.addMessage(if (options.previews) it.body.take(MAX_PREVIEW) else generic, it.date, sender) }
        val preview = if (options.previews) latest.body.take(MAX_PREVIEW) else generic
        val compact = RemoteViews(localized.packageName, R.layout.notification_sms_compact).apply {
            setImageViewBitmap(R.id.sms_notification_avatar, avatar)
            setTextViewText(R.id.sms_notification_sender, name)
            setTextViewText(R.id.sms_notification_preview, preview)
        }

        val open = contentIntent("thread", threadId.toString())
        val publicVersion = base(localized, channel).setContentTitle(localized.getString(R.string.app_name))
            .setContentText(generic).setWhen(latest.date).setShowWhen(true).setContentIntent(open)
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC).build()
        val builder = base(localized, channel)
            .setContentTitle(name)
            .setContentText(preview)
            .setStyle(style)
            .setCustomContentView(compact)
            .addPerson(sender)
            .setWhen(latest.date)
            .setShowWhen(true)
            .setNumber(unread.size)
            .setContentIntent(open)
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setPublicVersion(publicVersion)
            .setGroup(GROUP)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setOnlyAlertOnce(!alert)
            .setSilent(!alert)
        if (Build.VERSION.SDK_INT < 28) builder.setLargeIcon(avatar)
        if (Build.VERSION.SDK_INT < 26) {
            builder.setPriority(NotificationCompat.PRIORITY_HIGH)
            if (alert && options.sound) builder.setSound(sound ?: RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION))
            if (alert && options.vibration) builder.setVibrate(VIBRATION)
        }
        builder.extras.putLong(FIRST_ID, unread.first)
        builder.extras.putLong(LAST_ID, unread.recent.last())
        builder.extras.putLong(LAST_DATE, messages.firstOrNull { it.id == unread.recent.last() }?.date ?: 0L)
        val firstId = unread.first.toString()
        val lastId = unread.recent.last().toString()
        if (smsDestination(latest.address) != null && !declaresNoSmsReplies(latest.body) && access.snapshot().canSend) {
            val label = localized.getString(R.string.sms_notification_reply)
            builder.addAction(
                action(label, SmsNotificationActionReceiver.REPLY, threadId, firstId, lastId, UUID.randomUUID().toString())
                    .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_REPLY)
                    .addRemoteInput(RemoteInput.Builder(SmsNotificationActionReceiver.REPLY_TEXT).setLabel(label).build())
                    .build(),
            )
        }
        builder.addAction(
            action(localized.getString(R.string.sms_notification_mark_read), SmsNotificationActionReceiver.READ, threadId, firstId, lastId)
                .setSemanticAction(NotificationCompat.Action.SEMANTIC_ACTION_MARK_AS_READ)
                .build(),
        )
        if (AuthenticationDetector.codeForCopy(latest.body) != null) {
            builder.addAction(
                action(localized.getString(R.string.sms_copy_otp), SmsNotificationActionReceiver.COPY, threadId, latest.id.toString()).build(),
            )
        }
        if (Build.VERSION.SDK_INT >= 26 && previous != null && previous.notification.channelId != channel) {
            manager.cancel(tag, ID)
        }
        manager.notify(tag, ID, builder.build())
        return true
    }

    private fun fallbackAvatar(name: String): Bitmap {
        val size = 64
        val center = size / 2f
        val bitmap = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bitmap)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = 0xff373739.toInt() }
        canvas.drawCircle(center, center, center, paint)
        val initial = name.firstOrNull(Char::isLetter)
        val foreground = 0xffe2e2e4.toInt()
        if (initial == null) {
            ContextCompat.getDrawable(context, R.drawable.ic_person)?.mutate()?.apply {
                setTint(foreground)
                setBounds(14, 14, size - 14, size - 14)
                draw(canvas)
            }
        } else {
            paint.color = foreground
            paint.typeface = Typeface.DEFAULT_BOLD
            paint.textSize = center
            paint.textAlign = Paint.Align.CENTER
            canvas.drawText(initial.uppercase(), center, center - (paint.ascent() + paint.descent()) / 2, paint)
        }
        return bitmap
    }

    private fun acknowledgeReply(current: ActiveThread) {
        val localized = localizedContext()
        val channel = if (Build.VERSION.SDK_INT >= 26) current.notification.notification.channelId else CHANNEL_LEGACY
        val notification = base(localized, channel)
            .setContentTitle(localized.getString(R.string.app_name))
            .setContentText(localized.getString(R.string.sms_notification_reply_sent))
            .setContentIntent(contentIntent("thread", current.threadId.toString()))
            .setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
            .setOnlyAlertOnce(true)
            .setGroup(GROUP)
            .setSilent(true)
            .setTimeoutAfter(1500)
            .build()
        manager.notify(current.notification.tag, ID, notification)
        if (Build.VERSION.SDK_INT < 26) manager.cancel(current.notification.tag, ID)
    }

    private fun action(label: String, action: String, threadId: Long, vararg keys: String): NotificationCompat.Action.Builder {
        val uri = Uri.Builder().scheme("persiansms").authority("notification").appendPath(threadId.toString())
        keys.forEach { uri.appendPath(it) }
        val intent = Intent(action, uri.build(), context, SmsNotificationActionReceiver::class.java)
        val flags = when {
            action != SmsNotificationActionReceiver.REPLY -> PendingIntent.FLAG_IMMUTABLE
            Build.VERSION.SDK_INT >= 31 -> PendingIntent.FLAG_MUTABLE
            else -> 0
        }
        return NotificationCompat.Action.Builder(0, label, PendingIntent.getBroadcast(context, 0, intent, flags))
            .setAuthenticationRequired(true)
            .setAllowGeneratedReplies(false)
            .setShowsUserInterface(false)
    }

    private fun activeThreads(snapshot: Array<StatusBarNotification>): List<ActiveThread> = snapshot.mapNotNull { active ->
        val thread = active.tag?.takeIf { it.startsWith(THREAD_PREFIX) }
            ?.removePrefix(THREAD_PREFIX)?.toLongOrNull() ?: return@mapNotNull null
        val extras = active.notification.extras
        ActiveThread(thread, extras.getLong(FIRST_ID), extras.getLong(LAST_ID), active)
            .takeIf { it.firstId > 0 && it.lastId >= it.firstId }
    }

    private fun updateSummary(count: Int, snapshot: Array<StatusBarNotification>) {
        val summary = snapshot.firstOrNull { it.tag == GROUP_SUMMARY }
        if (count == 0) {
            if (summary != null) manager.cancel(GROUP_SUMMARY, ID)
            return
        }
        val localized = localizedContext()
        if (summary?.notification?.extras?.getInt(UNREAD_COUNT) == count &&
            summary.notification.extras.getString(SUMMARY_LANGUAGE) == localized.resources.configuration.locales.toLanguageTags()
        ) return
        val channel = if (Build.VERSION.SDK_INT >= 26) summaryChannel(localized) else CHANNEL_SUMMARY
        val builder = base(localized, channel)
            .setContentTitle(localized.getString(R.string.app_name))
            .setContentText(localized.resources.getQuantityString(R.plurals.sms_notification_unread, count, count))
            .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
            .setContentIntent(contentIntent("inbox", "0"))
            .setGroup(GROUP)
            .setGroupSummary(true)
            .setGroupAlertBehavior(NotificationCompat.GROUP_ALERT_CHILDREN)
            .setOnlyAlertOnce(true)
        builder.extras.putInt(UNREAD_COUNT, count)
        builder.extras.putString(SUMMARY_LANGUAGE, localized.resources.configuration.locales.toLanguageTags())
        manager.notify(GROUP_SUMMARY, ID, builder.build())
    }

    @androidx.annotation.RequiresApi(26)
    private suspend fun updateLauncherBadge(
        unread: Int,
        notifiedUnread: Int,
        snapshot: Array<StatusBarNotification>,
        options: NotificationSettings?,
    ) {
        val remaining = unread - notifiedUnread
        if (remaining <= 0) {
            clearLauncherBadge(snapshot)
            return
        }
        val existing = snapshot.firstOrNull { it.tag == LAUNCHER_BADGE }?.notification
        val localized = localizedContext()
        val language = localized.resources.configuration.locales.toLanguageTags()
        val incomingChannel = manager.getNotificationChannel(channel(options ?: loadOptions(), localized))
        if (incomingChannel == null || !incomingChannel.canShowBadge() ||
            incomingChannel.importance == NotificationManager.IMPORTANCE_NONE
        ) {
            clearLauncherBadge(snapshot)
            return
        }
        if (existing == null && lastLauncherUnread == unread) return
        lastLauncherUnread = unread
        if (existing?.number == remaining && existing.extras.getInt(UNREAD_COUNT) == unread &&
            existing.extras.getString(SUMMARY_LANGUAGE) == language
        ) return
        val badgeChannel = NotificationChannel(
            CHANNEL_LAUNCHER_BADGE, localized.getString(R.string.sms_channel_launcher_badge), NotificationManager.IMPORTANCE_MIN,
        )
        badgeChannel.setShowBadge(true)
        badgeChannel.setSound(null, null)
        manager.createNotificationChannel(badgeChannel)
        val builder = base(localized, CHANNEL_LAUNCHER_BADGE)
            .setContentTitle(localized.getString(R.string.app_name))
            .setContentText(localized.resources.getQuantityString(R.plurals.sms_notification_unread, unread, unread))
            .setContentIntent(contentIntent("inbox", "0"))
            .setVisibility(NotificationCompat.VISIBILITY_SECRET)
            .setOnlyAlertOnce(true)
            .setLocalOnly(true)
            .setShowWhen(false)
            .setNumber(remaining)
        builder.extras.putInt(UNREAD_COUNT, unread)
        builder.extras.putString(SUMMARY_LANGUAGE, language)
        manager.notify(LAUNCHER_BADGE, ID, builder.build())
    }

    private fun clearLauncherBadge(snapshot: Array<StatusBarNotification>) {
        lastLauncherUnread = null
        if (snapshot.any { it.tag == LAUNCHER_BADGE }) manager.cancel(LAUNCHER_BADGE, ID)
    }

    private fun base(localized: Context, channel: String) = NotificationCompat.Builder(localized, channel)
        .setSmallIcon(R.drawable.ic_mark)
        .setCategory(NotificationCompat.CATEGORY_MESSAGE)
        .setAllowSystemGeneratedContextualActions(false)

    private fun postNotice(tag: String, title: Int, body: Int, path: String, destination: String) {
        if (!enabled()) return
        val localized = localizedContext()
        if (Build.VERSION.SDK_INT >= 26) legacyChannel(localized)
        manager.notify(
            tag, ID,
            base(localized, CHANNEL_LEGACY).setContentTitle(localized.getString(title))
                .setContentText(localized.getString(body)).setVisibility(NotificationCompat.VISIBILITY_PRIVATE)
                .setContentIntent(contentIntent(path, destination)).setAutoCancel(true).setOnlyAlertOnce(true).build(),
        )
    }

    private fun contentIntent(path: String, destination: String): PendingIntent {
        val link = Uri.Builder().scheme("persiansms").authority("message").appendPath(path).appendPath(destination).build()
        val intent = Intent(Intent.ACTION_VIEW, link, context, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP)
        return PendingIntent.getActivity(context, 0, intent, PendingIntent.FLAG_IMMUTABLE)
    }

    private fun channel(options: NotificationSettings, localized: Context): String {
        val label = when {
            options.sound && options.vibration -> R.string.sms_channel
            options.sound -> R.string.sms_channel_sound
            options.vibration -> R.string.sms_channel_vibration
            else -> R.string.sms_channel_silent
        }
        val id = "sms_messages_${if (options.sound) 1 else 0}${if (options.vibration) 1 else 0}"
        if (Build.VERSION.SDK_INT >= 26) {
            val legacy = manager.getNotificationChannel(CHANNEL_LEGACY)
            if (legacy?.importance == NotificationManager.IMPORTANCE_NONE) return CHANNEL_LEGACY
            if (options.sound && options.vibration && legacy != null &&
                ((Build.VERSION.SDK_INT >= 29 && legacy.hasUserSetImportance()) ||
                    (Build.VERSION.SDK_INT >= 30 && legacy.hasUserSetSound()) || legacy.shouldVibrate())
            ) return CHANNEL_LEGACY
            val channel = NotificationChannel(id, localized.getString(label), NotificationManager.IMPORTANCE_HIGH)
            channel.setSound(
                RingtoneManager.getDefaultUri(RingtoneManager.TYPE_NOTIFICATION).takeIf { options.sound },
                AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION).build(),
            )
            if (options.vibration) channel.vibrationPattern = VIBRATION
            channel.enableVibration(options.vibration)
            channel.setShowBadge(true)
            manager.createNotificationChannel(channel)
        }
        return id
    }

    @androidx.annotation.RequiresApi(26)
    private fun conversationSoundChannel(base: String, threadId: Long, address: String, sound: Uri, localized: Context): String {
        val standard = manager.getNotificationChannel(base) ?: return base
        if (standard.sound == null || standard.importance == NotificationManager.IMPORTANCE_NONE) return base
        val soundId = fingerprint(listOf(sound.toString().toByteArray())).take(16)
        val id = "${base}_thread_${threadId}_$soundId"
        val name = localized.getString(R.string.sms_thread_notification_channel, address)
        val channel = NotificationChannel(id, name, standard.importance)
        channel.setSound(sound, standard.audioAttributes)
        standard.vibrationPattern?.let { channel.vibrationPattern = it }
        channel.enableVibration(standard.shouldVibrate())
        channel.setShowBadge(standard.canShowBadge())
        manager.createNotificationChannel(channel)
        return id
    }

    private suspend fun loadConversationSound(threadId: Long): Uri? = try {
        settings.loadThreadPreferences(threadId).sound
    } catch (_: IOException) {
        null
    }

    private fun legacyChannel(localized: Context) {
        if (Build.VERSION.SDK_INT >= 26) {
            manager.createNotificationChannel(
                NotificationChannel(CHANNEL_LEGACY, localized.getString(R.string.sms_channel), NotificationManager.IMPORTANCE_DEFAULT),
            )
        }
    }

    private fun summaryChannel(localized: Context): String {
        if (Build.VERSION.SDK_INT >= 26) {
            val channel = NotificationChannel(CHANNEL_SUMMARY, localized.getString(R.string.sms_channel_summary), NotificationManager.IMPORTANCE_LOW)
            channel.setSound(null, null)
            channel.setShowBadge(false)
            manager.createNotificationChannel(channel)
        }
        return CHANNEL_SUMMARY
    }

    fun localizedContext(): Context {
        val locales = LocaleManagerCompat.getApplicationLocales(context)
        if (locales.isEmpty) return context
        return context.createConfigurationContext(Configuration(context.resources.configuration).apply {
            setLocales(locales.unwrap() as android.os.LocaleList)
        })
    }

    private suspend fun loadOptions(): NotificationSettings = try {
        settings.load().notifications
    } catch (_: IOException) {
        NotificationSettings(previews = false)
    }

    private suspend fun isMuted(threadId: Long): Boolean = try {
        settings.isThreadMuted(threadId)
    } catch (_: IOException) {
        false
    }

    private data class ActiveThread(
        val threadId: Long,
        val firstId: Long,
        val lastId: Long,
        val notification: StatusBarNotification,
    )

    private companion object {
        const val ID = 0
        const val MAX_MESSAGES = 25
        const val MAX_PREVIEW = 500
        const val CHANNEL_LEGACY = "incoming_messages"
        const val CHANNEL_SUMMARY = "sms_message_summary"
        const val CHANNEL_LAUNCHER_BADGE = "sms_launcher_badge"
        const val GROUP = "sms_conversations"
        const val GROUP_SUMMARY = "sms-conversations-summary"
        const val LAUNCHER_BADGE = "sms-launcher-badge"
        const val THREAD_PREFIX = "sms-thread-"
        const val FIRST_ID = "org.persiansms.app.notification.FIRST_ID"
        const val LAST_ID = "org.persiansms.app.notification.LAST_ID"
        const val LAST_DATE = "org.persiansms.app.notification.last_date"
        const val UNREAD_COUNT = "org.persiansms.app.notification.UNREAD_COUNT"
        const val SUMMARY_LANGUAGE = "org.persiansms.app.notification.SUMMARY_LANGUAGE"
        val VIBRATION = longArrayOf(0, 180, 100, 180)
    }
}
