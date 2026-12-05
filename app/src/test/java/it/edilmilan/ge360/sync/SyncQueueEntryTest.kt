package it.edilmilan.ge360.sync

import org.junit.Assert.*
import org.junit.Test

class SyncQueueEntryTest {
    private val a = "a".repeat(64)
    private val b = "b".repeat(64)
    private val c = "c".repeat(64)
    @Test fun cleanModuleNeedsNoQueue() {
        assertNull(SyncQueueEntry.capture(null, a, a, 1))
    }
    @Test fun dirtyModuleSurvivesSerialization() {
        val entry = requireNotNull(SyncQueueEntry.capture(null, a, b, 5))
        assertEquals(entry, SyncQueueEntry.decode(entry.encode()))
    }
    @Test fun newLocalEditCoalescesWithoutLosingAttempt() {
        val entry = SyncQueueEntry(b, 5).markAttempt(7, a)
        val changed = requireNotNull(SyncQueueEntry.capture(entry, a, c, 9))
        assertEquals(c, changed.fingerprint)
        assertEquals(b, changed.attemptedFingerprint)
        assertEquals(5L, changed.firstQueuedAt)
        assertTrue(changed.uncertain)
    }
    @Test fun unknownOutcomeCannotBeCancelledByRevert() {
        val entry = SyncQueueEntry(b, 1).markAttempt(7, c)
        assertTrue(requireNotNull(SyncQueueEntry.capture(entry, a, a, 3)).uncertain)
        assertNull(SyncQueueEntry.capture(entry.clearAttempt(), a, a, 3))
    }
    @Test fun retryRequiresExactBaseAndChecksum() {
        val entry = SyncQueueEntry(b, 1).markAttempt(7, c)
        assertTrue(entry.canRetryAgainst(7, c))
        assertFalse(entry.canRetryAgainst(8, c))
        assertFalse(entry.canRetryAgainst(7, a))
        assertEquals(entry, SyncQueueEntry.decode(entry.encode()))
    }
    @Test fun firstCreationRequiresStillAbsentServer() {
        val entry = SyncQueueEntry(b, 1).markAttempt(0, "")
        assertTrue(entry.canRetryAgainst(0, ""))
        assertFalse(entry.canRetryAgainst(1, a))
        assertEquals(entry, SyncQueueEntry.decode(entry.encode()))
    }
    @Test fun corruptedQueueFailsClosed() {
        assertTrue(runCatching { SyncQueueEntry.decode("invalid") }.isFailure)
        assertTrue(runCatching { SyncQueueEntry(a, 1).markAttempt(2, "") }.isFailure)
    }
    @Test fun definiteRejectionDoesNotEraseOlderUnknownAttempt() {
        val prior = SyncQueueEntry(b, 5).markAttempt(7, a).copy(fingerprint = c)
        val retry = prior.markAttempt(7, a)
        val rejected = retry.afterRejectedRetry(prior)
        assertTrue(rejected.uncertain)
        assertEquals(b, rejected.attemptedFingerprint)
        assertEquals(c, rejected.fingerprint)
        assertEquals(2, rejected.attempts)
        assertFalse(SyncQueueEntry(b, 1).markAttempt(0, "").afterRejectedRetry(SyncQueueEntry(b, 1)).uncertain)
    }
}
