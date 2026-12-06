package it.edilmilan.ge360.core.common.ui

import android.os.Looper

/** Read-only loading with bounded per-owner backlog and latest-result delivery.
 * Work must own and close its resources; cancellation suppresses delivery, not
 * an already running database query. All public methods run on the main thread. */
class GeReadLoader<T> {
    private data class Task<T>(val work: () -> T, val result: (Result<T>) -> Unit)
    private val slot = LatestReadSlot<Task<T>>()
    private val token = Any()

    fun submit(delayMs: Long = 0, work: () -> T, onResult: (Result<T>) -> Unit) {
        check(Looper.myLooper() == Looper.getMainLooper())
        require(delayMs >= 0)
        val generation = slot.invalidate()
        GeAsync.cancel(token)
        val launch = { slot.offer(generation,Task(work,onResult))?.let(::start); Unit }
        if (delayMs == 0L) launch() else GeAsync.onMainDelayed(delayMs,token,launch)
    }

    fun cancel() {
        check(Looper.myLooper() == Looper.getMainLooper())
        slot.invalidate()
        GeAsync.cancel(token)
    }

    private fun start(ticket: LatestReadSlot.Ticket<Task<T>>) {
        val deliver: (Result<T>) -> Unit = { outcome ->
            GeAsync.onMain {
                val current = slot.isCurrent(ticket.generation)
                val next = slot.finish(ticket)
                try { if (current) ticket.value.result(outcome) }
                finally { next?.let(::start) }
            }
        }
        if (!GeAsync.executeRead { deliver(runCatching(ticket.value.work)) }) {
            deliver(Result.failure(IllegalStateException("Caricamenti occupati: riprova")))
        }
    }
}
