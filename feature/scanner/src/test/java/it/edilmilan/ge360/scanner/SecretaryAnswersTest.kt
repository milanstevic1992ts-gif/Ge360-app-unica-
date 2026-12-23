package it.edilmilan.ge360.scanner

import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.spese.FinanceRecord
import it.edilmilan.ge360.spese.FinanceScope
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class SecretaryAnswersTest {
    private val all = JSONObject("""{"supplier":"Edilcasa","document_number":"500","document_date":"2026-12-03","total_amount":119300}""")

    @Test fun onlyEmptyFieldsOfADocumentAreFilled() {
        val filled = SecretaryAnswers.fill(ScannerDocument(ge360Id = "d", type = "FATTURA", supplier = "Mio fornitore"), all)!!
        assertEquals("Mio fornitore", filled.supplier)
        assertEquals("500", filled.documentNumber)
        assertEquals("2026-12-03", filled.documentDate)
        assertEquals(1193.0, filled.totalAmount!!, 0.0)
        assertNull(SecretaryAnswers.fill(filled, all))
        assertEquals("DDT", SecretaryAnswers.fill(ScannerDocument(type = "ALTRO"), JSONObject("""{"type":"DDT"}"""))!!.type)
        assertNull(SecretaryAnswers.fill(ScannerDocument(type = "FATTURA"), JSONObject("""{"type":"DDT"}""")))
        assertNull(SecretaryAnswers.fill(ScannerDocument(type = "FATTURA"), JSONObject("""{"document_date":"ieri","total_amount":-1}""")))
    }

    @Test fun expenseKeepsAmountAndWhatIsAlreadyChosen() {
        val site = JobsiteRecord(ge360Id = "s", code = "C01", title = "Bagno")
        val values = JSONObject("""{"category":"Materiali","jobsite_id":"s"}""")
        val expense = FinanceRecord(ge360Id = "e", amount = 45.0)
        val filled = SecretaryAnswers.fill(expense, values, site)!!
        assertEquals(listOf("Materiali", "s", "C01", "Bagno"), listOf(filled.category, filled.jobsiteId, filled.jobsiteCode, filled.jobsiteTitle))
        assertEquals(45.0, filled.amount, 0.0)
        assertNull(SecretaryAnswers.fill(expense.copy(category = "Noleggi", jobsiteId = "x"), values, site))
        assertNull(SecretaryAnswers.fill(expense.copy(scope = FinanceScope.PRIVATE), values, site))
        assertNull(SecretaryAnswers.fill(expense, JSONObject("""{"category":"Inventata","jobsite_id":"altro"}"""), site))
    }

    @Test fun brokenAnswersAreSkipped() {
        val rows = JSONArray("""[{"id":"1","target":"document","recordId":"d","values":{}},{"id":"2","target":"boh","recordId":"d","values":{}},{"id":"3"}]""")
        assertEquals(listOf("1"), SecretaryAnswers.parse(rows).map { it.id })
    }
}
