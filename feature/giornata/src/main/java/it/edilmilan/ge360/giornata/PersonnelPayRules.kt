package it.edilmilan.ge360.giornata

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate
import java.util.UUID

internal enum class PersonnelPayType(val label: String, val mode: CompensationMode) {
    WEEKLY("Fisso settimanale", CompensationMode.WEEKLY),
    /** Paid from Collaboratori, month by month: it never creates accruals. The mode only keeps
     * the archive format unchanged, so backups stay readable by the previous versions. */
    MONTHLY("Fisso mensile", CompensationMode.PIECEWORK),
    SQUARE_METRE("Cottimo al m²", CompensationMode.PIECEWORK),
    BODY("A corpo", CompensationMode.PIECEWORK)
}

/** Reusable default versions are stored as unaccrued agreements in the existing backup
 * format. Each actual earned compensation gets its own immutable agreement snapshot. */
internal data class PersonnelPayDefault(val personId: String, val type: PersonnelPayType,
    val rateCents: Long, val revision: Long) {
    init { require(personId.isNotBlank() && rateCents > 0 && revision >= 0) }
    fun agreement() = CompensationAgreementV1(UUID.randomUUID().toString(), personId, type.mode,
        rateCents, "GE360_PAY_DEFAULT_V1|${type.name}|$revision")
}

internal object PersonnelPayRules {
    private const val PREFIX = "GE360_PAY_DEFAULT_V1|"
    fun isDefault(a: CompensationAgreementV1) = a.description.startsWith(PREFIX)
    fun current(agreements: List<CompensationAgreementV1>, personId: String): PersonnelPayDefault? =
        agreements.filter { it.collaboratorGe360Id == personId && isDefault(it) }
            .mapNotNull { a ->
                runCatching {
                    val parts = a.description.split('|')
                    require(parts.size == 3 && a.jobsiteGe360Id == null)
                    val type = PersonnelPayType.valueOf(parts[1])
                    require(type.mode == a.mode)
                    a.ge360Id to PersonnelPayDefault(personId, type, a.agreedAmountCents, parts[2].toLong())
                }.getOrNull()
            }.maxWithOrNull(compareBy<Pair<String, PersonnelPayDefault>> { it.second.revision }.thenBy { it.first })?.second

    /** Day from which the person is paid this way: earlier periods are not requested. */
    fun since(agreements: List<CompensationAgreementV1>, personId: String, type: PersonnelPayType): LocalDate? =
        agreements.filter { it.collaboratorGe360Id == personId && it.description.startsWith("$PREFIX${type.name}|") }
            .mapNotNull { it.description.substringAfterLast('|').toLongOrNull() }.minOrNull()
            ?.let { java.time.Instant.ofEpochMilli(it).atZone(java.time.ZoneId.of("Europe/Rome")).toLocalDate() }

    fun amount(type: PersonnelPayType, rateCents: Long, quantity: BigDecimal? = null): Long {
        require(rateCents > 0)
        if (type != PersonnelPayType.SQUARE_METRE) return rateCents
        require(quantity != null && quantity.signum() > 0 && quantity.scale() <= 3) { "Inserisci m² positivi (max 3 decimali)" }
        return BigDecimal.valueOf(rateCents).multiply(quantity).setScale(0, RoundingMode.HALF_UP)
            .longValueExact().also { require(it > 0) { "Importo maturato troppo piccolo" } }
    }

    /** Deterministic equal split; each cent assigned exactly once. Manual overrides are possible. */
    fun equalSplit(total: Long, sites: List<String>): List<Long> {
        require(total > 0 && sites.isNotEmpty() && sites.distinct().size == sites.size && sites.none { it.isBlank() })
        require(total >= sites.size.toLong()) { "Importo insufficiente per tutti i cantieri" }
        val count = sites.size.toLong()
        return sites.indices.map { total / count + if (it.toLong() < total % count) 1L else 0L }
    }

    fun weeklyExists(person: String, week: LocalDate, agreements: List<CompensationAgreementV1>,
                     accruals: List<CompensationAccrualV1>): Boolean {
        val ids = agreements.filter { it.collaboratorGe360Id == person && it.mode == CompensationMode.WEEKLY }
            .map { it.ge360Id }.toSet()
        val monday = CompensationLedgerRulesV1.isoWeekStart(week)
        return accruals.any { it.agreementGe360Id in ids && it.status != CompensationAccrualStatus.VOIDED &&
            it.periodStart == monday }
    }
}
