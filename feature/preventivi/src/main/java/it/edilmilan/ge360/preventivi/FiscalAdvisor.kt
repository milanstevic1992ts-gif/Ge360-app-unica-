package it.edilmilan.ge360.preventivi

import java.time.LocalDate
import java.time.YearMonth

/**
 * Il ragionamento "da commercialista" dell'app. Ogni decisione porta con se' i motivi
 * e, nei casi dubbi, chiede una verifica invece di indovinare. Non sostituisce il
 * commercialista: prepara e controlla, la scelta finale resta umana.
 */
enum class ClientKind { PRIVATE, VAT_NUMBER }
enum class BuildingUse { RESIDENTIAL, NON_RESIDENTIAL, UNKNOWN }
enum class WorkKind { MAINTENANCE, DEMOLITION, CLEANING, COMPLETION, INSTALLATION, NEW_CONSTRUCTION, OTHER }
enum class VatPeriod { MONTHLY, QUARTERLY }

data class FiscalProfile(
    /** Ultimo giorno in regime forfettario; dal giorno dopo vale il regime ordinario. */
    val flatRateUntil: LocalDate = LocalDate.of(2026, 12, 31),
    val vatPeriod: VatPeriod = VatPeriod.QUARTERLY
)

data class FiscalContext(
    val invoiceDate: LocalDate,
    val client: ClientKind,
    val clientIsConstructionCompany: Boolean = false,
    val subcontract: Boolean = false,
    val building: BuildingUse,
    val work: WorkKind,
    /** Sanitari, infissi, caldaie... forniti da te. Cemento e colle non lo sono. */
    val suppliesSignificantGoods: Boolean = false
)

data class VatDecision(
    val ratePercent: Int?,
    /** Codice "Natura" della fattura elettronica quando l'IVA non si applica. */
    val nature: String?,
    val invoiceNote: String,
    val reasons: List<String>,
    val needsCheck: Boolean
)

object FiscalAdvisor {
    const val NATURE_FLAT_RATE = "N2.2"
    const val NATURE_RC_SUBCONTRACT = "N6.3"
    const val NATURE_RC_BUILDING = "N6.7"

    private val aTerWorks = setOf(WorkKind.DEMOLITION, WorkKind.CLEANING, WorkKind.COMPLETION, WorkKind.INSTALLATION)
    private val recoveryWorks = setOf(WorkKind.MAINTENANCE, WorkKind.DEMOLITION, WorkKind.CLEANING,
        WorkKind.COMPLETION, WorkKind.INSTALLATION)

    fun vat(profile: FiscalProfile, c: FiscalContext): VatDecision {
        if (!c.invoiceDate.isAfter(profile.flatRateUntil)) return VatDecision(
            null, NATURE_FLAT_RATE,
            "Operazione senza applicazione dell'IVA, regime forfettario (art. 1, commi 54-89, L. 190/2014)",
            listOf("La fattura è del ${c.invoiceDate}: sei ancora in regime forfettario, l'IVA non si applica."),
            needsCheck = false
        )
        val reasons = mutableListOf("Dal ${profile.flatRateUntil.plusDays(1)} sei in regime ordinario: la fattura ha l'IVA o un motivo per non averla.")

        if (c.client == ClientKind.VAT_NUMBER && c.subcontract && c.clientIsConstructionCompany) {
            reasons += "Lavori in subappalto per un'impresa edile: l'IVA la versa il committente (inversione contabile)."
            return VatDecision(null, NATURE_RC_SUBCONTRACT,
                "Inversione contabile, art. 17, comma 6, lett. a), DPR 633/1972", reasons, needsCheck = false)
        }
        if (c.client == ClientKind.VAT_NUMBER && c.work in aTerWorks) {
            reasons += "Cliente con partita IVA e lavoro di ${label(c.work)} su edificio: inversione contabile anche senza subappalto."
            return VatDecision(null, NATURE_RC_BUILDING,
                "Inversione contabile, art. 17, comma 6, lett. a-ter), DPR 633/1972", reasons,
                needsCheck = c.work == WorkKind.INSTALLATION)
        }
        if (c.suppliesSignificantGoods) {
            reasons += "Fornisci beni significativi (sanitari, infissi, caldaie): l'aliquota si divide tra 10% e 22%. Calcolo da fare con il commercialista."
            return VatDecision(null, null, "", reasons, needsCheck = true)
        }
        return when (c.building) {
            BuildingUse.UNKNOWN -> {
                reasons += "Non so se l'immobile è un'abitazione: scegli prima di emettere."
                VatDecision(null, null, "", reasons, needsCheck = true)
            }
            BuildingUse.NON_RESIDENTIAL -> {
                reasons += "Immobile non abitativo (negozio, ufficio): aliquota ordinaria."
                VatDecision(22, null, "", reasons, needsCheck = false)
            }
            BuildingUse.RESIDENTIAL -> when (c.work) {
                in recoveryWorks -> {
                    reasons += "Manutenzione su abitazione: IVA ridotta al 10% (art. 7, comma 1, lett. b, L. 488/1999). Cemento, colle e materiali di consumo seguono la stessa aliquota."
                    VatDecision(10, null,
                        "Aliquota IVA 10% ai sensi dell'art. 7, comma 1, lett. b), L. 488/1999", reasons, needsCheck = false)
                }
                WorkKind.NEW_CONSTRUCTION -> {
                    reasons += "Nuova costruzione: l'aliquota dipende da prima casa e tipo di fabbricato. Verifica con il commercialista."
                    VatDecision(null, null, "", reasons, needsCheck = true)
                }
                else -> {
                    reasons += "Tipo di lavoro non riconosciuto: aliquota da verificare."
                    VatDecision(null, null, "", reasons, needsCheck = true)
                }
            }
        }
    }

