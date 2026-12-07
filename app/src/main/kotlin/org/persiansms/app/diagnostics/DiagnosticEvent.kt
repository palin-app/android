package org.persiansms.app.diagnostics

import android.database.sqlite.SQLiteException
import android.os.Build
import org.json.JSONArray
import org.json.JSONObject
import org.persiansms.app.BuildConfig
import org.persiansms.app.sms.classification.Classification
import org.persiansms.app.sms.classification.ClassificationReason
import org.persiansms.app.sms.classification.PalinRoutingClassifier
import org.persiansms.app.sms.classification.PalinModel
import java.io.IOException

internal enum class DiagnosticSeverity { INFO, WARNING, ERROR, FATAL }

internal enum class DiagnosticCategory { APP, SMS, DATABASE, PERMISSION, CLASSIFIER, PERFORMANCE, NOTIFICATIONS, QUEUES, RECOVERY }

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
    LIFECYCLE(DiagnosticSeverity.INFO, DiagnosticCategory.APP),
    NAVIGATION(DiagnosticSeverity.INFO, DiagnosticCategory.APP),
    SMS_OPERATION(DiagnosticSeverity.INFO, DiagnosticCategory.SMS),
    NOTIFICATION(DiagnosticSeverity.INFO, DiagnosticCategory.NOTIFICATIONS),
    DATABASE_OPERATION(DiagnosticSeverity.INFO, DiagnosticCategory.DATABASE),
    PERMISSION_RESULT(DiagnosticSeverity.INFO, DiagnosticCategory.PERMISSION),
    ADAPTIVE_OPERATION(DiagnosticSeverity.INFO, DiagnosticCategory.CLASSIFIER),
    QUEUE_OPERATION(DiagnosticSeverity.INFO, DiagnosticCategory.QUEUES),
    RECOVERY_OPERATION(DiagnosticSeverity.INFO, DiagnosticCategory.RECOVERY),
    LOG_AGGREGATE(DiagnosticSeverity.INFO, DiagnosticCategory.PERFORMANCE),
}

internal enum class DiagnosticComponent {
    APP, ACCESS, DATABASE, TELEPHONY, TRANSPORT, HISTORY, CLASSIFIER, BACKUP, SETTINGS,
    NOTIFICATIONS, ADAPTIVE, UNSUBSCRIBE, RECOVERY,
}

internal enum class DiagnosticStage {
    CREATE, FOREGROUND, BACKGROUND, INBOX, SPAM, SETTINGS, THREAD, COMPOSE,
    ROLE, PERMISSIONS, RECEIVE, SEND, DELIVERY, READ, DELETE, ARCHIVE, RESTORE, ROUTE, POST, REPLY, COPY_CODE,
    SCAN, FEEDBACK, RULE_UPDATE, LEARN, PREPARE, DISPATCH, RESUME, PAUSE, CANCEL, REPLAY, EXIT, BUFFER,
}

internal enum class DiagnosticResult {
    STARTED, OK, FAILED, DENIED, REVOKED, CANCELLED, PAUSED, RETRY, SKIPPED, REJECTED, NO_SERVICE,
    RADIO_OFF, LIMIT, SIM_UNAVAILABLE, TIMEOUT, INVALID_DESTINATION, NATIVE_CRASH, JAVA_CRASH, INITIALIZATION_FAILURE, ANR,
}

