package org.persiansms.app.data

import android.content.Context
import android.net.Uri
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.core.stringSetPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import org.json.JSONArray
import org.json.JSONObject
import org.persiansms.app.text.PersianSearch

internal enum class ThemeMode(val key: String) {
    System("system"),
    Light("light"),
    Dark("dark"),
    Amoled("amoled"),
}

private val defaultTheme = ThemeMode.Dark

internal enum class CalendarMode(val key: String, val calendarType: String?) {
    Automatic("automatic", null),
    Persian("persian", "persian"),
    Gregorian("gregorian", "gregory"),
}

internal data class AppSettings(
    val onboardingComplete: Boolean = false,
    val theme: ThemeMode = defaultTheme,
    val languageInitialized: Boolean = false,
    val messageTextScale: Float = 1f,
    val notifications: NotificationSettings = NotificationSettings(),
    val notificationPermissionRequested: Boolean = false,
    val calendar: CalendarMode = CalendarMode.Automatic,
    val conversationStyle: ConversationStyle = ConversationStyle(),
)

internal data class NotificationSettings(
    val sound: Boolean = true,
    val vibration: Boolean = true,
    val previews: Boolean = true,
)

internal enum class NotificationOption(val key: Preferences.Key<Boolean>) {
    Sound(booleanPreferencesKey("notification_sound")),
    Vibration(booleanPreferencesKey("notification_vibration")),
    Previews(booleanPreferencesKey("notification_previews")),
}

internal enum class InboxOrder { Newest, Oldest }

internal enum class InboxReadFilter {
    All, Unread, Read;

    fun matches(unread: Int): Boolean = when (this) {
        All -> true
        Unread -> unread > 0
        Read -> unread == 0
    }
}

internal data class InboxFilters(
    val sim: Int? = null,
    val order: InboxOrder = InboxOrder.Newest,
    val read: InboxReadFilter = InboxReadFilter.All,
    val pinnedOnly: Boolean = false,
) {
    val hasRestrictions: Boolean get() = sim != null || read != InboxReadFilter.All || pinnedOnly
}

internal data class InboxPreferences(
    val filters: InboxFilters = InboxFilters(),
    val pinned: Set<Long> = emptySet(),
    val muted: Set<Long> = emptySet(),
    val categories: Map<Long, String> = emptyMap(),
    val folders: List<String> = emptyList(),
    val selectedFolder: String? = null,
) {
    val folderNames: List<String> = (folders + categories.values).filter(String::isNotBlank).distinct()
    val threadsByFolder: Map<String, Set<Long>> by lazy {
        categories.entries.groupBy({ it.value }, { it.key }).mapValues { (_, ids) -> ids.toSet() }
    }
}

internal data class ThreadDraft(val body: String = "")

internal enum class ThreadAppearance { Default, Calm, Contrast }

internal data class ThreadPreferences(
    val visual: ConversationStyle? = null,
    val sound: Uri? = null,
    val sendingSim: Int? = null,
) {
    fun resolveStyle(global: ConversationStyle): ConversationStyle = visual ?: global
}

internal val messageTextScaleRange = 0.875f..2f

private val Context.settingsStore by preferencesDataStore(name = "settings")
private val onboardingKey = booleanPreferencesKey("onboarding_complete")
private val themeKey = stringPreferencesKey("theme_mode")
private val calendarKey = stringPreferencesKey("calendar_mode")
private val conversationStyleKey = stringPreferencesKey("global_conversation_style")
private val languageInitializedKey = booleanPreferencesKey("language_initialized")
private val messageTextScaleKey = floatPreferencesKey("message_text_scale")
private val threadCategoriesKey = stringPreferencesKey("thread_categories")
private val inboxFoldersKey = stringPreferencesKey("inbox_folders")
private val inboxFolderKey = stringPreferencesKey("inbox_folder")
private val inboxSimKey = intPreferencesKey("inbox_sim")
private val inboxOrderKey = stringPreferencesKey("inbox_order")
private val inboxReadKey = stringPreferencesKey("inbox_read_filter")
private val inboxPinnedOnlyKey = booleanPreferencesKey("inbox_pinned_only")
private val pinnedThreadsKey = stringSetPreferencesKey("inbox_pinned_threads")
private val mutedThreadsKey = stringSetPreferencesKey("notification_muted_threads")
private val notificationPermissionRequestedKey = booleanPreferencesKey("notification_permission_requested")

