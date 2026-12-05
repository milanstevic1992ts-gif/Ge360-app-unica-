package it.edilmilan.ge360.core.backup

import java.util.concurrent.locks.ReentrantLock

class BackupBusyException : IllegalStateException(
    "Un'altra operazione di backup o ripristino è in corso. Riprova quando è terminata."
)

/**
 * One process-wide gate for the GE360 archive, its copies and the restore lifecycle.
 * Fail fast instead of blocking the UI or queueing stale destructive operations.
 * Reentrant on the owning thread: restore must be able to create its own safety
 * backup and call archive helpers without deadlocking.
 *
 * Only the owner releases the gate, including on failure. Interrupting a worker
 * does not release it before the underlying I/O actually leaves the protected block.
 */
object BackupOperationGate {
    private val lock = ReentrantLock()

    fun <T> runExclusive(operation: () -> T): T {
        if (!lock.tryLock()) throw BackupBusyException()
        try {
            return operation()
        } finally {
            lock.unlock()
        }
    }
}
