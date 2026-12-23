package it.edilmilan.ge360.fisco

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RegistroFiscoExportTest {
    private fun u(c: Char, n: Int) = "${c}0000000-0000-4000-8000-00000000000$n"
    private val fattura = RegistroFiscoExport.Fattura(u('f', 1), 1, false, "T1", "2026-12-05", 18300, true, 10)
    private val quota = RegistroFiscoExport.Quota(u('c', 1), u('f', 1), u('d', 1), 10, u('a', 1), 12200, null)

    @Test fun missingValuesStayExplicitlyNull() {
        val riga = RegistroFiscoExport.json(listOf(fattura), listOf(quota.copy(cantiere = null, importo = null)))
            .getJSONArray("allocations").getJSONObject(0)
        for (campo in listOf("jobsiteId", "amountCents", "expenseId")) {
            assertTrue(campo, riga.has(campo))
            assertEquals(JSONObject.NULL, riga.get(campo))
        }
    }

    @Test fun fingerprintIgnoresOrderAndRevisionButNotData() {
        val altra = quota.copy(id = u('c', 2), documento = u('d', 2), importo = 6100)
        val base = RegistroFiscoExport.impronta(fattura, listOf(quota, altra))
        assertEquals(base, RegistroFiscoExport.impronta(fattura.copy(revisione = 9, aggiornata = 99), listOf(altra, quota)))
        assertNotEquals(base, RegistroFiscoExport.impronta(fattura.copy(confermata = false), listOf(quota, altra)))
        assertNotEquals(base, RegistroFiscoExport.impronta(fattura, listOf(quota, altra.copy(importo = null))))
        assertNotEquals(base, RegistroFiscoExport.impronta(fattura, listOf(quota)))
    }

    @Test fun nonUuidIdentifiersAreNeverExported() {
        assertTrue(runCatching { RegistroFiscoExport.json(listOf(fattura), listOf(quota.copy(documento = "doc1"))) }.isFailure)
    }
}
