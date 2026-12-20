package it.edilmilan.ge360.scanner

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth

/**
 * Fattura differita di fine mese: il fornitore richiama i DDT del mese, che possono
 * appartenere a cantieri diversi. Qui si abbinano i DDT richiamati a quelli caricati,
 * si segnalano quelli mancanti o non fatturati e si ripartisce l'imponibile sui cantieri.
 * Solo calcolo: niente viene salvato, la conferma resta all'utente.
 */
internal object MonthlyInvoiceAllocation {
    const val NO_JOBSITE = ""

    data class Share(val jobsiteId: String, val jobsiteTitle: String, val ddtNumbers: List<String>, val taxableCents: Long)

    data class Result(
        val matched: List<ScannerDocument>,
        /** Numeri di DDT richiamati in fattura ma non caricati nell'app. */
        val missingDdtNumbers: List<String>,
        /** DDT dello stesso fornitore, del periodo, che la fattura non richiama. */
        val unbilled: List<ScannerDocument>,
        val shares: List<Share>,
        /** true quando i prezzi non bastano e la ripartizione e' per numero di DDT. */
        val estimated: Boolean,
        val warnings: List<String>
    )

    private data class Key(val description: String, val unit: String)

    fun allocate(invoice: ScannerDocument, all: List<ScannerDocument>): Result {
        require(invoice.type == "FATTURA") { "Serve una fattura" }
        val warnings = mutableListOf<String>()
        val invoiceDate = runCatching { LocalDate.parse(invoice.documentDate) }.getOrNull()
        if (invoiceDate == null) warnings += "Data fattura mancante: controlla il periodo dei DDT."

        val references = DocumentReconciliation.references(invoice.ocrText)
        val candidates = all.filter { d ->
            d.type == "DDT" && d.ge360Id != invoice.ge360Id &&
                DocumentReconciliation.sameSupplier(invoice, d) &&
                notAfter(d, invoiceDate) &&
                DocumentReconciliation.owners(all, d.ge360Id).none { it.ge360Id != invoice.ge360Id }
        }
        val byNumber = candidates.groupBy { DocumentReconciliation.number(it.documentNumber) }
        val matched = references.mapNotNull { byNumber[it]?.firstOrNull() }
        references.filter { (byNumber[it]?.size ?: 0) > 1 }.forEach {
            warnings += "DDT $it caricato piu' volte: controlla i doppioni."
        }
        val missing = references.filter { it !in byNumber }.sorted()
        val period = invoiceDate?.let { setOf(YearMonth.from(it), YearMonth.from(it).minusMonths(1)) }
        val unbilled = candidates.filter { d ->
            DocumentReconciliation.number(d.documentNumber) !in references &&
                period != null && runCatching { YearMonth.from(LocalDate.parse(d.documentDate)) in period }.getOrDefault(false)
        }.sortedBy { it.documentDate }

        val taxable = InvoiceIntelligence.stored(invoice.taxableAmount)
            ?: InvoiceIntelligence.extract(invoice.ocrText).taxable
        if (taxable == null) {
            warnings += "Imponibile non letto: inseriscilo per ripartire la fattura sui cantieri."
            return Result(matched, missing, unbilled, emptyList(), false, warnings)
        }
        if (matched.isEmpty()) {
            warnings += "Nessun DDT abbinato: la fattura non si puo' ripartire."
            return Result(matched, missing, unbilled, emptyList(), false, warnings)
        }
        if (matched.any { it.jobsiteId.isBlank() }) warnings += "Ci sono DDT senza cantiere: assegnali prima di confermare."

        val values = pricedValues(invoice, matched)
        val estimated = values == null
        if (estimated) warnings += "Prezzi non abbinabili riga per riga: ripartizione stimata per numero di DDT."
        val weights = values ?: matched.associate { it.ge360Id to BigDecimal.ONE }

        val groups = matched.groupBy { it.jobsiteId }
        val groupWeights = groups.mapValues { (_, docs) -> docs.fold(BigDecimal.ZERO) { acc, d -> acc.add(weights.getValue(d.ge360Id)) } }
        val cents = split(taxable, groupWeights)
        val shares = groups.map { (jobsite, docs) ->
            Share(jobsite, docs.first().jobsiteTitle, docs.map { it.documentNumber }.sorted(), cents.getValue(jobsite))
        }.sortedByDescending { it.taxableCents }
        if (missing.isNotEmpty()) warnings += "La fattura richiama DDT non caricati: la ripartizione e' parziale."
        return Result(matched, missing, unbilled, shares, estimated, warnings)
    }

    private fun notAfter(d: ScannerDocument, invoiceDate: LocalDate?): Boolean {
        if (invoiceDate == null) return true
        return runCatching { !LocalDate.parse(d.documentDate).isAfter(invoiceDate) }.getOrDefault(false)
    }

    /** Valore di ogni DDT = quantita' consegnate x prezzo unitario della stessa riga in fattura. */
    private fun pricedValues(invoice: ScannerDocument, ddts: List<ScannerDocument>): Map<String, BigDecimal>? {
        val inv = InvoiceIntelligence.extract(invoice.ocrText)
        if (inv.blocked || inv.lines.isEmpty()) return null
        val prices = inv.lines.filter { it.quantity.signum() > 0 }
            .groupBy { Key(SupplierIntelligence.name(it.description), it.unit) }
            .mapValues { (_, rows) ->
                val qty = rows.fold(BigDecimal.ZERO) { a, r -> a.add(r.quantity) }
                BigDecimal.valueOf(rows.sumOf { it.lineTotal }).divide(qty, 6, RoundingMode.HALF_UP)
            }
        val out = mutableMapOf<String, BigDecimal>()
        for (d in ddts) {
            val report = DdtLineParser.parse(d.ocrText)
            if (report.blocked || report.lines.isEmpty()) return null
            var value = BigDecimal.ZERO
            for (line in report.lines) {
                val price = prices[Key(SupplierIntelligence.name(line.description), line.unit)] ?: return null
                value = value.add(line.quantity.multiply(price))
            }
            out[d.ge360Id] = value
        }
        return if (out.values.all { it.signum() == 0 }) null else out
    }

    /** Ripartizione esatta al centesimo (metodo del resto maggiore). */
    fun <K> split(totalCents: Long, weights: Map<K, BigDecimal>): Map<K, Long> {
        val sum = weights.values.fold(BigDecimal.ZERO) { a, b -> a.add(b) }
        require(sum.signum() > 0) { "Pesi non validi" }
        val total = BigDecimal.valueOf(totalCents)
        val exact = weights.mapValues { (_, w) -> total.multiply(w).divide(sum, 10, RoundingMode.HALF_UP) }
        val floor = exact.mapValues { it.value.setScale(0, RoundingMode.FLOOR).toLong() }.toMutableMap()
        var left = totalCents - floor.values.sum()
        exact.entries.sortedByDescending { it.value.subtract(it.value.setScale(0, RoundingMode.FLOOR)) }
            .forEach { if (left > 0) { floor[it.key] = floor.getValue(it.key) + 1; left-- } }
        return floor
    }
}
