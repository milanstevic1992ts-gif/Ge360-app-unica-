package it.edilmilan.ge360.preventivi

import java.math.BigDecimal
import java.math.RoundingMode
import java.util.Locale

/** Le fasi sono indicative. La scadenza dipende dal valore effettivamente eseguito. */
object EstimatePaymentPlan {
    data class Rate(val percent: Int, val amount: BigDecimal?, val condition: String) {
        val price: String get() = amount?.let { String.format(Locale.ITALY, "€ %,.2f + IVA", it) } ?: "Importo da definire"
    }

    // Le azioni prevalgono sui materiali, es. demolizione di piastrelle.
    private val phases = listOf(
        "allestimento" to "allestiment|protezione degli ambienti|trasporto manuale|trasporto difficoltoso|appartamento abitato",
        "rimozioni" to "demoli|rimozion|smontagg|scrostatur|raschiatur",
        "smaltimento" to "smaltiment|macerie",
        "impianti" to "^(?!.*tracce).*(?:impiant|idraulic|elettric)",
        "opere murarie" to "muratur|intonac|massett|sottofond|tracce|murett|tramezz|parete divisoria|vano porta|controtelai|nicchia|ripristin|pendenz|sistemazione delle malte",
        "cartongesso" to "cartongess|controsoffitt|controparet|isolament|coibentazion",
        "impermeabilizzazione" to "impermeabil|guaina",
        "preparazione delle superfici" to "rasatur|stuccatur|carteggiatur|fissativo|primer|livella|autolivell|aggrappant|\\bmuffa|posa su posa|posa in sovrapposizione",
        "posa e rivestimenti" to "piastrell|rivestiment|paviment|parquet|laminat|gres|mosaic|\\bspc\\b|resina",
        "pitturazione" to "pittur|tinteggi|imbiancatur|verniciatur",
        "finiture" to "finitur|siliconatur|sigillatur|pulizia finale|battiscop|tagli a 45|marmorin|tadelakt|spatolat|foglia|serrament|infiss|porte intern"
    ).map { (label, pattern) -> label to Regex("\\b(?:$pattern)") }

    /** Posto della lavorazione nell'ordine di cantiere; i lavori non riconosciuti vanno in fondo. */
    internal fun phaseIndex(title: String): Int = title.lowercase(Locale.ITALY).let { name ->
        phases.indexOfFirst { it.second.containsMatchIn(name) }.takeIf { it >= 0 } ?: phases.size
    }

    fun rates(record: EstimateRecord): List<Rate> {
        val items = record.items.filter { it.included && !it.optional }
        val pending = SimpleEstimatePricing.pendingItems(record).isNotEmpty()
        val total = if (pending) null else BigDecimal.valueOf(record.finalTotal).setScale(2, RoundingMode.HALF_UP)
        val part = total?.multiply(BigDecimal("0.40"))?.setScale(2, RoundingMode.HALF_UP)
        val weights = sortedMapOf<Int, BigDecimal>()
        var reliable = !pending
        for (item in items) {
            val name = item.name.lowercase(Locale.ITALY)
            val index = phases.indexOfFirst { it.second.containsMatchIn(name) }
            if (item.total < 0 || !item.total.isFinite() || (index < 0 && item.total > 0) ||
                Regex("\\b(senza|esclus\\w*|non)\\b").containsMatchIn(name)) reliable = false
            if (index >= 0 && item.total > 0 && item.total.isFinite())
                weights[index] = (weights[index] ?: BigDecimal.ZERO) + BigDecimal.valueOf(item.total)
        }
        val sum = weights.values.fold(BigDecimal.ZERO, BigDecimal::add)
        fun milestone(progress: Int): String {
            val base = "Quota di lavori eseguiti e verificati — $progress% del valore concordato."
            if (!reliable || weights.isEmpty()) return base
            val threshold = sum.multiply(BigDecimal.valueOf(progress.toLong(), 2))
            var done = BigDecimal.ZERO
            for ((index, amount) in weights) {
                done += amount
                if (done >= threshold) return "$base Fase indicativa: ${phases[index].first}."
            }
            return base
        }
        return listOf(
            Rate(40, part, milestone(40)),
            Rate(40, part, milestone(80)),
            Rate(20, part?.let { total - it - it },
                "Saldo alla consegna, dopo la verifica finale delle opere concordate.")
        )
    }

    fun summary(record: EstimateRecord) = rates(record).joinToString("\n", "PAGAMENTI SENZA ANTICIPO\n") {
        "${it.percent}% · ${it.price} — ${it.condition}"
    }
}
