package it.edilmilan.ge360.jarvis

/** Local one-shot consent, not server-side authorization or idempotency. */
internal class JarvisExecutionConsent {
    data class Proposal(val generation: Long, val session: String, val outgoing: String,
                        val endpoint: String, val credentialFingerprint: String, val issuedAt: Long,
                        val proposalId: String)
    private var generation = 0L
    private var pending: Proposal? = null
    fun invalidate(): Long { pending = null; return ++generation }
    fun current(value: Long): Boolean = value == generation
    fun offer(value: Proposal): Boolean {
        if (!current(value.generation) || value.proposalId.isBlank()) return false
        pending = value
        return true
    }
    fun peek(): Proposal? = pending
    fun consume(expected: Proposal, session: String, endpoint: String, fingerprint: String, now: Long): Proposal? {
        if (pending !== expected) return null
        pending = null
        if (!current(expected.generation) || expected.session != session || expected.endpoint != endpoint ||
            expected.credentialFingerprint != fingerprint || now < expected.issuedAt ||
            now - expected.issuedAt > 120_000L) return null
        return expected
    }
    companion object {
        fun executable(status: String, approval: Boolean, available: Boolean, type: String, id: String): Boolean =
            status == "proposed" && approval && available && type == "ge360.memory.remember" &&
                id.matches(Regex("^[A-Za-z0-9._:-]{3,128}$"))
        fun fingerprint(token: String): String = java.security.MessageDigest.getInstance("SHA-256")
            .digest(token.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it) }
    }
}
