package it.edilmilan.ge360.jarvis

object JarvisReliabilityPolicy {
    const val MAX_REQUEST_CHARS = 12_000
    const val TIMEOUT_MS = 90_000
    fun validText(text: String): Boolean = text.isNotBlank() && text.length <= MAX_REQUEST_CHARS && '\u0000' !in text
    fun validId(value: String): Boolean = value.matches(Regex("[A-Za-z0-9._:-]{3,128}"))
    fun validStatus(status: String, dryRun: Boolean): Boolean =
        if (dryRun) status in setOf("read_only","proposed","client_action","blocked")
        else status in setOf("executed","blocked")
    fun memoryReceipt(expectedId: String, expectedSession: String, expectedContent: String,
                      id: String, session: String, status: String, tool: String, arguments: String,
                      memoryId: String, sourceRef: String, savedContent: String): Boolean =
        validId(expectedId) && validId(expectedSession) && expectedContent.isNotBlank() &&
            id == expectedId && session == expectedSession && status == "executed" &&
            tool == "ge360_remember" && arguments == expectedContent && validId(memoryId) &&
            sourceRef == expectedId && savedContent == expectedContent
}
