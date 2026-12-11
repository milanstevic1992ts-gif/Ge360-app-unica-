package it.edilmilan.ge360.scanner

/** Shared guards for interactive writes; restore remains an explicit separate operation. */
internal object DocumentAuditPolicy {
    fun checkWrite(current: ScannerDocument?, proposed: ScannerDocument, expected: ScannerDocument?) {
        require(proposed.id <= 0 || (current != null && current.id == proposed.id &&
            current.ge360Id == proposed.ge360Id)) { "Identità documento cambiata" }
        if(expected != null) {
            require(if(expected.id > 0) current == expected else current == null) {
                "Documento cambiato o già archiviato: riapri la scheda"
            }
        }
    }
    fun mayUpdateExpense(original: String, chosen: String, ocrType: String?): Boolean =
        listOf(original,chosen,ocrType).none { it in setOf("FIR","DDT","FATTURA") }
    fun amount(raw: String): Double? {
        val cents=InvoiceIntelligence.cents(raw) ?: return null
        return runCatching {
            val value=it.edilmilan.ge360.core.common.economy.EconomicEngine.euroDouble(cents)
            require(it.edilmilan.ge360.core.common.economy.EconomicEngine.cents(value)==cents)
            value
        }.getOrNull()
    }
    fun samePath(a: String,b: String): Boolean {
        if(a.isBlank() || b.isBlank()) return false
        return runCatching { java.io.File(a).canonicalFile == java.io.File(b).canonicalFile }.getOrDefault(true)
    }
}
