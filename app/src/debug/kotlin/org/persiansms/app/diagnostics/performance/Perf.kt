package org.persiansms.app.diagnostics.performance

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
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
    val recording get() = PerformanceRecorder.running
    val parents = ThreadLocal<Long>()

    fun attach(activity: Activity) = PerformanceRecorder.attach(activity)
    fun detach(activity: Activity) = PerformanceRecorder.detach(activity)
    fun input() = PerformanceRecorder.input()
    fun screen(name: String) = PerformanceRecorder.screen(name)
    fun event(name: String, count: Int? = null, status: String? = null) =
        PerformanceRecorder.event(name, count, status)
}

internal inline fun <T> perfOperation(
    name: String,
    count: (T) -> Int? = { null },
    work: () -> T,
): T {
    val span = PerformanceRecorder.begin(name, Perf.parents.get()) ?: return work()
    val previous = Perf.parents.get()
    Perf.parents.set(span.id)
    try {
        return work().also { span.finish("ok", count(it)) }
    } catch (error: Throwable) {
        span.finish(if (error is CancellationException) "cancelled" else "error")
        throw error
    } finally {
        Perf.parents.set(previous)
    }
}

internal suspend fun <T> perfAsync(
    name: String,
    count: (T) -> Int? = { null },
    work: suspend () -> T,
): T {
    val span = PerformanceRecorder.begin(name, Perf.parents.get()) ?: return work()
    try {
        val result = withContext(Perf.parents.asContextElement(span.id)) { work() }
        span.finish("ok", count(result))
        return result
    } catch (error: Throwable) {
        span.finish(if (error is CancellationException) "cancelled" else "error")
        throw error
    }
}

internal suspend fun <T> perfDispatch(name: String, dispatcher: CoroutineDispatcher, work: suspend () -> T): T {
    val queued = if (PerformanceRecorder.running.value) perfNow() else 0
    return withContext(dispatcher) {
        if (queued != 0L) PerformanceRecorder.event(name, duration = perfNow() - queued)
        work()
    }
}

internal val LocalPerfRecording = staticCompositionLocalOf { false }

@Composable
internal fun PerfContent(content: @Composable () -> Unit) {
    val active by Perf.recording.collectAsStateWithLifecycle()
    CompositionLocalProvider(LocalPerfRecording provides active, content = content)
}

@Composable
internal fun Modifier.perfUi(name: String, count: Int? = null): Modifier {
    if (!LocalPerfRecording.current) return this
    SideEffect { Perf.event("$name.compose", count) }
    return layout { measurable, constraints ->
        val child = perfOperation("$name.measure") { measurable.measure(constraints) }
        layout(child.width, child.height) {
            perfOperation("$name.place") { child.placeRelative(0, 0) }
        }
    }.drawWithContent {
        perfOperation("$name.draw") { drawContent() }
    }
}

