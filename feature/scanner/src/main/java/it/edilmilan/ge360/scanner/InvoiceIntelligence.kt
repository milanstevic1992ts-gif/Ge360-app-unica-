package it.edilmilan.ge360.scanner

import it.edilmilan.ge360.core.common.economy.EconomicEngine
import java.math.BigDecimal
import java.time.LocalDate

/** Explicit labels only: amount due and invoice total are separate. */
internal object InvoiceIntelligence {
    data class Line(val description: String, val quantity: BigDecimal, val unit: String,
                    val lineTotal: Long, val page: Int, val original: String)
    data class Proposal(val taxable: Long?, val vat: Long?, val total: Long?, val payable: Long?,
                        val vatIds: List<String>, val dueDates: List<String>, val lines: List<Line>,
                        val warnings: List<String>, val blocked: Boolean)
    private const val money = "(?:\\d{1,3}(?:\\.\\d{3})+,\\d{2}|\\d+[,.]\\d{2}|\\d+)"
    fun cents(raw: String): Long? {
        val s = raw.trim().replace("€", "").trim()
        val canonical = when {
            Regex("^\\d+(?:,\\d{1,2})?$").matches(s) -> s.replace(',', '.')
            Regex("^\\d+\\.\\d{1,2}$").matches(s) -> s
            Regex("^\\d{1,3}(?:\\.\\d{3})+,\\d{2}$").matches(s) -> s.replace(".", "").replace(',', '.')
            else -> return null
        }
        return runCatching { canonical.toBigDecimal().movePointRight(2).longValueExact() }
            .getOrNull()?.takeIf { it >= 0 }
    }
    fun stored(value: Double?): Long? = value?.let {
        runCatching { EconomicEngine.cents(it).takeIf { n -> n >= 0 && EconomicEngine.euroDouble(n) == it } }.getOrNull()
    }
    fun coherent(taxable: Long?, vat: Long?, total: Long?): Boolean =
        taxable != null && vat != null && total != null &&
            runCatching { Math.addExact(taxable, vat) == total }.getOrDefault(false)

    fun validItalianVat(raw: String): Boolean {
        val n = raw.removePrefix("IT")
        if (!Regex("^\\d{11}$").matches(n) || n == "00000000000") return false
        val sum = n.take(10).mapIndexed { i, ch ->
            val x = ch.digitToInt() * if (i % 2 == 0) 1 else 2
            if (x > 9) x - 9 else x
        }.sum()
        return (10 - sum % 10) % 10 == n.last().digitToInt()
    }
    fun extract(text: String): Proposal {
        val decision = DocumentClassificationEngine.classify(text)
        if (decision.state != DocumentClassificationEngine.State.RECOGNIZED || decision.type != "FATTURA" || decision.creditNote)
            return Proposal(null,null,null,null,emptyList(),emptyList(),emptyList(),listOf("Tipo OCR non verificato come fattura"),true)
        val warnings = mutableListOf<String>()
        val rows = text.lineSequence().map { it.trim() }.filter { it.isNotBlank() }.toList()
        fun amount(label: String, pattern: String): Long? {
            val rx = Regex("(?i)^(?:$pattern)\\s*[:=]?\\s*(?:€|EUR)?\\s*($money)\\s*(?:€|EUR)?\\s*$")
            val values = rows.mapNotNull { rx.matchEntire(it)?.groupValues?.get(1)?.let(::cents) }.distinct()
            if (values.size > 1) warnings += "$label: valori discordanti"
            return values.singleOrNull()
        }
        val taxable = amount("Imponibile", "TOT\\.?\\s*IMPONIBILE|TOTALE\\s+IMPONIBILE|IMPONIBILE")
        val vat = amount("IVA", "TOT\\.?\\s*(?:IVA|IMPOSTA)|TOTALE\\s+(?:IVA|IMPOSTA)|IVA|IMPOSTA")
        val total = amount("Totale fattura", "TOT\\.?\\s*(?:DOCUMENTO|FATTURA)|TOTALE\\s+(?:DOCUMENTO|FATTURA)|IMPORTO\\s+TOTALE")
        val payable = amount("Da pagare", "TOTALE\\s+DA\\s+PAGARE|NETTO\\s+DA\\s+PAGARE|DA\\s+PAGARE|IMPORTO\\s+DA\\s+PAGARE")
        if (taxable != null && vat != null && total != null && !coherent(taxable,vat,total))
            warnings += "Imponibile + IVA differisce dal totale: controlla arrotondamenti e altre voci"
        if (payable != null && total != null && payable != total)
            warnings += "Importo da pagare diverso dal totale: verificare ritenute, acconti o altre condizioni"
        val vatIds = Regex("(?i)(?:P\\.?\\s*IVA|PARTITA\\s+IVA)\\s*[:=]?\\s*((?:IT)?\\s*\\d{11})(?!\\d)")
            .findAll(text).map { it.groupValues[1].uppercase().replace(" ", "") }.distinct().toList()
        if (vatIds.any { !validItalianVat(it) }) warnings += "Partita IVA OCR con formato/checksum da controllare"
        if (vatIds.size > 1) warnings += "Più partite IVA: identificare il fornitore dal PDF"
        val dates = mutableListOf<String>()
        val dueRx = Regex("(?i)^(?:DATA\\s+)?SCADENZA(?:\\s+PAGAMENTO)?\\s*[:=]?\\s*(\\d{1,2})[/.-](\\d{1,2})[/.-](\\d{4})\\s*$")
        rows.forEach { row ->
            dueRx.matchEntire(row)?.let {
                val d = runCatching { LocalDate.of(it.groupValues[3].toInt(),it.groupValues[2].toInt(),it.groupValues[1].toInt()) }.getOrNull()
                if (d == null) warnings += "Scadenza non valida" else dates += d.toString()
            }
        }
        // Only explicit pipe-separated rows with line total, never confuse unit prices and totals.
        val lines = mutableListOf<Line>()
        text.split('\u000C').forEachIndexed { index, page ->
            page.lineSequence().forEach { raw ->
                val parts = raw.split('|').map { it.trim() }
                if (parts.size == 4 && parts[0].any(Char::isLetter) &&
                    !Regex("(?i)^(?:TOTALE|IMPONIBILE|IVA|SCADENZA|RIF\\.|DDT).*").matches(parts[0])) {
                    val qty = DdtLineParser.quantity(parts[1])
                    val unit = DdtLineParser.normalizeUnit(parts[2])
                    val value = cents(parts[3])
                    if (qty != null && unit != null && value != null && lines.size < 100)
                        lines += Line(parts[0],qty,unit,value,index+1,raw.trim())
                }
            }
        }
        return Proposal(taxable,vat,total,payable,vatIds,dates.distinct().sorted(),lines,warnings.distinct(),false)
    }
}
