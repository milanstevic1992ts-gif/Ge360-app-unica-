package it.edilmilan.ge360.scanner

import java.math.BigDecimal
import java.security.MessageDigest
import java.time.LocalDate
import java.util.UUID

/** Read-only comparisons; confirmed links are persisted on the owning invoice, not in the ledger. */
internal object DocumentReconciliation {
    const val MAX_DDTS = 100
    private const val MAX_LINK_CHARS = 16_384
    data class Link(val id: String, val fingerprint: String)
    /** The operator said that the DDT are right and the invoice is not: valid only for these two amounts. */
    data class Accepted(val ddtCents: Long, val invoiceCents: Long)
    data class Links(val invoiceFingerprint: String, val deliveries: List<Link>, val accepted: Accepted? = null)
    private val acceptedRx = Regex("^ddt:(\\d{1,13}):(\\d{1,13})$")
    private fun uuid(value: String) = runCatching { UUID.fromString(value).toString() == value }.getOrDefault(false)
    private fun digest(value: String) = MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8)).joinToString("") { "%02x".format(it.toInt() and 255) }
    fun fingerprint(d: ScannerDocument): String = digest(listOf(d.ge360Id,d.type,d.supplier,d.supplierVat,
        d.documentNumber,d.documentDate,d.jobsiteId,d.ocrText,d.taxableAmount?.toString().orEmpty(),
        d.vatAmount?.toString().orEmpty(),d.totalAmount?.toString().orEmpty()).joinToString("") {
        it.length.toString() + ":" + it
    })
    fun decode(raw: String): Links? {
        if (raw.isBlank()) return null
        require(raw.length <= MAX_LINK_CHARS) { "Collegamenti non leggibili" }
        val lines = raw.lines()
        val header = lines.first().split('|')
        val hash = Regex("^[0-9a-f]{64}$")
        require(header.size in 2..3 && header[0] == "v1" && hash.matches(header[1]))
        val accepted = header.getOrNull(2)?.let { part ->
            requireNotNull(acceptedRx.matchEntire(part)).groupValues.let { Accepted(it[1].toLong(), it[2].toLong()) }
        }
        require(lines.size in 2..(MAX_DDTS+1))
        val links = lines.drop(1).map {
            val parts = it.split('|')
            require(parts.size == 2 && uuid(parts[0]) && hash.matches(parts[1]))
            Link(parts[0],parts[1])
        }
        require(links.map { it.id }.distinct().size == links.size)
        return Links(header[1],links,accepted)
    }
    fun encode(invoice: ScannerDocument, deliveries: List<ScannerDocument>, accepted: Accepted? = null): String {
        if (deliveries.isEmpty()) return ""
        require(uuid(invoice.ge360Id) && deliveries.size <= MAX_DDTS &&
            deliveries.all { uuid(it.ge360Id) } && deliveries.map { it.ge360Id }.distinct().size == deliveries.size)
        return (listOf("v1|" + fingerprint(invoice) + (accepted?.let { "|ddt:${it.ddtCents}:${it.invoiceCents}" } ?: "")) + deliveries.sortedBy { it.ge360Id }.map {
            it.ge360Id + "|" + fingerprint(it)
        }).joinToString("\n")
    }
    fun sameSupplier(a: ScannerDocument, b: ScannerDocument): Boolean {
        val av = SupplierIntelligence.vat(a.supplierVat)
        val bv = SupplierIntelligence.vat(b.supplierVat)
        if (av != null && bv != null) return av == bv
        return a.supplier.isNotBlank() && SupplierIntelligence.coreName(a.supplier) == SupplierIntelligence.coreName(b.supplier)
    }
    /** A monthly invoice covers deliveries of several jobsites: each DDT keeps its own. */
    fun compatible(invoice: ScannerDocument, ddt: ScannerDocument): Boolean {
        if (invoice.type != "FATTURA" || ddt.type != "DDT" || invoice.ge360Id == ddt.ge360Id ||
            !uuid(invoice.ge360Id) || !uuid(ddt.ge360Id) || invoice.documentNumber.isBlank() ||
            ddt.documentNumber.isBlank() || !sameSupplier(invoice,ddt)) return false
        return runCatching { !LocalDate.parse(ddt.documentDate).isAfter(LocalDate.parse(invoice.documentDate)) }.getOrDefault(false)
    }
    fun number(value: String) = SupplierIntelligence.name(value).replace(" ","")
    /** Explicit references only; a bare number does not create an association. */
    fun references(text: String): Set<String> =
        Regex("(?im)^\\s*(?:(?:RIF(?:ERIMENTO)?\\.?|VS\\.?|NS\\.?)\\s+)?(?:DDT|DOCUMENTO DI TRASPORTO)\\s+(?:N(?:R|UMERO)?\\.?\\s*[:#-]?\\s*)?([A-Z0-9][A-Z0-9./-]{0,39})(?=\\s|$)")
            .findAll(text).map { number(it.groupValues[1].trimEnd('.')) }.filter { it.any(Char::isDigit) }.toSet()
    fun owners(rows: List<ScannerDocument>, id: String): List<ScannerDocument> = rows.filter { d ->
        decode(d.ddtReconciliation)?.deliveries?.any { it.id == id } == true
    }
    fun duplicates(rows: List<ScannerDocument>, d: ScannerDocument): Boolean =
        rows.any { SupplierIntelligence.possibleDuplicate(d,it) }
    fun validLinks(invoice: ScannerDocument, all: List<ScannerDocument>): Boolean {
        val saved = decode(invoice.ddtReconciliation) ?: return false
        return saved.invoiceFingerprint == fingerprint(invoice) && !duplicates(all,invoice) &&
            saved.deliveries.all { link ->
                val d = all.singleOrNull { it.ge360Id == link.id }
                d != null && compatible(invoice,d) && fingerprint(d) == link.fingerprint &&
                    !duplicates(all,d) && owners(all,d.ge360Id).singleOrNull()?.ge360Id == invoice.ge360Id
            }
    }
    enum class Difference { SAME, DIFFERENT, ONLY_DELIVERY, ONLY_INVOICE }
    data class Comparison(val description: String,val unit: String,val delivered: BigDecimal?,val billed: BigDecimal?,
                          val difference: Difference)
    data class Report(val rows: List<Comparison>,val unavailable: Boolean,val warnings: List<String>)
    private data class Key(val description: String,val unit: String)
    fun compare(invoice: ScannerDocument, deliveries: List<ScannerDocument>): Report {
        val inv = InvoiceIntelligence.extract(invoice.ocrText)
        val reports = deliveries.map { DdtLineParser.parse(it.ocrText) }
        if (deliveries.isEmpty() || inv.blocked || inv.lines.isEmpty() ||
            reports.any { it.blocked || it.lines.isEmpty() })
            return Report(emptyList(),true,listOf("Righe OCR insufficienti: confronta i PDF manualmente"))
        val delivered = linkedMapOf<Key,BigDecimal>()
        val billed = linkedMapOf<Key,BigDecimal>()
        fun add(map: MutableMap<Key,BigDecimal>, desc: String,unit: String,qty: BigDecimal) {
            val key = Key(SupplierIntelligence.name(desc),unit)
            map[key] = (map[key] ?: BigDecimal.ZERO).add(qty)
        }
        reports.flatMap { it.lines }.forEach { add(delivered,it.description,it.unit,it.quantity) }
        inv.lines.forEach { add(billed,it.description,it.unit,it.quantity) }
        val rows = (delivered.keys + billed.keys).map { key ->
            val a = delivered[key]; val b = billed[key]
            Comparison(key.description,key.unit,a,b,when {
                a == null -> Difference.ONLY_INVOICE
                b == null -> Difference.ONLY_DELIVERY
                a.compareTo(b) == 0 -> Difference.SAME
                else -> Difference.DIFFERENT
            })
        }.sortedWith(compareBy<Comparison> { it.difference == Difference.SAME }.thenBy { it.description }.thenBy { it.unit })
        val warnings = mutableListOf("Confronto parziale OCR: nomi e unità esatti; nessuna conversione o prova di consegna.")
        if (reports.any { it.unparsed.isNotEmpty() }) warnings += "DDT con righe non interpretate: verificare tutte le pagine."
        if (inv.lines.size >= 100 || reports.any { it.lines.size >= 100 }) warnings += "Limite righe OCR raggiunto: confronto incompleto."
        return Report(rows,false,warnings)
    }
}

fun unresolvedSiteDocuments(rows: List<ScannerDocument>, expenses: Set<String>): Int = rows.count { row ->
    when {
        row.type == "DDT" -> DocumentReconciliation.owners(rows, row.ge360Id).singleOrNull()
            ?.let { DocumentReconciliation.validLinks(it, rows) } != true
        row.ddtReconciliation.isNotBlank() && !DocumentReconciliation.validLinks(row, rows) -> true
        row.expenseGe360Id.isNotBlank() -> row.expenseGe360Id !in expenses
        else -> row.type in setOf("FATTURA", "SCONTRINO", "RICEVUTA") &&
            row.status !in setOf(ScannerDocument.STATUS_NO_EXPENSE, ScannerDocument.STATUS_INVOICE_PAID)
    }
}
