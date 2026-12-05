package it.edilmilan.ge360.sync

/**
 * Durable, metadata-only intent. The current business stores are authoritative.
 * Preserve the last potentially committed attempt even if the user edits again.
 * This is a module snapshot outbox, not an event log or a payload replay queue.
 */
internal data class SyncQueueEntry(
    val fingerprint: String,
    val firstQueuedAt: Long,
    val attempts: Int = 0,
    val attemptedBase: Int? = null,
    val attemptedServerChecksum: String? = null,
    val attemptedFingerprint: String? = null
) {
    init {
        require(isDigest(fingerprint) && firstQueuedAt >= 0 && attempts >= 0)
        require((attemptedBase == null) == (attemptedFingerprint == null))
        require((attemptedBase == null) == (attemptedServerChecksum == null))
        if (attemptedBase != null) {
            require(attemptedBase >= 0 && attempts > 0 && isDigest(requireNotNull(attemptedFingerprint)))
            val checksum = requireNotNull(attemptedServerChecksum)
            require(if (attemptedBase == 0) checksum.isEmpty() else isDigest(checksum))
        }
    }

    val uncertain: Boolean get() = attemptedBase != null

    fun markAttempt(base: Int, checksum: String): SyncQueueEntry = copy(
        attempts = if (attempts == Int.MAX_VALUE) attempts else attempts + 1,
        attemptedBase = base, attemptedServerChecksum = checksum, attemptedFingerprint = fingerprint
    )

    fun clearAttempt(): SyncQueueEntry = copy(
        attemptedBase = null, attemptedServerChecksum = null, attemptedFingerprint = null
    )

    // A definite rejection of the latest request cannot prove an earlier
    // ambiguous request did not commit. Preserve that older marker.
    fun afterRejectedRetry(previous: SyncQueueEntry): SyncQueueEntry =
        if (previous.uncertain) previous.copy(attempts = attempts, fingerprint = fingerprint)
        else clearAttempt()

    fun canRetryAgainst(revision: Int, checksum: String): Boolean =
        !uncertain || (attemptedBase == revision && attemptedServerChecksum == checksum)

    fun encode(): String = listOf(
        "1", fingerprint, firstQueuedAt.toString(), attempts.toString(),
        attemptedBase?.toString() ?: "-", attemptedServerChecksum ?: "-", attemptedFingerprint ?: "-"
    ).joinToString("|")

    companion object {
        private val digest = Regex("^[0-9a-f]{64}$")
        private fun isDigest(value: String) = digest.matches(value)

        fun decode(encoded: String): SyncQueueEntry {
            val p = encoded.split('|')
            require(p.size == 7 && p[0] == "1") { "Coda Data Hub non valida" }
            return SyncQueueEntry(p[1], p[2].toLong(), p[3].toInt(),
                p[4].takeUnless { it == "-" }?.toInt(),
                p[5].takeUnless { it == "-" }, p[6].takeUnless { it == "-" })
        }

        /** A safe revert can cancel an unsent intent, never an ambiguous POST. */
        fun capture(previous: SyncQueueEntry?, confirmed: String?, current: String, now: Long): SyncQueueEntry? {
            require(isDigest(current) && (confirmed == null || isDigest(confirmed)))
            if (current == confirmed && previous?.uncertain != true) return null
            return previous?.copy(fingerprint = current) ?: SyncQueueEntry(current, now)
        }
    }
}
