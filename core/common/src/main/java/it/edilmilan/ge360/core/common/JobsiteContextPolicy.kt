package it.edilmilan.ge360.core.common

object JobsiteContextPolicy {
    fun <T> resolve(uuid: String, localId: Long, byUuid: (String) -> T?, byLocalId: (Long) -> T?): T? =
        when {
            uuid.isNotBlank() -> byUuid(uuid)
            localId > 0L -> byLocalId(localId)
            else -> null
        }
    fun hasRequest(uuid: String, localId: Long): Boolean = uuid.isNotBlank() || localId > 0L

    // Group jobs for everyday use without dropping unfamiliar imported states.
    fun priority(status: String): Int = when (status) {
        "In corso" -> 0
        "Programmato" -> 1
        "Sopralluogo" -> 2
        "Preventivo" -> 3
        "Sospeso" -> 4
        "Completato" -> 5
        "Archiviato" -> 7
        else -> 6
    }
}
