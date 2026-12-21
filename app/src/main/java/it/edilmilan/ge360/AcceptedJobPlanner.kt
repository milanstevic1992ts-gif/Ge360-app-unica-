package it.edilmilan.ge360

import it.edilmilan.ge360.attrezzi.MaterialCalculationEngine
import java.time.DayOfWeek
import java.time.LocalDate
import java.util.Locale
import kotlin.math.ceil

/**
 * Passo 1b — dal preventivo accettato al piano del cantiere. Regole pure, senza
 * archivi: la schermata legge, questo decide fasi, durata e materiali.
 *
 * I consumi dei materiali NON sono scritti qui: vengono dal calcolatore
 * materiali esistente ([MaterialCalculationEngine]), con i suoi valori di
 * partenza. Cambiando quelli cambia anche questo piano.
 */
internal object AcceptedJobPlanner {
    /** Una voce del preventivo ridotta a quello che serve al piano. */
    data class Item(val phase: String, val text: String, val quantity: Double, val unit: String,
                    /** Giorni minimi della fase quando la voce e' a corpo e non ha m². */
                    val minDays: Int = 0,
                    /** Le piastrelle le compra il cliente: si controlla che siano arrivate, non si comprano. */
                    val clientTiles: Boolean = false)

    data class Phase(val name: String, val days: Int, val detail: String)
    data class Material(val name: String, val quantity: Double, val unit: String, val from: String,
                        val phase: String = "", val client: Boolean = false)
    data class Plan(val phases: List<Phase>, val workingDays: Int, val end: LocalDate, val materials: List<Material>)

    /** Ordine in cui le fasi si fanno in cantiere. */
    private val ORDER = listOf("Allestimento", "Demolizione", "Smaltimento", "Impianti", "Ripristini", "Cartongesso",
        "Impermeabilizzazione", "Posa", "Lavorazioni", "Finiture", "Pulizia")
    private val NO_MATERIALS = setOf("Allestimento", "Demolizione", "Smaltimento", "Pulizia")

    /** Posizione di una fase nell'ordine di cantiere; quelle sconosciute stanno prima delle finiture. */
    fun rank(phase: String): Int = ORDER.indexOf(phase).let { if (it < 0) ORDER.indexOf("Lavorazioni") else it }

    fun isArea(unit: String): Boolean = unit.trim().lowercase(Locale.ITALY)
        .replace(" ", "").let { it == "m²" || it == "mq" || it == "m2" || it == "metriquadri" || it == "metroquadro" }

    /** Giorni stimati di una fase: dichiaratamente una stima, si corregge in Piano lavorazioni. */
    fun phaseDays(phase: String, areaM2: Double): Int = when (phase) {
        "Smaltimento" -> 0 // si fa insieme alla demolizione
        "Allestimento", "Pulizia" -> 0 // primo e ultimo giorno, insieme al resto
        "Demolizione" -> maxOf(1, ceil(areaM2 / 30.0).toInt())
        "Impianti" -> 2
        "Cartongesso" -> maxOf(1, ceil(areaM2 / 20.0).toInt())
        "Posa" -> maxOf(1, ceil(areaM2 / 12.0).toInt())
        "Finiture" -> maxOf(1, ceil(areaM2 / 40.0).toInt())
        else -> 1
    }

    /** [start] conta come primo giorno; sabato e domenica non si lavora. */
    fun endDate(start: LocalDate, workingDays: Int): LocalDate {
        var day = start
        while (day.dayOfWeek == DayOfWeek.SATURDAY || day.dayOfWeek == DayOfWeek.SUNDAY) day = day.plusDays(1)
        var left = maxOf(1, workingDays) - 1
        while (left > 0) {
            day = day.plusDays(1)
            if (day.dayOfWeek != DayOfWeek.SATURDAY && day.dayOfWeek != DayOfWeek.SUNDAY) left--
        }
        return day
    }

