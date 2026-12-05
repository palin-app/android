package org.persiansms.app.diagnostics.performance

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.layout
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.asContextElement
import kotlinx.coroutines.withContext

internal object Perf {
    fun isEnabled(): Boolean = PerformanceRecorder.enabled
    val recording get() = PerformanceRecorder.runningMode
    val parents = ThreadLocal<Long>()

    fun attach(activity: Activity) = PerformanceRecorder.attach(activity)
    fun detach(activity: Activity) = PerformanceRecorder.detach(activity)
    fun input() = PerformanceRecorder.input()
    fun screen(name: String) = PerformanceRecorder.screen(name)
    fun event(name: String, count: Int? = null, status: String? = null) =
        PerformanceRecorder.event(name, count, status)
    fun counter(name: String, count: Int = 1, status: String? = null) =
        PerformanceRecorder.counter(name, count, status)

    fun duration(name: String, elapsed: Long, status: String = "ok") =
        PerformanceRecorder.duration(name, elapsed, status)
}

internal inline fun <T> perfOperation(
    name: String,
    count: (T) -> Int? = { null },
    work: () -> T,
): T {
    if (!PerformanceRecorder.enabled) return work()
    val detailed = PerformanceRecorder.detailed
    val span = PerformanceRecorder.begin(name, if (detailed) Perf.parents.get() else null) ?: return work()
    val previous = if (detailed) Perf.parents.get() else null
    if (detailed) Perf.parents.set(span.id)
    try {
        return work().also { span.finish("ok", count(it)) }
    } catch (error: Throwable) {
        span.finish(if (error is CancellationException) "cancelled" else "error")
        throw error
    } finally {
        if (detailed) Perf.parents.set(previous)
    }
}

internal suspend inline fun <T> perfAsync(
    name: String,
    count: (T) -> Int? = { null },
    outcome: (T) -> String = { "ok" },
    crossinline work: suspend () -> T,
): T {
    if (!PerformanceRecorder.enabled) return work()
    val detailed = PerformanceRecorder.detailed
    val span = PerformanceRecorder.begin(name, if (detailed) Perf.parents.get() else null) ?: return work()
    try {
        val result = if (detailed) withContext(Perf.parents.asContextElement(span.id)) { work() } else work()
        span.finish(outcome(result), count(result))
        return result
    } catch (error: Throwable) {
        span.finish(if (error is CancellationException) "cancelled" else "error")
        throw error
    }
}

internal suspend inline fun <T> perfDispatch(name: String, dispatcher: CoroutineDispatcher, crossinline work: suspend () -> T): T {
    val queued = if (PerformanceRecorder.enabled) perfNow() else 0
    return withContext(dispatcher) {
        if (queued != 0L) {
            val waited = perfNow() - queued
            if (PerformanceRecorder.detailed || waited >= PerformanceRecorder.SLOW_NS) {
                PerformanceRecorder.event(name, duration = waited)
            }
        }
        work()
    }
}

internal val LocalPerfRecording = staticCompositionLocalOf<PerfMode?> { null }

@Composable
internal fun PerfContent(content: @Composable () -> Unit) {
    val active by Perf.recording.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalPerfRecording provides active, content = content)
}

@Composable
internal fun perfRecordingEnabled(): Boolean = LocalPerfRecording.current != null

@Composable
internal fun Modifier.perfUi(name: String, count: Int = -1): Modifier {
    val mode = LocalPerfRecording.current ?: return this
    val labels = remember(name) { PerfComponentLabels(name) }
    SideEffect {
        if (mode == PerfMode.Detailed) Perf.event(labels.compose, count.takeIf { it >= 0 })
        else PerformanceRecorder.component(labels.compose)
    }
    return layout { measurable, constraints ->
        val child = perfComponent(mode, labels.measure) { measurable.measure(constraints) }
        layout(child.width, child.height) {
            perfComponent(mode, labels.place) { child.placeRelative(0, 0) }
        }
    }.drawWithContent {
        perfComponent(mode, labels.draw) { drawContent() }
    }
}

private inline fun <T> perfComponent(mode: PerfMode, label: String, work: () -> T): T {
    if (mode == PerfMode.Detailed) return perfOperation(label, work = work)
    if (!PerformanceRecorder.enabled) return work()
    val start = perfNow()
    try {
        return work()
    } finally {
        PerformanceRecorder.component(label, perfNow() - start)
    }
}

private class PerfComponentLabels(name: String) {
    val compose = "$name.compose"
    val measure = "$name.measure"
    val place = "$name.place"
    val draw = "$name.draw"
}
