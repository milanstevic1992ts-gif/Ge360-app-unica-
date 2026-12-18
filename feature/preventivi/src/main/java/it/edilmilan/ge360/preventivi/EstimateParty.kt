package it.edilmilan.ge360.preventivi

import it.edilmilan.ge360.clienti.ClientRecord
import java.util.Locale

/**
 * Cliente e luogo dei lavori del preventivo. Tutti i campi sono facoltativi:
 * si mostra solo quello che è stato scritto, senza inventare nulla.
 */
internal object EstimateParty {
    fun fullName(first: String, last: String): String =
        listOf(first.trim(), last.trim()).filter { it.isNotEmpty() }.joinToString(" ")

    /** "3" → "Piano 3"; "3° piano, int. 5" o "int. 2" restano come scritti. */
    fun floorLabel(floor: String): String {
        val text = floor.trim()
        if (text.isEmpty()) return ""
        val lower = text.lowercase(Locale.ITALY)
        val alreadyLabelled = lower.contains("piano") || lower.startsWith("int") || lower.contains("interno")
        return if (alreadyLabelled) text else "Piano $text"
    }

    fun workPlace(r: EstimateRecord): String =
        listOf(r.workAddress.trim(), floorLabel(r.workFloor)).filter { it.isNotEmpty() }.joinToString(", ")

    /**
     * Il nome scritto in Nome/Cognome diventa il nome mostrato in archivio,
     * dashboard e PDF. Con [clearWhenEmpty] un preventivo senza nome e senza
     * cliente in rubrica resta senza nome, invece di tenerne uno vecchio.
     */
    fun syncClientName(r: EstimateRecord, clearWhenEmpty: Boolean) {
        val typed = fullName(r.clientFirstName, r.clientLastName)
        when {
            typed.isNotEmpty() -> r.clientName = typed
            clearWhenEmpty && r.clientId == 0L && r.clientGe360Id.isBlank() -> r.clientName = ""
        }
    }

    /**
     * Nome e cognome da mostrare all'apertura. I preventivi creati prima della
     * v9 hanno solo il nome intero: si divide solo se coincide con la rubrica,
     * altrimenti resta tutto in Nome e il nome mostrato non cambia.
     */
    fun initialNames(r: EstimateRecord, linked: ClientRecord?): Pair<String, String> {
        if (r.clientFirstName.isNotBlank() || r.clientLastName.isNotBlank()) {
            return r.clientFirstName to r.clientLastName
        }
        if (linked != null && fullName(linked.firstName, linked.lastName) == r.clientName.trim()) {
            return linked.firstName.trim() to linked.lastName.trim()
        }
        return r.clientName.trim() to ""
    }
}