    fun label(work: WorkKind): String = when (work) {
        WorkKind.MAINTENANCE -> "manutenzione"
        WorkKind.DEMOLITION -> "demolizione"
        WorkKind.CLEANING -> "pulizia"
        WorkKind.COMPLETION -> "completamento"
        WorkKind.INSTALLATION -> "installazione impianti"
        WorkKind.NEW_CONSTRUCTION -> "nuova costruzione"
        WorkKind.OTHER -> "altro"
    }
}

/** Una riga del registro IVA: vendite (IVA a debito) o acquisti (IVA a credito). */
data class VatEntry(val date: LocalDate, val vatCents: Long, val sale: Boolean, val deductible: Boolean = true)

data class VatSettlement(
    val label: String,
    val debitCents: Long,
    val creditCents: Long,
    val previousCreditCents: Long,
    val interestCents: Long,
    val toPayCents: Long,
    val creditCarriedCents: Long,
    val reasons: List<String>
)

object VatSettlementEngine {
    /** Liquidazione per periodo: debito - credito - credito precedente; il trimestrale aggiunge l'1%. */
    fun settle(profile: FiscalProfile, entries: List<VatEntry>, year: Int): List<VatSettlement> {
        val periods = when (profile.vatPeriod) {
            VatPeriod.MONTHLY -> (1..12).map { m -> "${monthName(m)} $year" to listOf(m) }
            VatPeriod.QUARTERLY -> (1..4).map { q -> "$q° trimestre $year" to listOf(q * 3 - 2, q * 3 - 1, q * 3) }
        }
        var carried = 0L
        return periods.map { (label, months) ->
            val inPeriod = entries.filter { it.date.year == year && it.date.monthValue in months &&
                it.date.isAfter(profile.flatRateUntil) }
            val debit = inPeriod.filter { it.sale }.sumOf { it.vatCents }
            val credit = inPeriod.filter { !it.sale && it.deductible }.sumOf { it.vatCents }
            val balance = debit - credit - carried
            val reasons = mutableListOf("IVA sulle vendite ${cents(debit)}, IVA detraibile sugli acquisti ${cents(credit)}.")
            if (carried > 0) reasons += "Credito dal periodo precedente: ${cents(carried)}."
            val previous = carried
            if (balance > 0) {
                val interest = if (profile.vatPeriod == VatPeriod.QUARTERLY) Math.round(balance * 0.01) else 0L
                if (interest > 0) reasons += "Liquidazione trimestrale: si aggiunge l'1% di interessi (${cents(interest)})."
                carried = 0
                VatSettlement(label, debit, credit, previous, interest, balance + interest, 0, reasons)
            } else {
                carried = -balance
                if (carried > 0) reasons += "Saldo a credito ${cents(carried)}: passa al periodo successivo."
                VatSettlement(label, debit, credit, previous, 0, 0, carried, reasons)
            }
        }
    }

    private fun cents(v: Long) = "€ %,.2f".format(java.util.Locale.ITALY, v / 100.0)
    private fun monthName(m: Int) = YearMonth.of(2000, m).month
        .getDisplayName(java.time.format.TextStyle.FULL, java.util.Locale.ITALIAN)
}
