package it.edilmilan.ge360.scanner

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.time.YearMonth

/**
 * Daily deliveries are the cost, the periodic invoice only checks them.
 *
 * Pure arithmetic: nothing here writes. An invoice squares when the expenses of its DDT, VAT
 * included, give its total. If they do not, the reason is looked for before proposing a correction.
 */
internal object InvoiceSquare {
    private const val WINDOW_DAYS = 62L
    private val vatRates = listOf(22, 10, 5, 4)
    private val lineTotal = Regex("((?:\\d{1,3}(?:\\.\\d{3})+|\\d+),\\d{2})\\s*(?:€|EUR)?(?:\\s+\\d{1,2}\\s*%?)?\\s*$")
    private val closing = Regex("(?i)^\\s*(?:TOT|IMPONIBILE|IMPOSTA|IVA|SCADENZ|PAGAMENTO|BANCA|IBAN)")

    /** [cents] is the expense already in Spese; [billedNet] what the invoice charges for this DDT, VAT excluded. */
    data class Row(val document: ScannerDocument, val cents: Long?, val billedNet: Long?, val quoted: Boolean)

    data class Statement(val totalCents: Long?, val rows: List<Row>, val missing: List<String>, val extraCents: Long,
                         val accepted: DocumentReconciliation.Accepted? = null) {
        val sumCents: Long = rows.fold(extraCents) { sum, row -> Math.addExact(sum, row.cents ?: 0L) }
        val withoutAmount: List<Row> get() = rows.filter { it.cents == null }
        /** Each line may be rounded by one cent. */
        val toleranceCents: Long get() = maxOf(5L, rows.size.toLong())
        val gapCents: Long? get() = totalCents?.let { it - sumCents }
        /** Not worth a question: up to 5 € or 1% of the invoice, never over 20 € or 5% of it. Same rule as the server. */
        val ignoredCents: Long get() = maxOf(toleranceCents, (totalCents ?: 0L).let { minOf(maxOf(500L, it / 100), 2_000L, it / 20) })
        val balanced: Boolean get() = rows.isNotEmpty() && withoutAmount.isEmpty() && gapCents?.let { gap ->
            Math.abs(gap) <= toleranceCents || (Math.abs(gap) <= ignoredCents && vatRate == null) } == true
        /** The operator chose the DDT for exactly these amounts. */
        val ddtAccepted: Boolean get() = accepted != null && withoutAmount.isEmpty() && accepted.ddtCents == sumCents && accepted.invoiceCents == totalCents
        val settled: Boolean get() = balanced || ddtAccepted
        val complete: Boolean get() = missing.isEmpty() && rows.all { it.quoted }
        /** The gap is exactly the VAT: the DDT were recorded without it. */
        val vatRate: Int? get() = gapCents?.takeIf { it > toleranceCents && withoutAmount.isEmpty() && missing.isEmpty() }?.let { gap ->
            vatRates.firstOrNull { rate -> Math.abs(vat(sumCents - extraCents, rate) - gap) <= toleranceCents }
        }
    }

    fun vat(netCents: Long, rate: Int): Long = BigDecimal.valueOf(netCents).multiply(BigDecimal.valueOf(rate.toLong()))
        .divide(BigDecimal.valueOf(100), 0, RoundingMode.HALF_UP).longValueExact()

    fun linkedIds(invoice: ScannerDocument): Set<String> =
        runCatching { DocumentReconciliation.decode(invoice.ddtReconciliation) }.getOrNull()?.deliveries?.map { it.id }?.toSet().orEmpty()

    /** 0077, 77 and 77/26 are the same DDT; 77/25 and 77/26 are not. */
    fun sameNumber(a: String, b: String): Boolean {
        fun parts(value: String) = DocumentReconciliation.number(value).split('/', limit = 2)
            .let { it[0].trimStart('0') to it.getOrElse(1) { "" }.removePrefix("20") }
        val (first, firstYear) = parts(a)
        val (second, secondYear) = parts(b)
        return first.isNotBlank() && first == second && (firstYear.isBlank() || secondYear.isBlank() || firstYear == secondYear)
    }

    fun quotes(invoice: ScannerDocument, ddt: ScannerDocument): Boolean = ddt.documentNumber.isNotBlank() &&
        DocumentReconciliation.sameSupplier(invoice, ddt) &&
        DocumentReconciliation.references(invoice.ocrText).any { sameNumber(it, ddt.documentNumber) }

    /** DDT of the same supplier that this invoice may bill: free, recent and with a cost of their own. */
    fun candidates(invoice: ScannerDocument, all: List<ScannerDocument>): List<ScannerDocument> {
        val taken = all.filter { it.type == "FATTURA" && it.ge360Id != invoice.ge360Id }.flatMap { linkedIds(it) }.toSet()
        val linked = linkedIds(invoice)
        val day = runCatching { LocalDate.parse(invoice.documentDate) }.getOrNull() ?: return emptyList()
        return all.filter { ddt ->
            ddt.ge360Id !in taken && ddt.status != ScannerDocument.STATUS_NO_EXPENSE && DocumentReconciliation.compatible(invoice, ddt) &&
                (ddt.ge360Id in linked || quotes(invoice, ddt) || !LocalDate.parse(ddt.documentDate).isBefore(day.minusDays(WINDOW_DAYS)))
        }.sortedWith(compareBy<ScannerDocument>({ it.documentDate }, { it.documentNumber }))
    }