internal enum class DiagnosticMetric {
    ROWS_PER_SECOND, WORKERS, CACHE_HITS, CACHE_LOOKUPS, DATABASE_MS, HEAP_MIB,
    THROTTLED_PAGES, DROPPED, SUPPRESSED, LEARNING_INELIGIBLE, LEARNING_LIMIT, LEARNING_DUPLICATE,
    ROUTE_CONTACT, ROUTE_PERMISSION, ROUTE_NEGATIVE_FEEDBACK, ROUTE_REPLIED, ROUTE_MANUAL_KEEP,
    ROUTE_PROMOTION, ROUTE_ADDED, ROUTE_RESTORED,
}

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
    val operationId: Long? = null,
    val stage: DiagnosticStage? = null,
    val result: DiagnosticResult? = null,
    val metrics: Map<DiagnosticMetric, Long> = emptyMap(),
    val stack: List<String> = emptyList(),
    val recordedModelId: String? = null,
) {
    fun json() = JSONObject().apply {
        put("timestamp", timestamp)
        put("severity", severity.name)
        put("category", kind.category.name)
        put("event", kind.name)
        put("component", component.name)
        put("appVersion", appVersion)
        put("classifierVersion", classifierVersion)
        if (PalinRoutingClassifier.representsPalin(classifierVersion)) {
            put("modelId", recordedModelId ?: PalinModel.ID)
            put("modelVersion", PalinModel.RELEASE_VERSION)
        }
        put("deviceModel", deviceModel)
        put("androidVersion", androidVersion)
        put("apiLevel", apiLevel)
        error?.let { put("error", it.name) }
        classification?.let { put("classification", it.name) }
        if (rules.isNotEmpty()) put("rules", JSONArray(rules.map { it.name }))
        archived?.let { put("archived", it) }
        durationMs?.let { put("durationMs", it) }
        count?.let { put("count", it) }
        frame?.let { put("frame", it) }
        operationId?.let { put("operationId", it.toString()) }
        stage?.let { put("stage", it.name) }
        result?.let { put("result", it.name) }
        if (metrics.isNotEmpty()) put("metrics", JSONObject().apply { metrics.forEach { (key, value) -> put(key.name, value) } })
        if (stack.isNotEmpty()) put("stack", JSONArray(stack))
    }

    val severity: DiagnosticSeverity
        get() = when {
            kind.severity >= DiagnosticSeverity.ERROR -> kind.severity
            result == DiagnosticResult.FAILED -> DiagnosticSeverity.ERROR
            result in warningResults -> DiagnosticSeverity.WARNING
            else -> kind.severity
        }

    fun searchText() = listOfNotNull(
        kind.name, kind.category.name, severity.name, component.name, stage?.name, result?.name, operationId?.toString(),
        error?.name, classification?.name, rules.joinToString(" ") { it.name }, frame,
        appVersion, classifierVersion.toString(), deviceModel, androidVersion,
        metrics.entries.joinToString(" ") { "${it.key.name}=${it.value}" }, stack.joinToString(" "),
    ).joinToString(" ")

    companion object {
        private val publicMetadata = Regex("[\\p{L}\\p{N} ._()+/-]{1,80}")
        private val warningResults = setOf(
            DiagnosticResult.DENIED, DiagnosticResult.REVOKED, DiagnosticResult.RETRY, DiagnosticResult.REJECTED, DiagnosticResult.NO_SERVICE,
            DiagnosticResult.RADIO_OFF, DiagnosticResult.LIMIT, DiagnosticResult.SIM_UNAVAILABLE, DiagnosticResult.TIMEOUT,
        )
        private val appFrame = Regex("org\\.persiansms\\.app\\.[A-Za-z0-9_$.]{1,145}:\\d{1,6}")
        private val stackFrame = Regex("org\\.persiansms\\.app\\.[A-Za-z0-9_$.]{1,145}#[A-Za-z0-9_$<>-]{1,64}:\\d{1,6}")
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
            operationId: Long? = null,
            stage: DiagnosticStage? = null,
            result: DiagnosticResult? = null,
            metrics: Map<DiagnosticMetric, Long> = emptyMap(),
            failure: DiagnosticError? = error?.let { DiagnosticError.of(it) },
        ) = DiagnosticEvent(
            timestamp, kind, component, BuildConfig.VERSION_NAME, PalinRoutingClassifier.activeVersion,
            deviceModel, androidVersion, Build.VERSION.SDK_INT, failure,
            classification, rules.take(24), archived, durationMs, count, null,
            operationId, stage, result, metrics, sanitizedStack(error),
        )

        private fun sanitizedStack(error: Throwable?): List<String> = runCatching {
            error?.stackTrace?.asSequence()?.take(64)?.mapNotNull {
                "${it.className}#${it.methodName}:${it.lineNumber}".takeIf(stackFrame::matches)
            }?.take(8)?.toList().orEmpty()
        }.getOrDefault(emptyList())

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
                (0 until minOf(rules?.length() ?: 0, 24)).mapNotNull {
                    val code = rules?.optString(it)
                    when (code) {
                        ClassificationReason.PALIN_SCORE.storedCode, "PALAY_SCORE" -> ClassificationReason.PALIN_SCORE
                        "PALAY_ADAPTIVE" -> ClassificationReason.PALIN_ADAPTIVE
                        else -> enumValue<ClassificationReason>(code)
                    }
                },
                if (json.has("archived")) json.optBoolean("archived") else null,
                json.optLong("durationMs", -1).takeIf { it >= 0 },
                json.optInt("count", -1).takeIf { it >= 0 },
                json.optString("frame").takeIf(appFrame::matches),
                json.optString("operationId").toLongOrNull()?.takeIf { it > 0L },
                enumValue<DiagnosticStage>(json.optString("stage")),
                enumValue<DiagnosticResult>(json.optString("result")),
                json.optJSONObject("metrics")?.let { values ->
                    DiagnosticMetric.entries.mapNotNull { key -> values.optLong(key.name, -1).takeIf { it >= 0 }?.let { key to it } }.toMap()
                }.orEmpty(),
                json.optJSONArray("stack")?.let { frames ->
                    (0 until minOf(frames.length(), 8)).mapNotNull { frames.optString(it).takeIf(stackFrame::matches) }
                }.orEmpty(),
                json.optString("modelId").takeIf { it == PalinModel.ID || it == "palay" },
            )
        }.getOrNull()

        private inline fun <reified T : Enum<T>> enumValue(name: String?): T? =
            enumValues<T>().firstOrNull { it.name == name }

        private fun safeMetadata(value: String) = value.takeIf(publicMetadata::matches) ?: "unknown"
    }
}
