package org.persiansms.app.sms

import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.channelFlow
import kotlinx.coroutines.launch

internal enum class SmsChangeOrigin { Provider, App, Archive, Mixed }

internal enum class SmsChangeType { Initial, Unknown, Inserted, Updated, Deleted, ReadStatus, Routing, Sent }

internal data class SmsChange(
    val origin: SmsChangeOrigin,
    val type: SmsChangeType,
    val messageIds: Set<Long> = emptySet(),
    val threadIds: Set<Long>? = null,
    val readValue: Boolean? = null,
) {
    val isInitial: Boolean get() = type == SmsChangeType.Initial
    val isAppReadStatus: Boolean get() = origin == SmsChangeOrigin.App && type == SmsChangeType.ReadStatus

    fun affectsThread(id: Long): Boolean = threadIds?.contains(id) ?: true

    fun merge(other: SmsChange): SmsChange {
        val messages = union(messageIds, other.messageIds)
        val otherThreads = other.threadIds
        return SmsChange(
            if (origin == other.origin) origin else SmsChangeOrigin.Mixed,
            if (type == other.type) type else SmsChangeType.Unknown,
            messages.orEmpty(),
            if (messages != null && threadIds != null && otherThreads != null) union(threadIds, otherThreads) else null,
            readValue.takeIf { it == other.readValue },
        )
    }

    private fun union(first: Set<Long>, second: Set<Long>): Set<Long>? = when {
        first.isEmpty() -> second
        second.isEmpty() || first == second -> first
        else -> (first + second).takeIf { it.size <= MAX_SMS_CHANGE_IDS }
    }
}

internal const val MAX_SMS_CHANGE_IDS = 256

internal fun Flow<SmsChange>.coalesceSmsChanges(intervalMillis: Long): Flow<SmsChange> = channelFlow {
    val lock = Any()
    val ready = Channel<Unit>(Channel.CONFLATED)
    var pending: SmsChange? = null
    launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            collect { change ->
                if (change.isInitial) {
                    send(change)
                } else synchronized(lock) {
                    if (pending == null) ready.trySend(Unit)
                    pending = pending?.merge(change) ?: change
                }
            }
        } finally {
            ready.close()
        }
    }
    for (signal in ready) {
        delay(intervalMillis)
        val change = synchronized(lock) { pending.also { pending = null } }
        if (change != null) send(change)
    }
}

internal suspend fun <T : Any> Flow<T>.drainChanges(
    intervalMillis: Long,
    merge: (T, T) -> T,
    consume: suspend (T) -> Unit,
) = coroutineScope {
    val lock = Any()
    val ready = Channel<Unit>(Channel.CONFLATED)
    var pending: T? = null
    launch(start = CoroutineStart.UNDISPATCHED) {
        try {
            collect { change ->
                synchronized(lock) {
                    if (pending == null) ready.trySend(Unit)
                    pending = pending?.let { merge(it, change) } ?: change
                }
            }
        } finally {
            ready.close()
        }
    }
    for (signal in ready) {
        delay(intervalMillis)
        val change = synchronized(lock) { pending.also { pending = null } }
        if (change != null) consume(change)
    }
}