    /** Free DDT of the same weeks under another supplier name, to unify when the name was read differently. */
    fun otherNames(invoice: ScannerDocument, all: List<ScannerDocument>): Map<String, List<ScannerDocument>> {
        val day = runCatching { LocalDate.parse(invoice.documentDate) }.getOrNull() ?: return emptyMap()
        val taken = all.filter { it.type == "FATTURA" }.flatMap { linkedIds(it) }.toSet()
        return all.filter { ddt ->
            ddt.type == "DDT" && ddt.ge360Id !in taken && ddt.status != ScannerDocument.STATUS_NO_EXPENSE &&
                !DocumentReconciliation.sameSupplier(invoice, ddt) && runCatching { LocalDate.parse(ddt.documentDate) }.getOrNull()
                    ?.let { !it.isAfter(day) && !it.isBefore(day.minusDays(WINDOW_DAYS)) } == true
        }.groupBy { it.supplier.trim().ifBlank { "Senza nome" } }
    }

    /** First payment date printed on the invoice. */
    fun dueDate(invoice: ScannerDocument): LocalDate? =
        InvoiceIntelligence.extract(invoice.ocrText).dueDates.firstOrNull()?.let { runCatching { LocalDate.parse(it) }.getOrNull() }

    /** Confirmed ones, otherwise those quoted by the invoice, otherwise every candidate. */
    fun proposed(invoice: ScannerDocument, all: List<ScannerDocument>): List<ScannerDocument> {
        val rows = candidates(invoice, all)
        val linked = linkedIds(invoice)
        if (linked.isNotEmpty()) return rows.filter { it.ge360Id in linked }
        return rows.filter { quotes(invoice, it) }.ifEmpty { if (DocumentReconciliation.references(invoice.ocrText).isEmpty()) rows else emptyList() }
    }

    fun billsDeliveries(invoice: ScannerDocument, all: List<ScannerDocument>): Boolean = linkedIds(invoice).isNotEmpty() ||
        DocumentReconciliation.references(invoice.ocrText).isNotEmpty() || candidates(invoice, all).isNotEmpty()

    fun statement(invoice: ScannerDocument, selected: List<ScannerDocument>, ledger: DocumentExpensePolicy.Ledger): Statement {
        val split = billedByDelivery(invoice)
        val references = DocumentReconciliation.references(invoice.ocrText)
        return Statement(
            InvoiceIntelligence.stored(invoice.totalAmount)?.takeIf { it > 0 },
            selected.map { ddt ->
                Row(ddt, ledger.cents(ddt.expenseGe360Id), split.entries.firstOrNull { sameNumber(it.key, ddt.documentNumber) }?.value, quotes(invoice, ddt))
            },
            references.filter { number -> selected.none { sameNumber(number, it.documentNumber) } }.sorted(),
            ledger.cents(ReceiptExpenseIdentity.forInvoiceDifference(invoice.ge360Id)) ?: 0L,
            runCatching { DocumentReconciliation.decode(invoice.ddtReconciliation) }.getOrNull()
                ?.takeIf { it.invoiceFingerprint == DocumentReconciliation.fingerprint(invoice) }?.accepted
        )
    }

    /**
     * Net amount of each DDT as printed on the invoice. The reading is a guess, so it is used only
     * when all the DDT together give exactly the taxable amount; otherwise the result is empty.
     */
    fun billedByDelivery(invoice: ScannerDocument): Map<String, Long> {
        val taxable = InvoiceIntelligence.stored(invoice.taxableAmount)?.takeIf { it > 0 }
            ?: InvoiceIntelligence.extract(invoice.ocrText).taxable ?: return emptyMap()
        val sums = linkedMapOf<String, Long>()
        var current = ""
        for (line in invoice.ocrText.lineSequence()) {
            val reference = DocumentReconciliation.references(line).singleOrNull()
            when {
                reference != null -> { current = reference; sums.putIfAbsent(reference, 0L) }
                closing.containsMatchIn(line) -> current = ""
                current.isNotBlank() -> lineTotal.find(line)?.groupValues?.get(1)?.let { InvoiceIntelligence.cents(it) }
                    ?.let { sums[current] = Math.addExact(sums.getValue(current), it) }
            }
        }
        return if (sums.isNotEmpty() && sums.values.all { it > 0 } && sums.values.sum() == taxable) sums else emptyMap()
    }

