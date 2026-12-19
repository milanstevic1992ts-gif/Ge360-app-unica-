package it.edilmilan.ge360.scanner

import it.edilmilan.ge360.core.common.economy.EconomicEngine
import it.edilmilan.ge360.spese.FinanceRecord
import it.edilmilan.ge360.spese.InvoicePaymentLink
import java.time.LocalDate
import java.util.Locale

/** Supplier directory is a projection of confirmed document metadata, not a second archive. */
object SupplierIntelligence {
    fun vat(raw: String): String? {
        val n = raw.trim().uppercase(Locale.ROOT).replace(Regex("\\s+"), "").removePrefix("IT")
        return n.takeIf { InvoiceIntelligence.validItalianVat(it) }
    }
    fun name(raw: String): String = raw.trim().uppercase(Locale.ROOT).replace(Regex("\\s+"), " ")
    private val legalForm = Regex("\\b(?:S ?R ?L ?S?|S ?P ?A|S ?N ?C|S ?A ?S|SOCIETA|SOC|UNIPERSONALE|COOP|C)\\b")
    /** Name without legal form and punctuation: "Edilcasa S.r.l." on the invoice, "EDILCASA" on the DDT. */
    fun coreName(raw: String): String {
        val plain = java.text.Normalizer.normalize(name(raw), java.text.Normalizer.Form.NFD).replace(Regex("\\p{M}+"), "")
            .replace(Regex("[^A-Z0-9]+"), " ").trim()
        return legalForm.replace(plain, " ").replace(Regex("\\s+"), " ").trim().ifBlank { plain }
    }
    fun supported(doc: ScannerDocument): Boolean = doc.type in setOf("FATTURA","DDT","SCONTRINO","RICEVUTA")
    fun key(doc: ScannerDocument): String? {
        if (!supported(doc) || doc.supplier.isBlank()) return null
        return vat(doc.supplierVat)?.let { "vat:$it" } ?: "name:" + name(doc.supplier)
    }
    data class Profile(val key: String, val displayName: String, val vat: String?, val aliases: List<String>,
                       val documents: List<ScannerDocument>)
    fun profiles(rows: List<ScannerDocument>): List<Profile> = rows.distinctBy { it.ge360Id.ifBlank { "legacy:" + it.id } }
        .mapNotNull { d -> key(d)?.let { it to d } }.groupBy({it.first},{it.second})
        .map { (key, docs) ->
            val sorted = docs.sortedWith(compareByDescending<ScannerDocument> { it.documentDate }
                .thenByDescending { it.updatedAt })
            val aliases = sorted.map { it.supplier.trim() }.distinctBy(::name)
            Profile(key,aliases.first(),key.takeIf { it.startsWith("vat:") }?.removePrefix("vat:"),aliases,sorted)
        }.sortedWith(compareByDescending<Profile> { it.documents.size }.thenBy { name(it.displayName) })

    /** Never attach based on OCR alone. Multiple candidates remain visible. */
    fun vatCandidates(text: String): List<String> =
        Regex("(?i)(?:P\\.?\\s*IVA|PARTITA\\s+IVA)\\s*[:=]?\\s*((?:IT)?\\s*\\d{11})(?!\\d)")
            .findAll(text).mapNotNull { vat(it.groupValues[1]) }.distinct().toList()
    fun suggestions(profiles: List<Profile>, typedName: String, candidates: List<String>): List<Profile> {
        val normalized = name(typedName)
        return profiles.filter { p ->
            (p.vat != null && p.vat in candidates) || (normalized.isNotBlank() && p.aliases.any { name(it) == normalized })
        }.take(12)
    }

    /** Duplicate candidates across aliases and historical unverified names; do not merge records. */
    fun possibleDuplicate(a: ScannerDocument, b: ScannerDocument): Boolean {
        if (a.ge360Id == b.ge360Id || a.type != b.type || a.type !in setOf("FATTURA","DDT")) return false
        if (a.documentNumber.isBlank() || a.documentDate.isBlank() ||
            name(a.documentNumber).replace(" ","") != name(b.documentNumber).replace(" ","") ||
            a.documentDate != b.documentDate) return false
        val av = vat(a.supplierVat); val bv = vat(b.supplierVat)
        return if (av != null && bv != null) av == bv
        else name(a.supplier).isNotBlank() && name(a.supplier) == name(b.supplier)
    }

    data class Summary(val invoices: Int, val ddt: Int, val billed: Long, val linkedPaid: Long,
                       val residual: Long, val counted: Int, val excluded: Int, val jobs: Int)
    /** Only coherent ordinary invoices with traceable links. Excluded amounts are NOT treated as zero debt. */
    fun summary(profile: Profile, allDocs: List<ScannerDocument>, payments: List<FinanceRecord>): Summary {
        val invoices = profile.documents.filter { it.type == "FATTURA" }
        var billed = 0L; var paid = 0L; var residual = 0L; var counted = 0
        invoices.forEach { d ->
            val result = runCatching {
                require(allDocs.none { possibleDuplicate(d,it) })
                val total = InvoiceIntelligence.stored(d.totalAmount) ?: error("Totale assente")
                require(total > 0)
                LocalDate.parse(d.documentDate)
                val p = InvoiceIntelligence.extract(d.ocrText)
                require(!p.blocked && (p.payable == null || p.payable == total) &&
                    p.warnings.none { it.startsWith("Totale fattura:") || it.startsWith("Da pagare:") })
                require(d.taxableAmount == null || d.vatAmount == null ||
                    InvoiceIntelligence.coherent(InvoiceIntelligence.stored(d.taxableAmount),
                        InvoiceIntelligence.stored(d.vatAmount),total))
                val ref = InvoicePaymentLink.identity(d.ge360Id,d.supplier,d.documentNumber,d.documentDate)
                val rows = InvoicePaymentLink.linked(payments,ref)
                require(d.expenseGe360Id.isBlank() || rows.any { it.ge360Id == d.expenseGe360Id })
                if (rows.isEmpty() && InvoiceSquare.linkedIds(d).isNotEmpty()) {
                    // Its cost is in the DDT: only the state of the invoice says whether it was paid.
                    val settled = if (d.status == ScannerDocument.STATUS_INVOICE_PAID) total else 0L
                    return@runCatching Triple(Math.addExact(billed,total),Math.addExact(paid,settled),Math.addExact(residual,total-settled))
                }
                val balance = InvoicePaymentLink.balance(total,rows,ref,d.jobsiteId)
                require(balance.overpayment == 0L)
                Triple(Math.addExact(billed,total),Math.addExact(paid,balance.paid),Math.addExact(residual,balance.remaining))
            }.getOrNull()
            if (result != null) { billed=result.first; paid=result.second; residual=result.third; counted++ }
        }
        return Summary(invoices.size,profile.documents.count { it.type == "DDT" },billed,paid,residual,counted,
            invoices.size-counted,profile.documents.map { it.jobsiteId }.filter { it.isNotBlank() }.distinct().size)
    }
}
