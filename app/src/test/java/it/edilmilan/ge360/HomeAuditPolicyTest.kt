package it.edilmilan.ge360
import it.edilmilan.ge360.agenda.AgendaEntry
import org.junit.Assert.*
import org.junit.Test

class HomeAuditPolicyTest {
    @Test fun privateTitlesAreMaskedOnlyOnDashboard() {
        assertEquals("Impegno privato", HomeAuditPolicy.priorityTitle("Titolo riservato", AgendaEntry.PRIVATE))
        assertEquals("Consegna", HomeAuditPolicy.priorityTitle("Consegna", AgendaEntry.WORK))
        assertEquals("Scadenza", HomeAuditPolicy.priorityTitle("Scadenza", null))
    }
}
