package com.proxdash.data

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** One cancellable loop with a bounded history shared by every screen. */
class LivePoller<T>(
    private val capacity: Int = 120,
    private val wait: suspend (Long) -> Unit = { delay(it) },
) {
    init { require(capacity > 0) }

    private val mutableHistory = MutableStateFlow<List<T>>(emptyList())
    val history: StateFlow<List<T>> = mutableHistory
    private var job: Job? = null

    fun start(
        scope: CoroutineScope,
        intervalMillis: Long,
        fetch: suspend () -> T,
        onSuccess: (T) -> Unit,
        onFailure: (Exception) -> Unit,
    ): Boolean {
        if (job?.isActive == true) return false
        job = scope.launch {
            var failures = 0
            while (isActive) {
                try {
                    val sample = fetch()
                    mutableHistory.value = (mutableHistory.value + sample).takeLast(capacity)
                    onSuccess(sample)
                    failures = 0
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (failure: Exception) {
                    failures++
                    onFailure(failure)
                }
                wait(backoffDelayMillis(intervalMillis, failures))
            }
        }
        return true
    }

    fun stop() { job?.cancel(); job = null }
    fun clear() { stop(); mutableHistory.value = emptyList() }

    companion object {
        fun backoffDelayMillis(intervalMillis: Long, failures: Int): Long =
            (intervalMillis.coerceAtLeast(1) * (1L shl failures.coerceIn(0, 3))).coerceAtMost(60_000)
    }
}
