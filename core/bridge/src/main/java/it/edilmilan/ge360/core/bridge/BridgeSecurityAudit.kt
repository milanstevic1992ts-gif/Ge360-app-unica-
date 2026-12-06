package it.edilmilan.ge360.core.bridge

/** Best-effort system log: no URL, body, credentials, or customer data. */
internal object BridgeSecurityAudit {
    fun event(requestId: String, outcome: String) {
        runCatching { android.util.Log.i("GE360.Security","request=$requestId outcome=$outcome") }
    }
}
