package org.persiansms.app.diagnostics

import android.database.sqlite.SQLiteException
import android.os.Build
import org.json.JSONObject
import org.persiansms.app.BuildConfig
import org.persiansms.app.sms.classification.Classification
import org.persiansms.app.sms.classification.ClassificationReason
import org.persiansms.app.sms.classification.OfflineMessageClassifier
import java.io.IOException

internal enum class DiagnosticSeverity { INFO, WARNING, ERROR, FATAL }

internal enum class DiagnosticCategory { APP, SMS, DATABASE, PERMISSION, CLASSIFIER, PERFORMANCE }

internal enum class DiagnosticKind(val severity: DiagnosticSeverity, val category: DiagnosticCategory) {
    CRASH(DiagnosticSeverity.FATAL, DiagnosticCategory.APP),
    ANR(DiagnosticSeverity.ERROR, DiagnosticCategory.PERFORMANCE),
    APP_ERROR(DiagnosticSeverity.ERROR, DiagnosticCategory.APP),
    SMS_RECEIVE_FAILED(DiagnosticSeverity.ERROR, DiagnosticCategory.SMS),
    SMS_SEND_FAILED(DiagnosticSeverity.ERROR, DiagnosticCategory.SMS),
    SMS_DELIVERY_FAILED(DiagnosticSeverity.WARNING, DiagnosticCategory.SMS),
    SMS_READ_FAILED(DiagnosticSeverity.ERROR, DiagnosticCategory.SMS),
    DATABASE_FAILED(DiagnosticSeverity.ERROR, DiagnosticCategory.DATABASE),
    PERMISSION_DENIED(DiagnosticSeverity.WARNING, DiagnosticCategory.PERMISSION),
    CLASSIFIER_DECISION(DiagnosticSeverity.INFO, DiagnosticCategory.CLASSIFIER),
    CLASSIFIER_FAILED(DiagnosticSeverity.WARNING, DiagnosticCategory.CLASSIFIER),
    HISTORY_PROGRESS(DiagnosticSeverity.INFO, DiagnosticCategory.CLASSIFIER),
    SLOW_OPERATION(DiagnosticSeverity.WARNING, DiagnosticCategory.PERFORMANCE),
}

internal enum class DiagnosticComponent { APP, ACCESS, DATABASE, TELEPHONY, TRANSPORT, HISTORY, CLASSIFIER, BACKUP, SETTINGS }

internal enum class DiagnosticError {
    PERMISSION, DATABASE, IO, INVALID_ARGUMENT, INVALID_STATE, OUT_OF_MEMORY, STACK_OVERFLOW, OTHER;

    companion object {
        fun of(error: Throwable): DiagnosticError = when (error) {
            is SecurityException -> PERMISSION
            is SQLiteException -> DATABASE
            is IOException -> IO
            is IllegalArgumentException -> INVALID_ARGUMENT
            is IllegalStateException -> INVALID_STATE
            is OutOfMemoryError -> OUT_OF_MEMORY
            is StackOverflowError -> STACK_OVERFLOW
            else -> OTHER
        }
    }
}

internal data class DiagnosticEvent(
    val timestamp: Long,
    val kind: DiagnosticKind,
    val component: DiagnosticComponent,
    val appVersion: String,
    val classifierVersion: Int,
    val deviceModel: String,
    val androidVersion: String,
    val apiLevel: Int,
    val error: DiagnosticError? = null,
    val classification: Classification? = null,
    val rules: List<ClassificationReason> = emptyList(),
    val archived: Boolean? = null,
    val durationMs: Long? = null,
    val count: Int? = null,
    val frame: String? = null,
) {
    fun json() = JSONObject().apply {
        put("timestamp", timestamp)
        put("severity", kind.severity.name)
        put("category", kind.category.name)
        put("event", kind.name)
        put("component", component.name)
        put("appVersion", appVersion)
        put("classifierVersion", classifierVersion)
        put("deviceModel", deviceModel)
        put("androidVersion", androidVersion)
        put("apiLevel", apiLevel)
        error?.let { put("error", it.name) }
        classification?.let { put("classification", it.name) }
        if (rules.isNotEmpty()) put("rules", org.json.JSONArray(rules.map { it.name }))
        archived?.let { put("archived", it) }
        durationMs?.let { put("durationMs", it) }
        count?.let { put("count", it) }
        frame?.let { put("frame", it) }
    }

    fun searchText() = listOfNotNull(
        kind.name, kind.category.name, kind.severity.name, component.name,
        error?.name, classification?.name, rules.joinToString(" ") { it.name }, frame,
        appVersion, classifierVersion.toString(), deviceModel, androidVersion,
    ).joinToString(" ")

    companion object {
        private val publicMetadata = Regex("[\\p{L}\\p{N} ._()+/-]{1,80}")
        private val appFrame = Regex("org\\.persiansms\\.app\\.[A-Za-z0-9_$.]{1,145}:\\d{1,6}")
        private val deviceModel = safeMetadata(Build.MODEL)
        private val androidVersion = safeMetadata(Build.VERSION.RELEASE)

        fun create(
            kind: DiagnosticKind,
            component: DiagnosticComponent,
            timestamp: Long = System.currentTimeMillis(),
            error: Throwable? = null,
            classification: Classification? = null,
            rules: List<ClassificationReason> = emptyList(),
            archived: Boolean? = null,
            durationMs: Long? = null,
            count: Int? = null,
        ) = DiagnosticEvent(
            timestamp, kind, component, BuildConfig.VERSION_NAME, OfflineMessageClassifier.VERSION,
            deviceModel, androidVersion, Build.VERSION.SDK_INT, error?.let { DiagnosticError.of(it) },
            classification, rules.take(24), archived, durationMs, count,
            if (kind == DiagnosticKind.CRASH) error?.stackTrace?.firstNotNullOfOrNull {
                "${it.className}:${it.lineNumber}".takeIf(appFrame::matches)
            } else null,
        )

        fun decode(line: String): DiagnosticEvent? = runCatching {
            val json = JSONObject(line)
            val rules = json.optJSONArray("rules")
            DiagnosticEvent(
                json.getLong("timestamp"),
                DiagnosticKind.valueOf(json.getString("event")),
                DiagnosticComponent.valueOf(json.getString("component")),
                safeMetadata(json.optString("appVersion")), json.getInt("classifierVersion"),
                safeMetadata(json.optString("deviceModel")), safeMetadata(json.optString("androidVersion")),
                json.getInt("apiLevel"), enumValue<DiagnosticError>(json.optString("error")),
                enumValue<Classification>(json.optString("classification")),
                (0 until minOf(rules?.length() ?: 0, 24)).mapNotNull { enumValue<ClassificationReason>(rules?.optString(it)) },
                if (json.has("archived")) json.optBoolean("archived") else null,
                json.optLong("durationMs", -1).takeIf { it >= 0 },
                json.optInt("count", -1).takeIf { it >= 0 },
                json.optString("frame").takeIf(appFrame::matches),
            )
        }.getOrNull()

        private inline fun <reified T : Enum<T>> enumValue(name: String?): T? =
            enumValues<T>().firstOrNull { it.name == name }

        private fun safeMetadata(value: String) = value.takeIf(publicMetadata::matches) ?: "unknown"
    }
}
