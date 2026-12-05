package it.edilmilan.ge360.sync

/** The pilot can replace only an explicitly acknowledged, unchanged local baseline. */
internal object PullSafety {
    fun eligible(knownRevision: Int, remoteRevision: Int, confirmedLocal: String?, currentLocal: String,
                 confirmedServer: String?, currentServer: String, pending: Boolean): Boolean =
        !pending && knownRevision > 0 && remoteRevision > knownRevision &&
            confirmedLocal != null && confirmedLocal == currentLocal &&
            !confirmedServer.isNullOrBlank() && confirmedServer != currentServer

    enum class Recovery { NOT_APPLIED, APPLIED, BLOCKED }
    fun recover(current: String, before: String, target: String): Recovery = when {
        current == target -> Recovery.APPLIED
        current == before -> Recovery.NOT_APPLIED
        else -> Recovery.BLOCKED
    }
}