    /**
     * Passo 3: le date di ogni fase, una dopo l'altra a partire da [start].
     * Una fase da 0 giorni (lo smaltimento) cade nell'ultimo giorno della fase prima.
     * Sono le date che finiscono sulla checklist: si correggono in Piano lavorazioni.
     */
    fun windows(plan: Plan, start: LocalDate): Map<String, Pair<LocalDate, LocalDate>> {
        val out = linkedMapOf<String, Pair<LocalDate, LocalDate>>()
        var cursor = endDate(start, 1)
        var lastEnd: LocalDate? = null
        for (phase in plan.phases) {
            if (phase.days <= 0) {
                val day = lastEnd ?: cursor
                out[phase.name] = day to day
                continue
            }
            val end = endDate(cursor, phase.days)
            out[phase.name] = cursor to end
            lastEnd = end
            cursor = endDate(end.plusDays(1), 1)
        }
        return out
    }

    /** Prossimo lunedi' (o oggi se e' lunedi'), dopo [from]. */
    fun nextMonday(from: LocalDate): LocalDate {
        var day = from.plusDays(1)
        while (day.dayOfWeek != DayOfWeek.MONDAY) day = day.plusDays(1)
        return day
    }

    /** Lavoro del calcolatore materiali che corrisponde a una voce a m², o null. */
    fun materialSpec(item: Item): String? {
        if (!isArea(item.unit) || item.quantity <= 0.0 || item.phase in NO_MATERIALS) return null
        val t = item.text.lowercase(Locale.ITALY)
        fun has(vararg words: String) = words.any { t.contains(it) }
        return when {
            // Lo stucco e' gia' nel conto della posa; battiscopa e preparazioni non usano piastrelle.
            has("fugatur", "battiscop", "raschiat", "aggrappant") -> null
            has("autolivell") -> "AUTOLIVELLANTE"
            has("masset") -> "MASSETTO"
            has("controsoff", "cartong", "veletta") -> "CONTROSOFFITTO"
            has("piastrell", "rivestiment", "gres", "posa pav", "mattonell") -> "PIASTRELLE"
            has("rasatur") -> "RASATURA"
            has("intonac") -> "INTONACO"
            has("pittur", "tintegg", "imbianc") -> "PITTURAZIONE"
            else -> null
        }
    }

    fun plan(items: List<Item>, start: LocalDate): Plan {
        val byPhase = items.groupBy { it.phase.ifBlank { "Lavorazioni" } }
        val phases = byPhase.entries
            .sortedBy { (name, _) -> rank(name) }
            .map { (name, rows) ->
                val area = rows.filter { isArea(it.unit) }.sumOf { it.quantity }
                val detail = listOf(
                    if (area > 0) fmt(area) + " m²" else "",
                    rows.size.let { if (it == 1) "1 voce" else "$it voci" }
                ).filter { it.isNotBlank() }.joinToString(" · ")
                Phase(name, maxOf(phaseDays(name, area), rows.maxOf { it.minDays }), detail)
            }
        val total = maxOf(1, phases.sumOf { it.days })
        // Same calculator, same defaults as the Calcolo materiali screen: only the area changes.
        val materials = items.mapNotNull { item -> materialSpec(item)?.let { it to item } }
            .groupBy({ it.first to it.second.phase }, { it.second })
            .flatMap { (key, rows) ->
                val (specId, phase) = key
                val areas = rows.map { it.quantity }
                val spec = MaterialCalculationEngine.spec(specId)
                val values = spec.inputs.associate { it.key to it.defaultValue } + ("area" to areas.sum())
                spec.calculate(values).filter { it.purchase && it.quantity > 0.0 }
                    .map { Material(it.name, it.quantity, it.unit, spec.title + " · " + fmt(areas.sum()) + " m²",
                        phase, client = it.name == "Piastrelle" && rows.all { row -> row.clientTiles }) }
            }
        return Plan(phases, total, endDate(start, total), materials)
    }

    fun fmt(value: Double): String =
        if (value % 1.0 == 0.0) value.toLong().toString() else String.format(Locale.ITALY, "%.1f", value)
}
