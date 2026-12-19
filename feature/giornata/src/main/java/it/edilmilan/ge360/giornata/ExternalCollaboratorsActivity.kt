package it.edilmilan.ge360.giornata

import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.spese.FinanceRecord
import it.edilmilan.ge360.spese.FinanceScope
import it.edilmilan.ge360.spese.FinanceStore
import it.edilmilan.ge360.spese.FinanceType
import java.time.LocalDate
import java.util.UUID

/** Same screen as [CollaboratorsActivity], opened on the external collaborators. */
class ExternalCollaboratorsActivity : CollaboratorsActivity() {
    override val initialFilter: CollaboratorFilter get() = CollaboratorFilter.EXTERNAL
}

object ExternalCollaboratorLedger {
    const val CATEGORY = "Collaboratori esterni"
    private const val ROLE_PREFIX = "Esterno · "
    private const val PAYMENT_PREFIX = "external-collab-pay:"
    private const val NOTE_NAME_PREFIX = "[Esterno:"

    fun isExternal(person: PersonnelRecord): Boolean = person.role.startsWith(ROLE_PREFIX, ignoreCase = true)

    fun roleFor(trade: String): String = ROLE_PREFIX + trade.trim().ifBlank { "Collaboratore" }

    fun trade(person: PersonnelRecord): String = person.role
        .removePrefix(ROLE_PREFIX)
        .trim()
        .ifBlank { "Collaboratore esterno" }

    fun savePayment(
        financeStore: FinanceStore,
        person: PersonnelRecord,
        amount: Double,
        job: JobsiteRecord?,
        note: String,
        date: LocalDate,
        existing: FinanceRecord? = null,
        keepJobsite: Boolean = false,
        duplicateReason: String? = null
    ): FinanceRecord {
        require(person.ge360Id.isNotBlank()) { "Collaboratore senza UUID GE360" }
        require(amount > 0.0) { "Importo non valido" }
        require(existing == null || ownedBy(existing, person)) { "Pagamento di un'altra persona" }
        val record = (existing ?: FinanceRecord(
            ge360Id = "$PAYMENT_PREFIX${person.ge360Id}:${UUID.randomUUID()}",
            type = FinanceType.EXPENSE,
            category = CATEGORY,
            scope = FinanceScope.BUSINESS
        )).copy(
            amount = amount,
            note = heading(person) + if (note.isNotBlank()) " · ${note.trim()}" else "",
            date = date.toString(),
            jobsiteId = if (keepJobsite) existing?.jobsiteId.orEmpty() else job?.ge360Id.orEmpty(),
            jobsiteCode = if (keepJobsite) existing?.jobsiteCode.orEmpty() else job?.code.orEmpty(),
            jobsiteTitle = if (keepJobsite) existing?.jobsiteTitle.orEmpty() else job?.displayTitle().orEmpty()
        )
        financeStore.save(record, duplicateReason)
        return record
    }

    private fun heading(person: PersonnelRecord) = "$NOTE_NAME_PREFIX${person.name}] ${trade(person)}"

    /** Only what the person typed, without the generated heading. */
    fun userNote(record: FinanceRecord, person: PersonnelRecord): String {
        val text = record.note.substringAfter(']', record.note).trim()
        if (text.startsWith(trade(person) + " · ")) return text.removePrefix(trade(person) + " · ").trim()
        // The trade may have been changed after the payment: its separator still marks the note.
        return if (text == trade(person) || !text.contains(" · ")) "" else text.substringAfter(" · ").trim()
    }

    fun ownedBy(record: FinanceRecord, person: PersonnelRecord): Boolean =
        person.ge360Id.isNotBlank() && record.type == FinanceType.EXPENSE &&
            record.ge360Id.startsWith("$PAYMENT_PREFIX${person.ge360Id}:")
}
