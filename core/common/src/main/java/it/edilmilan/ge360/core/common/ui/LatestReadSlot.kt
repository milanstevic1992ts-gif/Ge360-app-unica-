package it.edilmilan.ge360.core.common.ui

/** Main-thread confined latest-only queue: one running read, one pending.
 * A new request invalidates earlier delivery immediately, including during debounce.
 * Never use for writes: superseded pending reads are intentionally dropped. */
internal class LatestReadSlot<T> {
    data class Ticket<T>(val generation: Long, val value: T)
    private var generation = 0L
    private var running: Ticket<T>? = null
    private var pending: Ticket<T>? = null
    fun invalidate(): Long {
        pending = null
        return ++generation
    }
    fun isCurrent(id: Long): Boolean = id == generation
    fun offer(id: Long, value: T): Ticket<T>? {
        if (!isCurrent(id)) return null
        val ticket = Ticket(id,value)
        if (running != null) { pending = ticket; return null }
        running = ticket
        return ticket
    }
    fun finish(ticket: Ticket<T>): Ticket<T>? {
        check(running === ticket)
        running = pending
        pending = null
        return running
    }
}
