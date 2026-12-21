package it.edilmilan.ge360

import java.time.LocalDate
import java.time.temporal.ChronoUnit
import java.util.UUID
import kotlin.math.ceil
import kotlin.math.roundToInt

/**
 * Le tre rate del preventivo (40/40/20) diventano SAL del cantiere.
 * Una rata si puo' chiedere quando il valore dei lavori eseguiti raggiunge la
 * soglia scritta nel preventivo, non quando arriva una data. Regole pure, con
 * test ([PaymentRatesTest]); la parte che legge gli archivi e' [PaymentRatesSync].
 */
internal object PaymentRates {
    /** Una voce del preventivo o dell'avanzamento: valore, percentuale fatta, spuntata in checklist. */
    data class Work(val weight: Int, val percent: Int, val done: Boolean)
    data class Rate(val key: String, val title: String, val threshold: Int, val cents: Long, val due: LocalDate, val note: String)
    data class Open(val title: String, val planned: Boolean, val toRequest: Boolean, val due: LocalDate?, val changed: LocalDate)

    /** Soglie del preventivo: due rate al 40% e all'80% dei lavori, saldo alla consegna. */
    val THRESHOLDS = listOf(40, 80, 100)
    private const val MARK = "Rata automatica"
    private val mark = Regex("$MARK · si chiede al (\\d{1,3})% dei lavori")

    /** La soglia di una rata automatica, o null per i SAL scritti a mano. */
    fun threshold(note: String): Int? = mark.find(note)?.groupValues?.get(1)?.toIntOrNull()?.takeIf { it in 1..100 }

    fun build(estimateId: String, number: String, percents: List<Int>, cents: List<Long>, start: LocalDate, workingDays: Int,
              others: Boolean = false): List<Rate> {
        require(estimateId.isNotBlank() && percents.size == THRESHOLDS.size && cents.size == THRESHOLDS.size)
        if (cents.any { it <= 0 }) return emptyList()
        return THRESHOLDS.mapIndexed { i, threshold ->
            val name = if (i == THRESHOLDS.lastIndex) "Saldo" else "${i + 1}ª rata"
            Rate(
                // Stessa chiave a ogni tentativo: riprovare l'accettazione non crea rate doppie.
                UUID.nameUUIDFromBytes("GE360/RATA/$estimateId/$threshold".toByteArray()).toString(),
                "$name ${percents[i]}%" + if (others && number.isNotBlank()) " · $number" else "",
                threshold, cents[i],
                AcceptedJobPlanner.endDate(start, ceil(workingDays.coerceAtLeast(1) * threshold / 100.0).toInt()),
                "$MARK · si chiede al $threshold% dei lavori · importo + IVA" + if (number.isBlank()) "" else " · preventivo $number")
        }
    }

    /** Peso di ogni voce in millesimi del valore del preventivo. */
    fun weights(values: List<Double>): List<Int> {
        val total = values.filter { it.isFinite() && it > 0 }.sum()
        return values.map { if (total <= 0) 1 else (it.coerceAtLeast(0.0) / total * 1000).roundToInt().coerceIn(1, 1000) }
    }

    /** Avanzamento a valore: conta la percentuale segnata o la spunta in checklist, la piu' alta. */
    fun progress(works: List<Work>): Int? {
        val total = works.sumOf { it.weight.coerceAtLeast(0) }
        if (total <= 0) return null
        val done = works.sumOf { it.weight.coerceAtLeast(0) * (if (it.done) 100 else it.percent.coerceIn(0, 100)) }
        // Per difetto: il 40% si dichiara solo quando e' raggiunto davvero.
        return (done / total).coerceIn(0, 100)
    }

    /** Riga della notifica serale per una rata, o null se stasera non c'e' niente da dire. */
    fun evening(rate: Open, justReached: Boolean, today: LocalDate): String? = when {
        justReached -> "${rate.title}: puoi chiederla"
        rate.toRequest -> ChronoUnit.DAYS.between(rate.changed, today).let { days ->
            if (days > 0 && days % 3 == 0L) "${rate.title}: ancora da chiedere" else null
        }
        rate.planned && rate.due == today -> "${rate.title}: prevista oggi, aggiorna l'avanzamento"
        else -> null
    }
}
