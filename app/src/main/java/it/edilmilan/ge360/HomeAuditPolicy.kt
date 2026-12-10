package it.edilmilan.ge360

import it.edilmilan.ge360.agenda.AgendaEntry

/** Private titles remain in Agenda; the general dashboard only shows their existence. */
internal object HomeAuditPolicy {
    fun priorityTitle(title: String, scope: String?): String =
        if (scope == AgendaEntry.PRIVATE) "Impegno privato" else title
}
