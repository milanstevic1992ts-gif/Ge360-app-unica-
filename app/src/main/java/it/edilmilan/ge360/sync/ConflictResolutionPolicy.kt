package it.edilmilan.ge360.sync

internal object ConflictResolutionPolicy {
    enum class Kind {
        CLEAN, LOCAL_ONLY, REMOTE_ONLY, BOTH_CHANGED, NO_BASELINE,
        SERVER_MISSING, SERVER_REGRESSED, SAME_REVISION_DIFFERENT_CHECKSUM,
        UNCERTAIN_PUSH, INCOMPLETE_PULL
    }

    fun classify(known: Int?, knownChecksum: String?, confirmedLocal: String?, local: String,
                 remote: Int, remoteChecksum: String?, uncertain: Boolean, pulling: Boolean): Kind {
        if (pulling) return Kind.INCOMPLETE_PULL
        if (uncertain) return Kind.UNCERTAIN_PUSH
        if (known == null || known <= 0 || knownChecksum.isNullOrBlank() || confirmedLocal == null)
            return if (known == null && remote == 0) Kind.LOCAL_ONLY else Kind.NO_BASELINE
        if (remote == 0) return Kind.SERVER_MISSING
        if (remote < known) return Kind.SERVER_REGRESSED
        if (remote == known && remoteChecksum != knownChecksum) return Kind.SAME_REVISION_DIFFERENT_CHECKSUM
        val localChanged = local != confirmedLocal
        val remoteChanged = remote > known
        return when {
            localChanged && remoteChanged -> Kind.BOTH_CHANGED
            localChanged -> Kind.LOCAL_ONLY
            remoteChanged -> Kind.REMOTE_ONLY
            else -> Kind.CLEAN
        }
    }

    /** Evidence of matching content, not proof of request identity. */
    fun canReconcile(entry: SyncQueueEntry?, known: Int?, knownChecksum: String?,
                     remoteRevision: Int, remoteFingerprint: String, checksumVerified: Boolean,
                     unchangedProof: Boolean = false): Boolean {
        if (!checksumVerified || entry == null || !entry.uncertain) return false
        val base = entry.attemptedBase ?: return false
        if (base == 0) {
            if (known != null && known != 0) return false
            if (!knownChecksum.isNullOrEmpty()) return false
        } else if (known != base || knownChecksum != entry.attemptedServerChecksum) return false
        val revisionFits = remoteRevision.toLong() == base.toLong() + 1L ||
            (base > 0 && remoteRevision == base && unchangedProof)
        return revisionFits && remoteFingerprint == entry.attemptedFingerprint
    }

    /** Bound to the exact attempted fingerprint and revision, not the newest local edit. */
    fun encodeProof(entry: SyncQueueEntry, checksum: String): String {
        require(entry.uncertain && checksum.matches(Regex("^[0-9a-f]{64}$")))
        return "${entry.attemptedBase}|${entry.attemptedFingerprint}|$checksum"
    }

    fun proofMatches(entry: SyncQueueEntry?, proof: String?, remoteChecksum: String): Boolean =
        entry?.uncertain == true && remoteChecksum.matches(Regex("^[0-9a-f]{64}$")) &&
            proof == encodeProof(entry, remoteChecksum)

    /** Explicitly accept a newer server revision only when both current payloads agree. */
    fun canAdoptConverged(known: Int?, knownChecksum: String?, confirmedLocal: String?,
                         remoteRevision: Int, localFingerprint: String, remoteFingerprint: String,
                         exactChecksumMatch: Boolean, uncertain: Boolean): Boolean =
        !uncertain && exactChecksumMatch && known != null && known > 0 &&
            !knownChecksum.isNullOrBlank() && confirmedLocal != null &&
            remoteRevision > known && localFingerprint == remoteFingerprint

    /**
     * An unconfirmed attempt may be sent again only to a server that applies each revision once:
     * if the first request lands late, one of the two receives a conflict and nothing is lost.
     */
    fun mayRetryUncertain(entry: SyncQueueEntry?, serverAppliesOnce: Boolean = false): Boolean =
        entry?.uncertain != true || serverAppliesOnce

    /** The reply was lost but the server holds exactly the bytes of that attempt. */
    fun provenCommitted(entry: SyncQueueEntry?, known: Int?, knownChecksum: String?,
                        remoteRevision: Int, remoteChecksum: String, proof: String?): Boolean {
        val base = entry?.attemptedBase ?: return false
        val baselineFits = if (base == 0) (known ?: 0) == 0 && knownChecksum.isNullOrEmpty()
            else known == base && knownChecksum == entry.attemptedServerChecksum
        return baselineFits && remoteRevision.toLong() == base.toLong() + 1L &&
            proofMatches(entry, proof, remoteChecksum)
    }
}
