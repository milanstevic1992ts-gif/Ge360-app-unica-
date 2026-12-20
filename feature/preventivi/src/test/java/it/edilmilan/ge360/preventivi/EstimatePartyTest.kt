package it.edilmilan.ge360.preventivi

import it.edilmilan.ge360.clienti.ClientRecord
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class EstimatePartyTest {
    @Test fun floorIsLabelledOnlyWhenNeeded() {
        assertEquals("", EstimateParty.floorLabel("  "))
        assertEquals("Piano 3", EstimateParty.floorLabel("3"))
        assertEquals("Piano terra", EstimateParty.floorLabel("terra"))
        assertEquals("3° piano, int. 5", EstimateParty.floorLabel("3° piano, int. 5"))
        assertEquals("int. 2", EstimateParty.floorLabel("int. 2"))
    }

    @Test fun workPlaceShowsOnlyWhatWasWritten() {
        assertEquals("", EstimateParty.workPlace(EstimateRecord()))
        assertEquals("Via Roma 12", EstimateParty.workPlace(EstimateRecord(workAddress = " Via Roma 12 ")))
        assertEquals("Piano 2", EstimateParty.workPlace(EstimateRecord(workFloor = "2")))
        assertEquals("Via Roma 12, Piano 2", EstimateParty.workPlace(EstimateRecord(workAddress = "Via Roma 12", workFloor = "2")))
    }

    @Test fun typedNameBecomesTheShownName() {
        val r = EstimateRecord(clientName = "Vecchio", clientFirstName = "Mario", clientLastName = "Rossi")
        EstimateParty.syncClientName(r, clearWhenEmpty = true)
        assertEquals("Mario Rossi", r.clientName)

        val onlySurname = EstimateRecord(clientLastName = "Bianchi")
        EstimateParty.syncClientName(onlySurname, clearWhenEmpty = true)
        assertEquals("Bianchi", onlySurname.clientName)
    }

    @Test fun emptyNameClearsOnlyWithoutAddressBookLink() {
        val free = EstimateRecord(clientName = "Mario Rossi")
        EstimateParty.syncClientName(free, clearWhenEmpty = true)
        assertEquals("", free.clientName)

        val linked = EstimateRecord(clientName = "Mario Rossi", clientGe360Id = "c-1")
        EstimateParty.syncClientName(linked, clearWhenEmpty = true)
        assertEquals("Mario Rossi", linked.clientName)

        val fullEditor = EstimateRecord(clientName = "Dal cantiere")
        EstimateParty.syncClientName(fullEditor, clearWhenEmpty = false)
        assertEquals("Dal cantiere", fullEditor.clientName)
    }

    @Test fun olderEstimatesKeepTheirShownName() {
        val legacy = EstimateRecord(clientName = "Condominio Via Roma")
        assertEquals("Condominio Via Roma" to "", EstimateParty.initialNames(legacy, null))

        val linked = ClientRecord(firstName = "Mario", lastName = "Rossi")
        assertEquals("Mario" to "Rossi", EstimateParty.initialNames(EstimateRecord(clientName = "Mario Rossi"), linked))
        // Rubrica cambiata dopo il preventivo: il nome del preventivo non si tocca.
        assertEquals("Mario R." to "", EstimateParty.initialNames(EstimateRecord(clientName = "Mario R."), linked))

        val typed = EstimateRecord(clientName = "x", clientFirstName = "Anna", clientLastName = "Verdi")
        assertEquals("Anna" to "Verdi", EstimateParty.initialNames(typed, linked))
    }

    @Test fun emptyFieldsLeaveBackupsAndSnapshotsUnchanged() {
        val json = EstimateJsonCodec.recordToJson(EstimateRecord(ge360Id = "q", clientName = "Mario"))
        listOf("clientFirstName", "clientLastName", "workAddress", "workFloor").forEach {
            assertFalse("$it non deve comparire se vuoto", json.has(it))
        }
    }

    @Test fun filledFieldsSurviveTheCodec() {
        val record = EstimateRecord(ge360Id = "q", number = "P-9", clientName = "Mario Rossi",
            clientFirstName = "Mario", clientLastName = "Rossi", workAddress = "Via Roma 12", workFloor = "3",
            createdAt = 1, updatedAt = 2)
        val decoded = EstimateJsonCodec.recordFromJson(JSONObject(EstimateJsonCodec.recordToJson(record).toString()))
        assertEquals(record, decoded)
    }

    @Test fun documentShowsWorkPlaceOnlyWhenPresent() {
        val without = EstimateDocumentFormatter.customerSummary(EstimateRecord(number = "P-1", clientName = "Mario Rossi"))
        assertFalse(without.contains("Luogo dei lavori"))

        val with = EstimateDocumentFormatter.customerSummary(EstimateRecord(number = "P-1", clientName = "Mario Rossi",
            workAddress = "Via Roma 12", workFloor = "3"))
        assertTrue(with.contains("Cliente: Mario Rossi\nLuogo dei lavori: Via Roma 12, Piano 3\n"))
    }
}
