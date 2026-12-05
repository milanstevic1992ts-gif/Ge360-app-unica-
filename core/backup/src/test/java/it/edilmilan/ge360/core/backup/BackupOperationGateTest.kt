package it.edilmilan.ge360.core.backup

import org.junit.Assert.*
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean

class BackupOperationGateTest {
    @Test fun nestedSafetyBackupDoesNotDeadlock() {
        val result = BackupOperationGate.runExclusive {
            BackupOperationGate.runExclusive { 42 }
        }
        assertEquals(42, result)
    }

    @Test fun simultaneousOperationIsRejectedAndCanRetry() {
        val entered = CountDownLatch(1)
        val release = CountDownLatch(1)
        val executor = Executors.newSingleThreadExecutor()
        try {
            val first = executor.submit {
                BackupOperationGate.runExclusive {
                    entered.countDown()
                    check(release.await(5, TimeUnit.SECONDS))
                }
            }
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            val executed = AtomicBoolean(false)
            assertThrows(BackupBusyException::class.java) {
                BackupOperationGate.runExclusive { executed.set(true) }
            }
            assertFalse(executed.get())
            release.countDown()
            first.get(5, TimeUnit.SECONDS)
            assertTrue(BackupOperationGate.runExclusive { true })
        } finally {
            release.countDown()
            executor.shutdownNow()
        }
    }

    @Test fun exceptionReleasesGate() {
        assertThrows(IllegalArgumentException::class.java) {
            BackupOperationGate.runExclusive { throw IllegalArgumentException("test") }
        }
        val executor = Executors.newSingleThreadExecutor()
        try {
            assertTrue(executor.submit<Boolean> {
                BackupOperationGate.runExclusive { true }
            }.get(5, TimeUnit.SECONDS))
        } finally {
            executor.shutdownNow()
        }
    }

    @Test fun interruptDoesNotReleaseGateWhileIoIsStillRunning() {
        val entered = CountDownLatch(1)
        val interrupted = CountDownLatch(1)
        val release = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val thread = Thread {
            try {
                BackupOperationGate.runExclusive {
                    entered.countDown()
                    // Model a provider that notices interruption but still has
                    // cleanup I/O to finish before it can return.
                    try {
                        release.await()
                    } catch (_: InterruptedException) {
                        interrupted.countDown()
                        release.await()
                    }
                }
            } finally {
                finished.countDown()
            }
        }
        thread.start()
        try {
            assertTrue(entered.await(5, TimeUnit.SECONDS))
            thread.interrupt()
            assertTrue(interrupted.await(5, TimeUnit.SECONDS))
            assertThrows(BackupBusyException::class.java) {
                BackupOperationGate.runExclusive { fail("Unexpected overlap") }
            }
        } finally {
            release.countDown()
            thread.join(5000)
        }
        assertTrue(finished.await(5, TimeUnit.SECONDS))
        assertTrue(BackupOperationGate.runExclusive { true })
    }
}
