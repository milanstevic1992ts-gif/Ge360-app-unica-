package it.edilmilan.ge360.preventivi

import java.util.UUID

internal data class VoiceNumber(val value: Double, val unit: String)
internal data class VoiceMoney(val value: Double, val rateUnit: String?)
internal data class VoiceFragment(val text: String, val candidateCodes: List<String>,
    val quantity: VoiceNumber?, val money: VoiceMoney?)
internal data class VoiceWork(val item: EstimateItem, val listPrice: Double?)

/** Local, bounded and deliberately conservative parsing. No execution of Jarvis output. */
internal object VoiceEstimateDraft {
    const val MAX_TEXT = 3000
    const val MAX_FRAGMENTS = 30
    private val numberPattern = """[0-9]+(?:[.,][0-9]+)*"""
    private val unitPattern = """metr[oi]\s+quadrat[oi]|metr[oi]\s+quadr[oi]|mq|m²|m2|metr[oi]\s+linear[ei]|ml|pezzi|pezzo|cad\.?|ore|ora|giornat[ae]"""
    private val quantityRegex = Regex("""(?<![\d.,-])($numberPattern)\s*($unitPattern)(?![\p{L}\d])""")
    private val rateSuffix = Regex("""^\s*(?:/|al(?:la)?\b|per\b)""")
    private val moneyRegex = Regex("""(?<![\d.,-])($numberPattern)\s*(?:€|euro\b)(?:\s*(?:/|al(?:la)?\s+|per\s+)(metr[oi]\s+quadrat[oi]|metr[oi]\s+quadr[oi]|mq|m²|m2|metr[oi]\s+linear[ei]|ml|pezzo|cad\.?|ora|giornata))?""")
    private val split = Regex("""[;\n]+|,(?!\d)|\.(?=\s|$)|\s+(?:e|poi)\s+(?=(?:devo\s+)?(?:stuccar\w*|rasar\w*|pitturar\w*|tinteggiar\w*|posar\w*|montar\w*|rifar\w*|ristrutturar\w*|demolir\w*|rimuover\w*|impermeabilizzar\w*|realizzar\w*|chiuder\w*|smaltir\w*|fare)\b)""", RegexOption.IGNORE_CASE)

    private val aliases = mapOf(
        "CAP-08" to listOf("stuccare","stuccatura","stuccaggio"),
        "RAS-RETE-001" to listOf("rasare con rete","rasatura armata","rasatura con rete"),
        "CAP-07" to listOf("rasare","rasatura"),
        "PIT-BIA-001" to listOf("pitturare","pittura","pitturazione","tinteggiare","tinteggiatura"),
        "PIT-LAV-001" to listOf("pittura lavabile","pitturazione lavabile"),
        "PAV-PIA-001" to listOf("piastrelle","piastrellare","piastrellatura"),
        "PAV-SPC-001" to listOf("spc","pavimento spc"),
        "BAT-001" to listOf("battiscopa","zoccolino"),
        "PAV-AUT-001" to listOf("autolivellante"),
        "CAR-CON-001" to listOf("controsoffitto","controsoffitti"),
        "CAP-03" to listOf("smaltimento","smaltire","macerie"),
        "CAP-02" to listOf("demolire","demolizione","demolizioni"),
        "CAP-05" to listOf("chiudere tracce","chiusura tracce","chiudere le tracce"),
        "CAP-06" to listOf("massetto","massetti","sottofondo"),
        "CAP-20" to listOf("impermeabilizzare","impermeabilizzazione"),
        "CAP-32" to listOf("vasca in doccia","trasformare la vasca in doccia"),
        "BAG-PIC-001" to listOf("bagno piccolo","rifare un bagno","rifare il bagno","bagno completo","ristrutturare un bagno","ristrutturazione bagno"),
        "BAG-GRA-001" to listOf("bagno grande","rifare un bagno","rifare il bagno","bagno completo","ristrutturare un bagno","ristrutturazione bagno"),
        "BAG-STD-001" to listOf("rifare un bagno","rifare il bagno","bagno completo","ristrutturare un bagno","ristrutturazione bagno")
    )

    private fun unit(raw: String): String? {
        val s = raw.trim()
        return when {
            s in setOf("mq","m²","m2") || "quadr" in s -> "m²"
            s == "ml" || "linear" in s -> "ml"
            s.startsWith("cad") || s.startsWith("pezz") -> "cad."
            s in setOf("ora","ore") -> "ora"
            s.startsWith("giornat") -> "giornata"
            else -> null
        }
    }

    /** Reject ambiguous separators; user may type a plain number in review. */
    private fun number(raw: String): Double? {
        if (raw.count { it == '.' || it == ',' } > 1) return null
        if (raw.contains('.') && raw.substringAfter('.').length == 3) return null
        return QuickEstimateInput.number(raw)
    }
    private fun negativePrefix(text: String, match: MatchResult): Boolean {
        val before = text.substring(0, match.range.first).trimEnd()
        return before.endsWith("-") || before.endsWith("−") || Regex("""\bmeno$""").containsMatchIn(before)
    }
    private fun phrase(haystack: String, needle: String): Boolean {
        if (needle.isBlank()) return false
        return Regex("""(?<![\p{L}\d])${Regex.escape(needle)}(?![\p{L}\d])""").containsMatchIn(haystack)
    }

