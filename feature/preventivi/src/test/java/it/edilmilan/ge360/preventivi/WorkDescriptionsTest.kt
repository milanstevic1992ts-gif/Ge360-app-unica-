package it.edilmilan.ge360.preventivi

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class WorkDescriptionsTest {
    @Test fun everyCatalogAndListWorkHasShortAndLongText() {
        StandardWorkCatalog.entries.forEach {
            val short = WorkDescriptions.short(it.code, it.title)
            assertTrue(it.code, short.isNotBlank() && short.length <= 60)
            assertTrue(it.code, WorkDescriptions.long(it.code, it.title).length > short.length * 2)
        }
        listOf("RAS-RETE-001", "PIT-LAV-001", "PIT-BIA-001", "PAV-SPC-001", "PAV-PIA-001", "PAV-AUT-001", "IMP-NAN-001",
            "BAT-001", "CAR-CON-001", "CAR-MUR-001", "TRAC-500", "TRAC-900", "TRAC-1500").forEach {
            assertTrue(it, WorkDescriptions.short(it).length in 1..60)
            assertTrue(it, WorkDescriptions.long(it).length > 150)
        }
    }

    @Test fun handWrittenWorksGetTextFromTheirName() {
        assertTrue(WorkDescriptions.long("", "Rifacimento massetto cucina").contains("massetto"))
        assertTrue(WorkDescriptions.long("", "Smaltimento ruderi").contains("FIR"))
        assertEquals("", WorkDescriptions.long("", "Lavoro strano"))
    }

    @Test fun writtenTextIsKept() {
        assertEquals("Mio testo", WorkDescriptions.forItem("PAV-PIA-001", "Posa piastrelle", "Mio testo"))
        assertTrue(WorkDescriptions.forItem("PAV-PIA-001", "Posa piastrelle", " ").startsWith("Controllo di planarità"))
    }
}
