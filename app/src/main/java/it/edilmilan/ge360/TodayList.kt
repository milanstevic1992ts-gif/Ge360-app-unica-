package it.edilmilan.ge360

import it.edilmilan.ge360.core.common.economy.ExpenseInbox
import it.edilmilan.ge360.giornata.PayReminders
import java.text.NumberFormat
import java.util.Locale

/**
 * Pure rules of the "Da fare oggi" list on the Oggi screen.
 *
 * No Android, no archive: the screen reads, this decides what to show and in
 * which words. Payments and documents come before agenda items because a
 * forgotten payment costs more than a forgotten note.
 */
internal object TodayList {
    enum class Kind { PAY, DOCUMENTS, GREETINGS }

    data class Row(val kind: Kind, val title: String, val detail: String, val value: String, val urgent: Boolean)

    fun moneyRows(pays: List<PayReminders.Due>, inbox: ExpenseInbox.Summary?): List<Row> = buildList {
        // Overdue first, then by amount: the biggest forgotten payment on top.
        pays.sortedWith(compareByDescending<PayReminders.Due> { it.overdue }.thenByDescending { it.cents })
            .forEach { due ->
                add(Row(Kind.PAY, "Pagare ${due.personName}",
                    due.period + if (due.overdue) " · in ritardo" else " · da registrare",
                    euro(due.cents), due.overdue))
            }
        if (inbox != null) {
            if (inbox.toPay > 0) add(Row(Kind.DOCUMENTS,
                plural(inbox.toPay, "fattura da pagare", "fatture da pagare"),
                if (inbox.nextDue.isBlank()) "Fornitori" else "Prima scadenza " + inbox.nextDue,
                euro(inbox.toPayCents), false))
            if (inbox.toSquare > 0) add(Row(Kind.DOCUMENTS,
                plural(inbox.toSquare, "fattura da quadrare", "fatture da quadrare"),
                "Controllo con i DDT, nessuna spesa doppia", "", false))
            if (inbox.toComplete > 0) add(Row(Kind.DOCUMENTS,
                plural(inbox.toComplete, "documento da completare", "documenti da completare"),
                "Importo o dati mancanti", "", false))
        }
    }

    /**
     * Passo 6: "Auguri: 9 da inviare" quando oggi c'e' qualcuno da salutare e, il
     * lunedi', l'anteprima della settimana. Niente righe quando non c'e' niente.
     */
    fun greetingRows(pending: Int, labels: List<String>, weekPreview: String): List<Row> = buildList {
        if (pending > 0) add(Row(Kind.GREETINGS, "Auguri: $pending da inviare",
            labels.joinToString(", ").ifBlank { "Messaggi pronti" } + " · un tocco ciascuno su WhatsApp", "", false))
        if (weekPreview.isNotBlank()) add(Row(Kind.GREETINGS, weekPreview,
            "Anteprima del lunedì · nessun invio automatico", "", false))
    }

    /** Header of the list: says how much is waiting, not just "Piano del giorno". */
    fun title(agendaTitle: String, moneyCount: Int): String = when (moneyCount) {
        0 -> agendaTitle
        1 -> "1 pagamento o documento · $agendaTitle"
        else -> "$moneyCount pagamenti o documenti · $agendaTitle"
    }

    fun euro(cents: Long): String {
        val format = NumberFormat.getNumberInstance(Locale.ITALY).apply {
            val whole = cents % 100 == 0L
            minimumFractionDigits = if (whole) 0 else 2
            maximumFractionDigits = if (whole) 0 else 2
        }
        return format.format(cents / 100.0) + " €"
    }

    private fun plural(count: Int, one: String, many: String) = if (count == 1) "1 $one" else "$count $many"
}
