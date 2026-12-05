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
                     remoteRevision: Int, remoteFingerprint: String, checksumVerified: Boolean): Boolean {
        if (!checksumVerified || entry == null || !entry.uncertain) return false
        val base = entry.attemptedBase ?: return false
        if (base == 0) {
            if (known != null && known != 0) return false
            if (!knownChecksum.isNullOrEmpty()) return false
        } else if (known != base || knownChecksum != entry.attemptedServerChecksum) return false
        return remoteRevision.toLong() == base.toLong() + 1L &&
            remoteFingerprint == entry.attemptedFingerprint
    }

    fun mayRetryUncertain(entry: SyncQueueEntry?): Boolean = entry?.uncertain != true
}
