package org.persiansms.app.design

import androidx.annotation.StringRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import org.persiansms.app.R

private data class LoadingRequest(@StringRes val label: Int, val progress: Float?)

private val LocalLoadingRequests = staticCompositionLocalOf<MutableMap<Any, LoadingRequest>?> { null }

@Composable
internal fun ScreenLoadingHost(modifier: Modifier = Modifier, content: @Composable BoxScope.() -> Unit) {
    val requests = remember { mutableStateMapOf<Any, LoadingRequest>() }
    Box(modifier) {
        CompositionLocalProvider(LocalLoadingRequests provides requests) {
            content()
        }
        val request = requests.values.firstOrNull { it.progress != null }
            ?: requests.values.firstOrNull { it.label != R.string.app_loading }
            ?: requests.values.firstOrNull()
        if (request != null) {
            val label = stringResource(request.label)
            Box(
                Modifier.align(Alignment.Center)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh, CircleShape)
                    .padding(Space.compact)
                    .semantics { contentDescription = label },
                contentAlignment = Alignment.Center,
            ) {
                if (request.progress == null) CircularProgressIndicator()
                else CircularProgressIndicator(progress = { request.progress })
            }
        }
    }
}

@Composable
internal fun ScreenLoadingScope(enabled: Boolean, content: @Composable () -> Unit) {
    val requests = LocalLoadingRequests.current
    CompositionLocalProvider(LocalLoadingRequests provides requests.takeIf { enabled }, content = content)
}

@Composable
internal fun ScreenLoading(
    visible: Boolean = true,
    @StringRes label: Int = R.string.app_loading,
    progress: Float? = null,
) {
    val requests = LocalLoadingRequests.current ?: return
    if (!visible) return
    val token = remember { Any() }
    DisposableEffect(requests, token) {
        onDispose { requests.remove(token) }
    }
    SideEffect { requests[token] = LoadingRequest(label, progress) }
}
