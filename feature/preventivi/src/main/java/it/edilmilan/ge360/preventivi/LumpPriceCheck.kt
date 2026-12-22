package it.edilmilan.ge360.preventivi

import java.util.Locale
import kotlin.math.abs
import kotlin.math.sqrt

/**
 * Controllo del prezzo a corpo, solo per Milan: quanto verrebbero gli stessi lavori
 * con il listino. Non cambia il prezzo e non finisce mai nel preventivo.
 *
 * Misure: quelle del rilievo, se ci sono; altrimenti i m² della stanza scritti a mano,
 * da cui le pareti si stimano (stanza quadrata alta 2,70). I lavori senza prezzo di
 * listino o senza misura si nominano: un confronto a meta' non deve sembrare completo.
 * Regole pure, con test ([LumpPriceCheckTest]).
 */
object LumpPriceCheck {
    const val NOTE = "Lo vedi solo tu: non va nel preventivo."
    const val HEIGHT = 2.70
    private const val MANUAL = "manuale"

    /** Stesso lavoro, due codici: il capitolato non ha prezzi, il listino si'. Solo dove la scelta e' certa. */
    private val listTwin = mapOf("CAP-07" to "RAS-RETE-001", "CAP-09" to "PIT-BIA-001", "CAP-13" to "PAV-SPC-001",
        "CAP-14" to "PAV-PIA-001", "CAP-18" to "BAT-001", "CAP-20" to "IMP-NAN-001", "CAP-34" to "CAR-CON-001")

    enum class Tone { LOW, OK, PARTIAL, EMPTY }
    data class Result(val listTotal: Double, val missing: List<String>, val tone: Tone, val title: String,
                      val detail: String, val value: String) {
        /** Sotto la riga, per intero: la riga si ferma a due linee e taglierebbe i nomi. */
        val note: String get() = (if (missing.isEmpty() || tone == Tone.EMPTY) "" else "Non contati, senza prezzo o misura: " +
            missing.joinToString(", ") + ".\n") + NOTE
    }

    /** Superfici stimate dai soli m² di pavimento. */
    fun surfacesFromFloor(floor: Double): List<SurveySurfaceRef> {
        if (!floor.isFinite() || floor <= 0.0) return emptyList()
        val perimeter = 4 * sqrt(floor)
        fun ref(surface: String, quantity: Double) = SurveySurfaceRef(MANUAL, MANUAL, "", surface,
            quantity = SurveyEstimateContract.round2(quantity), unit = SurveyEstimateContract.unitOf(surface))
        return listOf(ref(SurveyEstimateContract.SURFACE_FLOOR, floor), ref(SurveyEstimateContract.SURFACE_CEILING, floor),
            ref(SurveyEstimateContract.SURFACE_WALLS, perimeter * HEIGHT), ref(SurveyEstimateContract.SURFACE_SKIRTING, perimeter))
    }

    /** Con la stima a mano, un lavoro che si puo' fare a pavimento o a parete si conta solo a pavimento. */
    private fun quantity(work: RoomLump.Work, unit: String, refs: List<SurveySurfaceRef>, estimated: Boolean): Double {
        val allowed = SurfaceWorkRules.allowed(work.code, work.title)
        val floorOnly = estimated && unit == SurveyEstimateContract.UNIT_AREA &&
            (allowed == null || SurfaceWorkRules.Kind.FLOOR in allowed)
        return SurfaceWorkRules.refsFor(work.code, work.title, refs) { it.surface }
            .filter { it.unit == unit && (!floorOnly || it.surface == SurveyEstimateContract.SURFACE_FLOOR) }
            .sumOf { it.quantity }
    }

    fun check(spec: RoomLump.Spec, prices: List<PriceEntry>, surveyed: List<SurveySurfaceRef>, price: Double?): Result {
        val estimated = surveyed.isEmpty()
        val refs = if (estimated) surfacesFromFloor(spec.roomArea) else surveyed
        val byCode = prices.filter { it.active }.associateBy { it.code }
        fun priced(code: String) = byCode[code]?.takeIf { p -> p.suggestedPrice?.let { it.isFinite() && it > 0.0 } == true }
        val counted = mutableSetOf<String>()
        val missing = mutableListOf<String>()
        var total = 0.0
        for (work in RoomLump.voices(spec)) {
            val entry = priced(work.code) ?: listTwin[work.code]?.let(::priced)
            if (entry == null) { missing += work.title; continue }
            // Pitturazione dal capitolato e dal listino insieme: lo stesso lavoro si conta una volta.
            if (!counted.add(entry.code)) continue
            val quantity = if (entry.priceMode == "body" || entry.unit in listOf("corpo", "forfait")) 1.0
                else quantity(work, entry.unit, refs, estimated)
            if (quantity <= 0.0) missing += work.title
            else total += SurveyEstimateContract.round2(quantity * entry.suggestedPrice!!)
        }
        total = SurveyEstimateContract.round2(total)
        val source = when {
            refs.isEmpty() -> ""
            estimated -> SimpleEstimatePricing.quantity(spec.roomArea) + " m² · pareti stimate"
            else -> "misure del rilievo"
        }
        if (total <= 0.0) return Result(0.0, missing, Tone.EMPTY, "Confronto con il listino",
            if (refs.isEmpty()) "Scrivi i m² della stanza per vedere il confronto" else "Nessuno di questi lavori ha un prezzo nel listino", "")
        val base = if (missing.isEmpty()) "Listino ${euro(total)}" else "Contati ${euro(total)}"
        val detail = listOf(base, source).filter { it.isNotEmpty() }.joinToString(" · ")
        if (price == null || price <= 0.0) return Result(total, missing, Tone.PARTIAL,
            if (missing.isEmpty()) "Con il tuo listino" else "Listino parziale", detail, euro(total))
        val gap = SurveyEstimateContract.round2(price - total)
        val value = (if (gap < 0) "− " else "+ ") + euro(abs(gap))
        return when {
            // Sotto gia' senza contare tutto: e' basso di sicuro.
            gap < 0 -> Result(total, missing, Tone.LOW, "Sotto il tuo listino", detail, value)
            missing.isNotEmpty() -> Result(total, missing, Tone.PARTIAL, "Listino parziale", detail, value)
            else -> Result(total, missing, Tone.OK, if (gap == 0.0) "Uguale al tuo listino" else "Sopra il tuo listino", detail, value)
        }
    }

    private fun euro(v: Double): String = String.format(Locale.ITALY, "€ %,.0f", v)
}
