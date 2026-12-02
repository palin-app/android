package org.persiansms.app.diagnostics

internal class DiagnosticAdmission {
    private data class Key(
        val kind: DiagnosticKind,
        val component: DiagnosticComponent,
        val stage: DiagnosticStage?,
        val result: DiagnosticResult?,
        val failure: DiagnosticError?,
    )

    private val counts = HashMap<Key, Int>()
    private var windowEnd = 0L
    private var suppressed = 0L

    fun accept(
        kind: DiagnosticKind,
        component: DiagnosticComponent,
        stage: DiagnosticStage?,
        result: DiagnosticResult?,
        failure: DiagnosticError?,
        operationId: Long?,
        now: Long,
    ): Boolean {
        if (now >= windowEnd) {
            counts.clear()
            windowEnd = now + 2_000
        }
        val key = Key(kind, component, stage, result, failure)
        val count = counts[key] ?: 0
        val limit = when {
            kind.severity >= DiagnosticSeverity.ERROR || result == DiagnosticResult.FAILED -> 16
            operationId != null -> 12
            else -> 1
        }
        if (count < limit) {
            counts[key] = count + 1
            return true
        }
        suppressed++
        return false
    }

    fun takeSuppressed(): Long = suppressed.also { suppressed = 0 }

    fun reset() {
        counts.clear()
        windowEnd = 0
        suppressed = 0
    }
}