    /** Splits [total] by weight; the cents lost by rounding go to the largest remainders, so the sum is exact. */
    fun allocate(total: Long, weights: List<Long>): List<Long> {
        require(total > 0 && weights.isNotEmpty() && weights.all { it > 0 })
        val sum = BigDecimal.valueOf(weights.fold(0L) { a, b -> Math.addExact(a, b) })
        val exact = weights.map { BigDecimal.valueOf(total).multiply(BigDecimal.valueOf(it)).divide(sum, 8, RoundingMode.DOWN) }
        val floor = exact.map { it.setScale(0, RoundingMode.DOWN).longValueExact() }.toMutableList()
        val order = exact.indices.sortedWith(compareByDescending<Int> { exact[it].subtract(BigDecimal.valueOf(floor[it])) }.thenBy { it })
        for (i in 0 until (total - floor.sum()).toInt()) floor[order[i % order.size]]++
        return floor
    }

    /**
     * New DDT amounts that make the invoice square, or null when the data are not enough.
     * The prices printed on the invoice come first, then the missing amount, then a proportional correction.
     */
    fun correction(statement: Statement): Map<String, Long>? {
        val target = (statement.totalCents ?: return null) - statement.extraCents
        val rows = statement.rows
        if (rows.isEmpty() || target <= 0) return null
        val billed = rows.mapNotNull { it.billedNet }
        val amounts = when {
            billed.size == rows.size && statement.missing.isEmpty() -> allocate(target, billed)
            statement.withoutAmount.isEmpty() -> allocate(target, rows.map { it.cents ?: return null })
            statement.withoutAmount.size == 1 -> rows.map { it.cents ?: (statement.gapCents ?: return null) }
            else -> return null
        }
        if (amounts.any { it <= 0 }) return null
        return rows.indices.filter { rows[it].cents != amounts[it] }.associate { rows[it].document.ge360Id to amounts[it] }
    }

    enum class MonthState(val label: String) {
        // From the quietest to the most urgent: the screen shows the last ones first.
        SQUARED("Quadrato con la fattura"), WAITING("In attesa della fattura"),
        LATE("Fattura non ancora arrivata"), TO_CHECK("Fattura arrivata: da quadrare")
    }
    data class SupplierMonth(val supplier: String, val deliveries: List<ScannerDocument>, val sumCents: Long, val withoutAmount: Int,
                             val invoices: List<ScannerDocument>, val state: MonthState)

    /** What each supplier delivered in a month and whether its invoice has checked it. */
    fun month(month: YearMonth, all: List<ScannerDocument>, ledger: DocumentExpensePolicy.Ledger, today: LocalDate): List<SupplierMonth> {
        val invoices = all.filter { it.type == "FATTURA" }
        return all.filter { it.type == "DDT" && it.status != ScannerDocument.STATUS_NO_EXPENSE && it.documentDate.startsWith(month.toString()) }
            .fold(mutableListOf<MutableList<ScannerDocument>>()) { groups, ddt ->
                groups.firstOrNull { DocumentReconciliation.sameSupplier(it.first(), ddt) }?.add(ddt) ?: groups.add(mutableListOf(ddt))
                groups
            }.map { rows ->
                val squaring = invoices.filter { invoice -> rows.any { it.ge360Id in linkedIds(invoice) } }
                val linked = squaring.flatMap { linkedIds(it) }.toSet()
                val open = rows.filter { it.ge360Id !in linked }
                val arrived = invoices.filter { invoice -> linkedIds(invoice).isEmpty() && !ledger.registered(invoice) &&
                    open.any { DocumentReconciliation.compatible(invoice, it) } }
                val state = when {
                    open.isEmpty() && squaring.all { statement(it, proposed(it, all), ledger).settled } -> MonthState.SQUARED
                    open.isEmpty() || arrived.isNotEmpty() -> MonthState.TO_CHECK
                    // A deferred invoice is due by the 15th of the following month.
                    today.isAfter(month.plusMonths(1).atDay(15)) -> MonthState.LATE
                    else -> MonthState.WAITING
                }
                SupplierMonth(rows.maxByOrNull { it.documentDate }?.supplier.orEmpty().ifBlank { "Fornitore da indicare" },
                    rows.sortedBy { it.documentDate }, rows.sumOf { ledger.cents(it.expenseGe360Id) ?: 0L },
                    rows.count { ledger.cents(it.expenseGe360Id) == null }, (squaring + arrived).distinctBy { it.ge360Id }, state)
            }.sortedWith(compareByDescending<SupplierMonth> { it.state.ordinal }.thenBy { it.supplier })
    }

    /** Shown next to the amount of a DDT; null means that VAT is already included. */
    val rateChoices: List<Pair<String, Int?>> = listOf<Pair<String, Int?>>("IVA compresa" to null) + vatRates.map { "+ IVA $it%" to it }

    /** Rate used last time with this supplier: a DDT usually shows prices without VAT. */
    fun usualRate(document: ScannerDocument, all: List<ScannerDocument>): Int? = all
        .filter { it.type == "DDT" && it.ge360Id != document.ge360Id && DocumentReconciliation.sameSupplier(it, document) }
        .sortedByDescending { it.updatedAt }.firstNotNullOfOrNull { old ->
            val net = InvoiceIntelligence.stored(old.taxableAmount)?.takeIf { it > 0 } ?: return@firstNotNullOfOrNull null
            val tax = InvoiceIntelligence.stored(old.vatAmount) ?: return@firstNotNullOfOrNull null
            vatRates.firstOrNull { vat(net, it) == tax }
        }
}
