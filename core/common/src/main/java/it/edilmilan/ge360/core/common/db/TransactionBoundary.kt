package it.edilmilan.ge360.core.common.db

/** Explicit begin/commit-marker/end lifecycle. End runs even on failures. */
internal object TransactionBoundary {
    fun <T> run(begin: () -> Unit, successful: () -> Unit, end: () -> Unit, block: () -> T): T {
        begin()
        try {
            val result = block()
            successful()
            return result
        } finally {
            end()
        }
    }
}