    fun catalog(prices: List<PriceEntry>, technical: List<StandardWorkEntry>): Map<String, VoiceWork> {
        val out = linkedMapOf<String, VoiceWork>()
        technical.forEach { out[it.code] = VoiceWork(it.toEstimateItem(), null) }
        prices.filter { it.active && it.code.isNotBlank() && !it.code.startsWith("ROOM") &&
            !it.code.startsWith("BAGNO-") }.forEach { p ->
            val t = out[p.code]?.item ?: EstimateItem(priceListCode = p.code)
            out[p.code] = VoiceWork(t.copy(name = p.name, category = p.category, unit = p.unit, priceMode = p.priceMode,
                description = WorkDescriptions.forItem(p.code, p.name, t.description)),
                p.suggestedPrice?.takeIf { it.isFinite() && it >= 0 })
        }
        return out
    }

    fun parse(text: String, catalog: Map<String, VoiceWork>): List<VoiceFragment> {
        require(text.isNotBlank() && text.length <= MAX_TEXT) { "Inserisci un dettato da 1 a 3000 caratteri" }
        val clauses = text.trim().split(split).map { it.trim() }.filter { it.isNotBlank() }
        require(clauses.size in 1..MAX_FRAGMENTS) { "Usa al massimo 30 frasi alla volta" }
        return clauses.map { original ->
            val normalized = QuickEstimateInput.normalized(original)
            val hits = catalog.filter { (code, work) ->
                phrase(normalized, QuickEstimateInput.normalized(work.item.name)) ||
                    aliases[code].orEmpty().any { phrase(normalized, it) }
            }.keys.toList()
            val quantities = quantityRegex.findAll(normalized).toList()
            val money = moneyRegex.findAll(normalized).toList()
            val q = quantities.singleOrNull()?.let { match ->
                val value = number(match.groupValues[1])
                val u = unit(match.groupValues[2])
                if (value != null && value > 0 && u != null && !negativePrefix(normalized, match)) VoiceNumber(value, u) else null
            }
            val p = money.singleOrNull()?.let { match ->
                val value = number(match.groupValues[1])
                val rate = match.groupValues[2]
                val suffix = normalized.substring(match.range.last + 1)
                val unknownRate = rate.isBlank() && rateSuffix.containsMatchIn(suffix)
                if (value != null && !negativePrefix(normalized, match) && !unknownRate &&
                    (rate.isBlank() || unit(rate) != null)) VoiceMoney(value, unit(rate)) else null
            }
            VoiceFragment(original, hits, q, p)
        }
    }

    fun proposedQuantity(fragment: VoiceFragment, unit: String, body: Boolean): Double? =
        if (body) 1.0 else fragment.quantity?.takeIf { it.unit == unit }?.value
    fun proposedPrice(fragment: VoiceFragment, unit: String, body: Boolean): Double? =
        fragment.money?.takeIf { if (body) it.rateUnit == null else it.rateUnit == unit }?.value

    fun makeItem(template: EstimateItem, name: String, unit: String, body: Boolean,
                 quantity: String, price: String): EstimateItem {
        require(name.isNotBlank() && unit in EstimateStore.UNITS) { "Completa nome e unità" }
        val q = if (body) 1.0 else QuickEstimateInput.number(quantity)
        val p = QuickEstimateInput.number(price)
        require(q != null && q > 0 && p != null) { "Completa quantità positiva e prezzo valido" }
        return template.copy(id = 0, estimateId = 0, ge360Id = UUID.randomUUID().toString(), name = name.trim(),
            unit = unit, priceMode = if (body) "body" else "unit", quantity = q, unitPrice = p,
            total = 0.0, room = "", internalNote = "", included = true, optional = false)
    }

    /** Never mutate existing items or insert before the full proposal is validated. */
    fun validated(record: EstimateRecord, proposed: List<EstimateItem>): List<EstimateItem> {
        require(proposed.isNotEmpty()) { "Conferma almeno una lavorazione" }
        val added = mutableListOf<EstimateItem>()
        for (row in proposed) {
            require(row.id == 0L && row.estimateId == 0L && row.ge360Id.isNotBlank() &&
                row.internalNote.isBlank() && row.included && !row.optional &&
                row.name.isNotBlank() && row.unit in EstimateStore.UNITS &&
                row.quantity.isFinite() && row.quantity > 0 &&
                row.unitPrice.isFinite() && row.unitPrice >= 0 &&
                !row.priceListCode.startsWith("ROOM") && !row.priceListCode.startsWith("BAGNO-")) {
                "Voce non valida: ${row.name}"
            }
            require((record.items + added).none { it.ge360Id == row.ge360Id || SmartPackages.conflicts(it, row) }) {
                "Possibile doppione: ${row.name}"
            }
            added += row.copy()
        }
        recalculateEstimate(record.copy(items = (record.items + added).map { it.copy() }.toMutableList()))
        return added
    }
}
