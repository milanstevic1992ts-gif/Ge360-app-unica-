package it.edilmilan.ge360.sync

import org.junit.Assert.*
import org.junit.Test

class ConflictResolutionPolicyTest {
    private val a = "a".repeat(64)
    private val b = "b".repeat(64)
    private val c = "c".repeat(64)
    private fun kind(local: String = a, rev: Int = 2, checksum: String? = b,
                     uncertain: Boolean = false, pulling: Boolean = false) =
        ConflictResolutionPolicy.classify(2, b, a, local, rev, checksum, uncertain, pulling)
    @Test fun distinguishesLocalRemoteConcurrentAndClean() {
        assertEquals(ConflictResolutionPolicy.Kind.CLEAN, kind())
        assertEquals(ConflictResolutionPolicy.Kind.LOCAL_ONLY, kind(local = c))
        assertEquals(ConflictResolutionPolicy.Kind.REMOTE_ONLY, kind(rev = 3, checksum = c))
        assertEquals(ConflictResolutionPolicy.Kind.BOTH_CHANGED, kind(local = c, rev = 3, checksum = c))
    }
    @Test fun serverResetAndInconsistentRevisionAreDistinct() {
        assertEquals(ConflictResolutionPolicy.Kind.SERVER_MISSING, kind(rev = 0, checksum = null))
        assertEquals(ConflictResolutionPolicy.Kind.SERVER_REGRESSED, kind(rev = 1))
        assertEquals(ConflictResolutionPolicy.Kind.SAME_REVISION_DIFFERENT_CHECKSUM, kind(checksum = c))
    }
    @Test fun uncertainAndPullMarkersOverrideOrdinaryClassification() {
        assertEquals(ConflictResolutionPolicy.Kind.UNCERTAIN_PUSH, kind(uncertain = true))
        assertEquals(ConflictResolutionPolicy.Kind.INCOMPLETE_PULL, kind(uncertain = true, pulling = true))
    }
    @Test fun unknownBaselineDoesNotAdoptRemote() {
        assertEquals(ConflictResolutionPolicy.Kind.NO_BASELINE,
            ConflictResolutionPolicy.classify(null, null, null, a, 1, b, false, false))
    }
    @Test fun verifiedExactAttemptCanReconcileEvenAfterLocalEdit() {
        val entry = SyncQueueEntry(a, 1).markAttempt(2, b).copy(fingerprint = c)
        assertTrue(ConflictResolutionPolicy.canReconcile(entry, 2, b, 3, a, true))
        val remaining = SyncQueueEntry.capture(entry.clearAttempt(), a, c, 5)
        assertEquals(c, remaining?.fingerprint)
        assertFalse(requireNotNull(remaining).uncertain)
    }
    @Test fun mismatchedPayloadOrRevisionOrBaselineCannotReconcile() {
        val entry = SyncQueueEntry(a, 1).markAttempt(2, b)
        assertFalse(ConflictResolutionPolicy.canReconcile(entry, 2, b, 3, c, true))
        assertFalse(ConflictResolutionPolicy.canReconcile(entry, 2, b, 4, a, true))
        assertFalse(ConflictResolutionPolicy.canReconcile(entry, 2, c, 3, a, true))
        assertFalse(ConflictResolutionPolicy.canReconcile(entry, 2, b, 3, a, false))
    }
    @Test fun firstCreationRequiresExactRevisionOne() {
        val entry = SyncQueueEntry(a, 1).markAttempt(0, "")
        assertTrue(ConflictResolutionPolicy.canReconcile(entry, null, null, 1, a, true))
        assertFalse(ConflictResolutionPolicy.canReconcile(entry, null, null, 2, a, true))
    }
    @Test fun uncertaintyBlocksRetryEvenAgainstOldState() {
        assertFalse(ConflictResolutionPolicy.mayRetryUncertain(SyncQueueEntry(a, 1).markAttempt(2, b)))
        assertTrue(ConflictResolutionPolicy.mayRetryUncertain(SyncQueueEntry(a, 1)))
        assertTrue(ConflictResolutionPolicy.mayRetryUncertain(null))
    }
    @Test fun checksumProofIsBoundToOriginalAttempt() {
        val entry = SyncQueueEntry(a, 1).markAttempt(2, b).copy(fingerprint = c)
        val proof = ConflictResolutionPolicy.encodeProof(entry, c)
        assertTrue(ConflictResolutionPolicy.proofMatches(entry, proof, c))
        assertFalse(ConflictResolutionPolicy.proofMatches(entry, proof, b))
        assertFalse(ConflictResolutionPolicy.proofMatches(entry.markAttempt(3, b), proof, c))
        assertFalse(ConflictResolutionPolicy.proofMatches(entry.clearAttempt(), proof, c))
    }
    @Test fun sameRevisionRequiresVerifiedUnchangedProof() {
        val entry = SyncQueueEntry(a, 1).markAttempt(2, b)
        assertFalse(ConflictResolutionPolicy.canReconcile(entry, 2, b, 2, a, true))
        assertTrue(ConflictResolutionPolicy.canReconcile(entry, 2, b, 2, a, true, unchangedProof = true))
        assertFalse(ConflictResolutionPolicy.canReconcile(entry, 2, b, 2, c, true, unchangedProof = true))
    }
    @Test fun convergentIndependentEditsCanAdoptWithoutImport() {
        assertTrue(ConflictResolutionPolicy.canAdoptConverged(2, b, a, 3, c, c, true, false))
    }
    @Test fun convergenceRequiresExactContentAndKnownBaseline() {
        assertFalse(ConflictResolutionPolicy.canAdoptConverged(2, b, a, 3, a, c, true, false))
        assertFalse(ConflictResolutionPolicy.canAdoptConverged(2, b, a, 3, c, c, false, false))
        assertFalse(ConflictResolutionPolicy.canAdoptConverged(null, null, null, 3, c, c, true, false))
        assertFalse(ConflictResolutionPolicy.canAdoptConverged(2, b, a, 3, c, c, true, true))
        assertFalse(ConflictResolutionPolicy.canAdoptConverged(2, b, a, 2, c, c, true, false))
    }
}
