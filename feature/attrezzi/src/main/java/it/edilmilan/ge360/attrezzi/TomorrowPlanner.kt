package it.edilmilan.ge360.attrezzi

import java.util.Locale

/**
 * "Domani cosa porto e cosa compro", per tutti i cantieri insieme.
 * Parte da attrezzi e materiali segnati per ogni cantiere e dal magazzino.
 * Non e' rigido: il margine si sceglie, e la lista e' un aiuto, non un ordine.
 */
object TomorrowPlanner {
    data class Job(val id: String, val title: String)

    data class ToolNeed(val name: String, val jobsites: List<String>) {
        /** Lo stesso attrezzo serve in piu' cantieri nello stesso giorno. */
        val conflict: Boolean get() = jobsites.size > 1
    }

    data class MaterialNeed(
        val name: String,
        val unit: String,
        val needed: Double,
        val inStock: Double?,
        val toBuy: Double,
        val perJobsite: List<Pair<String, Double>>
    )

    data class Plan(val tools: List<ToolNeed>, val fromStock: List<MaterialNeed>, val toBuy: List<MaterialNeed>)

    private val active = setOf(JobResource.STATUS_TO_BRING, "Mancante")

    private fun key(name: String, unit: String) =
        name.trim().lowercase(Locale.ITALIAN).replace(Regex("\\s+"), " ") + "|" + unit.trim().lowercase(Locale.ITALIAN)

    fun plan(
        jobs: List<Job>,
        resources: Map<String, List<JobResource>>,
        stock: (name: String, unit: String) -> Double?,
        marginPercent: Int
    ): Plan {
        require(marginPercent in 0..100)
        val titles = jobs.associate { it.id to it.title }
        val rows = jobs.flatMap { job -> resources[job.id].orEmpty().filter { it.status in active && it.name.isNotBlank() } }

        val tools = rows.filter { it.kind == ResourceKind.TOOL }
            .groupBy { key(it.name, "") }
            .map { (_, list) ->
                ToolNeed(list.first().name.trim(), list.map { titles[it.jobsiteId] ?: it.jobsiteTitle }.distinct())
            }
            .sortedWith(compareByDescending<ToolNeed> { it.conflict }.thenBy { it.name.lowercase(Locale.ITALIAN) })

        val materials = rows.filter { it.kind == ResourceKind.MATERIAL && it.quantity > 0.0 }
            .groupBy { key(it.name, it.unit) }
            .map { (_, list) ->
                val first = list.first()
                val base = list.sumOf { it.quantity }
                val needed = round2(base * (100 + marginPercent) / 100.0)
                val have = stock(first.name.trim(), first.unit.trim())
                MaterialNeed(
                    name = first.name.trim(),
                    unit = first.unit.trim(),
                    needed = needed,
                    inStock = have,
                    toBuy = round2((needed - (have ?: 0.0)).coerceAtLeast(0.0)),
                    perJobsite = list.groupBy { titles[it.jobsiteId] ?: it.jobsiteTitle }
                        .map { (title, part) -> title to round2(part.sumOf { it.quantity }) }
                )
            }
            .sortedBy { it.name.lowercase(Locale.ITALIAN) }

        return Plan(tools, materials.filter { it.toBuy == 0.0 }, materials.filter { it.toBuy > 0.0 })
    }

    /** Testo pronto da mandare al fornitore o da tenere in tasca. */
    fun shoppingText(plan: Plan, dayLabel: String): String = buildString {
        append("Da comprare · ").append(dayLabel).append('\n')
        if (plan.toBuy.isEmpty()) append("Niente: il magazzino basta.\n")
        plan.toBuy.forEach { append("• ").append(it.name).append(": ").append(number(it.toBuy)).append(' ').append(it.unit).append('\n') }
    }.trimEnd()

    fun number(value: Double): String =
        java.math.BigDecimal.valueOf(value).setScale(2, java.math.RoundingMode.HALF_UP)
            .stripTrailingZeros().toPlainString().replace('.', ',')

    private fun round2(value: Double) = Math.round(value * 100.0) / 100.0
}
