package it.edilmilan.ge360.scanner

import java.math.BigDecimal
import java.util.Locale

/** Conservative local extraction; no prices or financial side effects. */
object DdtLineParser {
    data class Line(val description: String, val articleCode: String, val quantity: BigDecimal,
                    val unit: String, val page: Int, val original: String)
    data class Report(val lines: List<Line>, val unparsed: List<String>, val blocked: Boolean)
    private val unitRx = "(?:PZ|PCE|PCS|PEZZI|NR|N\\.|KG|KGS|T|TON|SACCHI|SACCO|SAC|SCATOLE|SCATOLA|CONF|CONFEZIONI|LASTRE|LASTRA|M2|MQ|M²|M3|MC|M³|ML|MT|M|L|LT|LITRI)"
    private val qtyRx = "(\\d+(?:[.,]\\d{1,3})?|\\d{1,3}(?:\\.\\d{3})+,\\d{1,3})"
    private val row = Regex("(?i)^(.{2,240}?)\\s+($unitRx)\\s+$qtyRx\\s*$")
    private val reverseRow = Regex("(?i)^(.{2,240}?)\\s+$qtyRx\\s+($unitRx)\\s*$")
    private val codeRow = Regex("^(?:([A-Za-z0-9][A-Za-z0-9._/-]{1,39})\\s*\\|\\s*)?(.+)$")
    private val excluded = Regex("(?i)^(?:TOTALE|TOT\\.|SUBTOTALE|IMPONIBILE|IVA|PESO|COLLI|CAUSALE|TRASPORTATORE|DESTINAZIONE|DOCUMENTO|DDT|FATTURA|PAGINA|NUMERO|DATA|RIF\\.|RIFERIMENTO|CODICE\\s+ARTICOLO|ARTICOLO\\s+DESCRIZIONE|DESCRIZIONE\\s+UM|PORTO|FIR)\\b.*")
    fun normalizeUnit(raw: String): String? = when (raw.trim().uppercase(Locale.ROOT)) {
        "PZ","PCE","PCS","PEZZI","NR","N." -> "pz"
        "KG","KGS" -> "kg"
        "T","TON" -> "t"
        "SACCHI","SACCO","SAC" -> "sacchi"
        "SCATOLE","SCATOLA" -> "scatole"
        "CONF","CONFEZIONI" -> "conf"
        "LASTRE","LASTRA" -> "lastre"
        "M2","MQ","M²" -> "m²"
        "M3","MC","M³" -> "m³"
        "ML","MT","M" -> "m"
        "L","LT","LITRI" -> "l"
        else -> null
    }
    fun quantity(raw: String): BigDecimal? {
        val text = raw.trim()
        val canonical = when {
            Regex("^\\d+(?:,\\d{1,3})?$").matches(text) -> text.replace(',', '.')
            Regex("^\\d+\\.\\d{1,2}$").matches(text) -> text
            Regex("^\\d{1,3}(?:\\.\\d{3})+,\\d{1,3}$").matches(text) -> text.replace(".", "").replace(',', '.')
            else -> return null
        }
        return canonical.toBigDecimalOrNull()?.takeIf {
            it.signum() > 0 && it.toDouble().isFinite() && BigDecimal.valueOf(it.toDouble()).compareTo(it) == 0
        }
    }

    fun parse(text: String): Report {
        val decision = DocumentClassificationEngine.classify(text)
        if (decision.state != DocumentClassificationEngine.State.RECOGNIZED || decision.type != "DDT")
            return Report(emptyList(), emptyList(), true)
        val lines = mutableListOf<Line>()
        val skipped = mutableListOf<String>()
        text.split('\u000C').forEachIndexed { index, page ->
            page.lineSequence().forEach { raw ->
                val original = raw.trim()
                val value = original.replace('\u00A0',' ').replace(Regex("[\\t;]+"), " ")
                    .replace(Regex("\\s+"), " ").trim()
                if (value.isBlank() || excluded.matches(value)) return@forEach
                val m = row.matchEntire(value)
                val reverse = if (m == null) reverseRow.matchEntire(value) else null
                val desc = m?.groupValues?.get(1) ?: reverse?.groupValues?.get(1)
                val qty = (m?.groupValues?.get(3) ?: reverse?.groupValues?.get(2))?.let(::quantity)
                val unit = (m?.groupValues?.get(2) ?: reverse?.groupValues?.get(3))?.let(::normalizeUnit)
                val parsed = desc?.let { codeRow.matchEntire(it.trim()) }
                val name = parsed?.groupValues?.get(2)?.trim().orEmpty()
                if (qty != null && unit != null && name.any(Char::isLetter) && !excluded.matches(name)) {
                    if (lines.size < 100) lines += Line(name, parsed?.groupValues?.get(1).orEmpty(), qty, unit, index + 1, original)
                    else if (skipped.size < 100) skipped += "Pagina " + (index+1) + ": limite righe raggiunto"
                } else if (skipped.size < 100 && value.any(Char::isDigit)) skipped += "Pagina " + (index+1) + ": " + original
            }
        }
        return Report(lines, skipped, false)
    }
}
