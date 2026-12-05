@file:Suppress("UNUSED_PARAMETER", "NOTHING_TO_INLINE")

package org.persiansms.app.diagnostics.performance

import android.app.Activity
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.withContext

internal object Perf {
    inline fun isEnabled(): Boolean = false
    inline fun attach(activity: Activity) = Unit
    inline fun detach(activity: Activity) = Unit
    inline fun input() = Unit
    inline fun screen(name: String) = Unit
    inline fun event(name: String, count: Int? = null, status: String? = null) = Unit
    inline fun counter(name: String, count: Int = 1, status: String? = null) = Unit
    inline fun duration(name: String, elapsed: Long, status: String = "ok") = Unit
}

internal inline fun <T> perfOperation(name: String, count: (T) -> Int? = { null }, work: () -> T): T = work()
internal suspend inline fun <T> perfAsync(
    name: String,
    count: (T) -> Int? = { null },
    outcome: (T) -> String = { "ok" },
    work: () -> T,
): T = work()
internal suspend inline fun <T> perfDispatch(name: String, dispatcher: CoroutineDispatcher, crossinline work: suspend () -> T): T =
    withContext(dispatcher) { work() }

@Composable
internal inline fun PerfContent(content: @Composable () -> Unit) = content()

@Composable
internal inline fun perfRecordingEnabled(): Boolean = false

@Composable
internal inline fun Modifier.perfUi(name: String, count: Int = -1): Modifier = this