internal class SettingsRepository(
    context: Context,
    private val store: DataStore<Preferences> = context.applicationContext.settingsStore,
) {

    private data class InboxFields(
        val sim: Int?,
        val order: String?,
        val read: String?,
        val pinnedOnly: Boolean?,
        val pinned: Set<String>,
        val muted: Set<String>,
        val categories: String?,
        val folders: String?,
        val folder: String?,
    )

    val inboxPreferences = store.data.map {
        InboxFields(
            it[inboxSimKey], it[inboxOrderKey], it[inboxReadKey], it[inboxPinnedOnlyKey],
            it[pinnedThreadsKey].orEmpty(), it[mutedThreadsKey].orEmpty(),
            it[threadCategoriesKey], it[inboxFoldersKey], it[inboxFolderKey],
        )
    }.distinctUntilChanged().map { fields ->
        InboxPreferences(
            filters = InboxFilters(
                sim = fields.sim,
                order = InboxOrder.entries.firstOrNull { it.name == fields.order } ?: InboxOrder.Newest,
                read = InboxReadFilter.entries.firstOrNull { it.name == fields.read } ?: InboxReadFilter.All,
                pinnedOnly = fields.pinnedOnly ?: false,
            ),
            pinned = fields.pinned.mapNotNull(String::toLongOrNull).toSet(),
            muted = fields.muted.mapNotNull(String::toLongOrNull).toSet(),
            categories = fields.categories.asJson().let { categories ->
                categories.keys().asSequence().mapNotNull { key ->
                    key.toLongOrNull()?.let { id -> id to categories.optString(key) }
                }.toMap()
            },
            folders = fields.folders.toInboxFolders(),
            selectedFolder = fields.folder,
        )
    }.distinctUntilChanged().flowOn(Dispatchers.Default)

    suspend fun setInboxFilters(filters: InboxFilters) {
        store.edit {
            it[inboxOrderKey] = filters.order.name
            it[inboxReadKey] = filters.read.name
            it[inboxPinnedOnlyKey] = filters.pinnedOnly
        }
    }

    suspend fun selectInboxSim(id: Int?) {
        store.edit {
            it.remove(inboxFolderKey)
            if (id == null) it.remove(inboxSimKey) else it[inboxSimKey] = id
        }
    }

    suspend fun openInboxFolder(name: String, create: Boolean) {
        store.edit {
            val folder = if (create) it.ensureInboxFolder(name) else {
                val saved = it.savedInboxFolders()
                if (name !in saved) {
                    if (name !in it[threadCategoriesKey].asJson().folderNames()) return@edit
                    it[inboxFoldersKey] = JSONArray(saved + name).toString()
                }
                name
            }
            it.remove(inboxSimKey)
            it[inboxFolderKey] = folder
        }
    }

    suspend fun renameInboxFolder(name: String, replacement: String): Boolean =
        replaceInboxFolder(name, replacement)

    suspend fun deleteInboxFolder(name: String) {
        replaceInboxFolder(name, replacement = null)
    }

    suspend fun addThreadsToFolder(folder: String, ids: Set<Long>): Boolean {
        var exists = false
        store.edit {
            val categories = it[threadCategoriesKey].asJson()
            val saved = it.savedInboxFolders()
            exists = folder in saved || folder in categories.folderNames()
            if (!exists) return@edit
            if (folder !in saved) it[inboxFoldersKey] = JSONArray(saved + folder).toString()
            ids.forEach { id -> categories.put(id.toString(), folder) }
            it[threadCategoriesKey] = categories.toString()
        }
        return exists
    }

    suspend fun removeThreadFromFolder(folder: String, id: Long) {
        store.edit {
            val categories = it[threadCategoriesKey].asJson()
            val key = id.toString()
            if (categories.optString(key) != folder) return@edit
            val saved = it.savedInboxFolders()
            if (folder !in saved) it[inboxFoldersKey] = JSONArray(saved + folder).toString()
            categories.remove(key)
            it[threadCategoriesKey] = categories.toString()
        }
    }

    private suspend fun replaceInboxFolder(name: String, replacement: String?): Boolean {
        var duplicate = false
        store.edit {
            val categories = it[threadCategoriesKey].asJson()
            val folders = (it.savedInboxFolders() + categories.folderNames()).distinct()
            if (name !in folders || name == replacement) return@edit
            if (replacement != null) {
                val normalized = PersianSearch.normalize(replacement)
                duplicate = folders.any { folder -> folder != name && PersianSearch.normalize(folder) == normalized }
                if (duplicate) return@edit
            }
            it[inboxFoldersKey] = JSONArray(folders.mapNotNull { folder ->
                if (folder == name) replacement else folder
            }).toString()
            val members = categories.keys().asSequence().filter { key -> categories.optString(key) == name }.toList()
            for (key in members) {
                if (replacement == null) categories.remove(key) else categories.put(key, replacement)
            }
            it[threadCategoriesKey] = categories.toString()
            if (it[inboxFolderKey] == name) {
                if (replacement == null) it.remove(inboxFolderKey) else it[inboxFolderKey] = replacement
            }
        }
        return !duplicate
    }

    suspend fun setThreadsPinned(ids: Set<Long>, pinned: Boolean) {
        store.edit { it.updateThreads(pinnedThreadsKey, ids, pinned) }
    }

    fun threadPreferences(id: Long) = store.data.map { it[profileKey(id)] }.distinctUntilChanged()
        .map { it.toThreadPreferences() }.distinctUntilChanged().flowOn(Dispatchers.Default)

    suspend fun loadThreadPreferences(id: Long): ThreadPreferences = threadPreferences(id).first()

    suspend fun updateThreadPreferences(id: Long, transform: (ThreadPreferences) -> ThreadPreferences) {
        val key = profileKey(id)
        store.edit { preferences ->
            val profile = transform(preferences[key].toThreadPreferences())
            if (profile == ThreadPreferences()) preferences.remove(key)
            else preferences[key] = (profile.visual?.json()?.put("visual_override", true) ?: JSONObject())
                .put("sound", profile.sound?.toString())
                .put("sim", profile.sendingSim)
                .toString()
        }
    }

    suspend fun savedWallpapers(): Set<String> {
        val preferences = store.data.first()
        return buildSet {
            preferences[conversationStyleKey].wallpaper()?.let { add(it) }
            preferences.asMap().forEach { (key, value) ->
                if (key.name.startsWith("thread_profile_")) {
                    (value as? String).wallpaper()?.let { add(it) }
                }
            }
        }
    }

    suspend fun savedWallpapers(ids: Set<Long>): Set<String> {
        val preferences = store.data.first()
        return ids.mapNotNull { preferences[profileKey(it)].wallpaper() }.toSet()
    }

    suspend fun setThreadCategory(id: Long, value: String?) {
        store.edit {
            val categories = it[threadCategoriesKey].asJson()
            if (value == null) categories.remove(id.toString()) else categories.put(id.toString(), it.ensureInboxFolder(value))
            it[threadCategoriesKey] = categories.toString()
        }
    }

    private fun Preferences.savedInboxFolders(): List<String> = this[inboxFoldersKey].toInboxFolders()

    private fun String?.toInboxFolders(): List<String> {
        val saved = this ?: return emptyList()
        val array = runCatching { JSONArray(saved) }.getOrNull() ?: return emptyList()
        return List(array.length()) { index -> array.optString(index) }.filter(String::isNotBlank)
    }

    private fun MutablePreferences.ensureInboxFolder(name: String): String {
        val saved = savedInboxFolders()
        val categories = this[threadCategoriesKey].asJson()
        val normalized = PersianSearch.normalize(name)
        val folder = (saved.asSequence() + categories.folderNames())
            .firstOrNull { PersianSearch.normalize(it) == normalized } ?: name
        if (folder !in saved) this[inboxFoldersKey] = JSONArray(saved + folder).toString()
        return folder
    }

    private fun JSONObject.folderNames() = keys().asSequence().map { optString(it) }.filter(String::isNotBlank)

    suspend fun forgetThreads(ids: Set<Long>) {
        store.edit {
            it.updateThreads(pinnedThreadsKey, ids, false)
            it.updateThreads(mutedThreadsKey, ids, false)
            val categories = it[threadCategoriesKey].asJson()
            ids.forEach { id ->
                it.remove(profileKey(id))
                it.remove(draftKey(id))
                categories.remove(id.toString())
            }
            it[threadCategoriesKey] = categories.toString()
        }
    }

    suspend fun loadThreadDraft(id: Long): ThreadDraft {
        val json = store.data.first()[draftKey(id)].asJson()
        return ThreadDraft(json.optString("body"))
    }

    suspend fun saveThreadDraft(id: Long, draft: ThreadDraft) {
        val key = draftKey(id)
        store.edit {
            if (draft == ThreadDraft()) it.remove(key)
            else it[key] = JSONObject().put("body", draft.body).toString()
        }
    }

    private fun draftKey(id: Long) = stringPreferencesKey("thread_draft_$id")

    private fun profileKey(id: Long) = stringPreferencesKey("thread_profile_$id")

    private fun String?.asJson(): JSONObject = if (this == null) JSONObject() else try {
        JSONObject(this)
    } catch (_: org.json.JSONException) {
        JSONObject()
    }

    private fun String?.toThreadPreferences(): ThreadPreferences {
        val json = asJson()
        return ThreadPreferences(
            visual = ConversationStyle.read(json).takeIf { json.optBoolean("visual_override") || it != ConversationStyle() },
            sound = json.optString("sound").takeIf(String::isNotEmpty)?.let(Uri::parse),
            sendingSim = json.optInt("sim", -1).takeIf { it >= 0 },
        )
    }

    private fun String?.wallpaper(): String? = asJson().optString("photo").takeIf(wallpaperKey::matches)

    suspend fun load(): AppSettings = store.data.first().toSettings()

    suspend fun completeOnboarding(): AppSettings =
        store.edit { it[onboardingKey] = true }.toSettings()

    suspend fun setTheme(theme: ThemeMode): AppSettings =
        store.edit { it[themeKey] = theme.key }.toSettings()

    suspend fun setCalendar(calendar: CalendarMode): AppSettings =
        store.edit { it[calendarKey] = calendar.key }.toSettings()

    suspend fun setConversationStyle(style: ConversationStyle): AppSettings =
        store.edit { it[conversationStyleKey] = style.json().toString() }.toSettings()

    private fun Preferences.conversationStyle(): ConversationStyle =
        ConversationStyle.read(this[conversationStyleKey].asJson())

    suspend fun markLanguageInitialized(): AppSettings =
        store.edit { it[languageInitializedKey] = true }.toSettings()

    suspend fun setNotificationOption(option: NotificationOption, enabled: Boolean): AppSettings =
        store.edit { it[option.key] = enabled }.toSettings()

    suspend fun markNotificationPermissionRequested(): AppSettings =
        store.edit { it[notificationPermissionRequestedKey] = true }.toSettings()

    suspend fun isThreadMuted(threadId: Long): Boolean =
        threadId.toString() in store.data.first()[mutedThreadsKey].orEmpty()

    suspend fun setThreadMuted(threadId: Long, muted: Boolean) = setThreadsMuted(setOf(threadId), muted)

    suspend fun setThreadsMuted(ids: Set<Long>, muted: Boolean) {
        store.edit { it.updateThreads(mutedThreadsKey, ids, muted) }
    }

    private fun androidx.datastore.preferences.core.MutablePreferences.updateThreads(
        key: Preferences.Key<Set<String>>,
        ids: Set<Long>,
        enabled: Boolean,
    ) {
        val keys = ids.map(Long::toString)
        val threads = this[key].orEmpty()
        this[key] = if (enabled) threads + keys else threads - keys.toSet()
    }

    private fun Preferences.toSettings(): AppSettings = AppSettings(
        onboardingComplete = this[onboardingKey] ?: false,
        theme = ThemeMode.entries.find { it.key == this[themeKey] } ?: defaultTheme,
        calendar = CalendarMode.entries.find { it.key == this[calendarKey] } ?: CalendarMode.Automatic,
        conversationStyle = conversationStyle(),
        languageInitialized = this[languageInitializedKey] ?: false,
        messageTextScale = this[messageTextScaleKey]?.takeIf(Float::isFinite)?.coerceIn(messageTextScaleRange) ?: 1f,
        notifications = NotificationSettings(
            sound = this[NotificationOption.Sound.key] ?: true,
            vibration = this[NotificationOption.Vibration.key] ?: true,
            previews = this[NotificationOption.Previews.key] ?: true,
        ),
        notificationPermissionRequested = this[notificationPermissionRequestedKey] ?: false,
    )
}
