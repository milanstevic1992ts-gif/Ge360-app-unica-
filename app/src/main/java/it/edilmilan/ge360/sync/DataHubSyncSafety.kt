package it.edilmilan.ge360.sync

/** Pure policy kept separate so a reinstall can never silently overwrite server state. */
internal object DataHubSyncSafety {
    fun canPush(hasKnownRevision: Boolean, knownRevision: Int, serverRevision: Int): Boolean = when {
        knownRevision < 0 || serverRevision < 0 -> false
        !hasKnownRevision -> serverRevision == 0
        else -> knownRevision == serverRevision
    }

    /**
     * Same server behind a new address (home network, then Tailscale): every confirmed module
     * must still have the same revision and checksum. An empty or different archive never matches.
     */
    fun sameServer(confirmed: Map<String, DataHubProtocol.State>, remote: Map<String, DataHubProtocol.State>): Boolean =
        confirmed.isNotEmpty() && confirmed.all { (name, state) -> remote[name] == state }
}
