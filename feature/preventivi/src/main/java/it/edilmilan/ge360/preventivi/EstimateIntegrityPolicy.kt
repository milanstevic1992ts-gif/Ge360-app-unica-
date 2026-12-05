package it.edilmilan.ge360.preventivi

import java.security.MessageDigest

internal object EstimateIntegrityPolicy {
    private val stages = listOf("Accettato", "Lavoro iniziato", "Completato")
    fun protected(status: String, hasSnapshot: Boolean): Boolean = hasSnapshot || status in stages
    fun mayTransition(before: String, after: String): Boolean {
        if (before == after) return true
        val index = stages.indexOf(before)
        return index >= 0 && stages.indexOf(after) > index
    }
    fun mayWrite(before: String, after: String, hasSnapshot: Boolean, sameContent: Boolean): Boolean =
        !protected(before, hasSnapshot) || (sameContent && mayTransition(before, after))

    fun sha256(value: String): String = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }

    fun verified(snapshot: String, hash: String): Boolean =
        hash.matches(Regex("^[0-9a-f]{64}$")) && sha256(snapshot) == hash
}
