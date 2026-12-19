package it.edilmilan.ge360.giornata

import java.time.LocalDate

internal enum class CollaboratorFilter(val label: String) { ALL("Tutti"), INTERNAL("Interni"), EXTERNAL("Esterni"), INACTIVE("Non attivi") }

/** DUE: nothing recorded. LEDGER_DUE: earned in Compensi but not fully paid. */
internal enum class WeekPayState { PAID, DUE, LEDGER_DUE }

/** Read-only rules of the collaborators screen; archives remain the owners of every amount. */
internal object CollaboratorPolicy {
    /** Amount used before weekly pay could be configured for each person. */
    private const val SLOBODAN_WEEKLY_CENTS = 55_000L

    fun matches(filter: CollaboratorFilter, person: PersonnelRecord, query: String): Boolean {
        val external = ExternalCollaboratorLedger.isExternal(person)
        val visible = when (filter) {
            CollaboratorFilter.ALL -> person.active
            CollaboratorFilter.INTERNAL -> person.active && !external
            CollaboratorFilter.EXTERNAL -> person.active && external
            CollaboratorFilter.INACTIVE -> !person.active
        }
        return visible && listOf(person.name, person.role, person.phone).any { it.contains(query.trim(), true) }
    }

    /** Null when the person is not paid by the week. */
    fun weeklyCents(person: PersonnelRecord, profile: PersonnelPayDefault?): Long? = when {
        !person.active -> null
        profile != null -> profile.rateCents.takeIf { profile.type == PersonnelPayType.WEEKLY }
        ExternalCollaboratorLedger.isExternal(person) -> null
        person.name.trim().equals(SlobodanWeeklyPay.PERSON_NAME, true) -> SLOBODAN_WEEKLY_CENTS
        else -> null
    }

    fun weekState(personId: String, monday: LocalDate, paidInExpenses: Boolean,
                  agreements: List<CompensationAgreementV1>, accruals: List<CompensationAccrualV1>,
                  remaining: (CompensationAccrualV1) -> Long): WeekPayState {
        if (!PersonnelPayRules.weeklyExists(personId, monday, agreements, accruals))
            return if (paidInExpenses) WeekPayState.PAID else WeekPayState.DUE
        val ids = agreements.filter { it.collaboratorGe360Id == personId && it.mode == CompensationMode.WEEKLY }
            .map { it.ge360Id }.toSet()
        val rows = accruals.filter { it.agreementGe360Id in ids && it.periodStart == CompensationLedgerRulesV1.isoWeekStart(monday) &&
            it.status != CompensationAccrualStatus.VOIDED }
        val settled = rows.all { it.status == CompensationAccrualStatus.CONFIRMED && remaining(it) == 0L }
        return if (settled) WeekPayState.PAID else WeekPayState.LEDGER_DUE
    }

    /** Weeks before the first recorded payment were never managed here: they are not missing. */
    fun knownWeeks(monday: LocalDate, count: Int, recorded: Collection<LocalDate>): List<LocalDate> {
        val first = recorded.minOrNull() ?: return listOf(monday)
        return (0 until count).map { monday.minusWeeks(it.toLong()) }.filter { it == monday || !it.isBefore(first) }
    }

    fun category(person: PersonnelRecord): String =
        if (ExternalCollaboratorLedger.isExternal(person)) ExternalCollaboratorLedger.CATEGORY else SlobodanWeeklyPay.CATEGORY

    /** Names are unique in the archive: saving a homonym would replace the existing person. */
    fun nameTaken(name: String, ownId: String, people: List<PersonnelRecord>): Boolean =
        people.any { it.ge360Id != ownId && it.name.trim().equals(name.trim(), true) }

    fun hours(minutes: Long): String = if (minutes % 60 == 0L) "${minutes / 60}h" else "${minutes / 60}h ${minutes % 60}m"
}

/** One reading of weekly pay shared by the screen and the Saturday reminder. */
internal object WeeklyPayReader {
    data class Week(val person: PersonnelRecord, val monday: LocalDate, val cents: Long, val state: WeekPayState)

    fun week(person: PersonnelRecord, monday: LocalDate, finance: it.edilmilan.ge360.spese.FinanceStore,
             ledger: CompensationStore, agreements: List<CompensationAgreementV1>,
             accruals: List<CompensationAccrualV1>): Week? {
        val cents = CollaboratorPolicy.weeklyCents(person, PersonnelPayRules.current(agreements, person.ge360Id)) ?: return null
        val state = CollaboratorPolicy.weekState(person.ge360Id, monday,
            SlobodanWeeklyPay.isPaid(finance, person, monday), agreements, accruals) { ledger.balance(it).remainingCents }
        return Week(person, monday, cents, state)
    }

    fun unpaidMonths(people: List<PersonnelRecord>, agreements: List<CompensationAgreementV1>,
                     expenses: List<it.edilmilan.ge360.spese.FinanceRecord>, today: LocalDate): List<Pair<PersonnelRecord, MonthlyPay.Month>> =
        people.flatMap { person ->
            MonthlyPay.open(person, PersonnelPayRules.current(agreements, person.ge360Id),
                PersonnelPayRules.since(agreements, person.ge360Id, PersonnelPayType.MONTHLY), expenses, today)
                .filter { month -> month.state == MonthPayState.DUE }.map { month -> person to month }
        }

    fun unpaid(people: List<PersonnelRecord>, monday: LocalDate, finance: it.edilmilan.ge360.spese.FinanceStore,
               ledger: CompensationStore): List<Week> {
        val agreements = ledger.agreements()
        val accruals = ledger.accruals()
        return people.mapNotNull { week(it, monday, finance, ledger, agreements, accruals) }
            .filter { it.state != WeekPayState.PAID }
    }
}
