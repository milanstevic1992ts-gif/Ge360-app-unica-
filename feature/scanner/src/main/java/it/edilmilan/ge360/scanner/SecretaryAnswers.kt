package it.edilmilan.ge360.scanner

import android.content.Context
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.core.common.economy.EconomicEngine
import it.edilmilan.ge360.spese.FinanceRecord
import it.edilmilan.ge360.spese.FinanceScope
import it.edilmilan.ge360.spese.FinanceStore
import it.edilmilan.ge360.spese.FinanceType
import org.json.JSONArray
import org.json.JSONObject
import java.time.LocalDate

/**
 * Data confirmed by Milan in "Segretaria" on the server panel, written where the phone still has nothing.
 *
 * It only fills empty fields: what is already written here always wins, and amounts of expenses are never
 * touched. Each answer is used once, so a later change made by hand is not undone.
 */
object SecretaryAnswers {
    internal data class Answer(val id: String, val document: Boolean, val recordId: String, val values: JSONObject)

    private const val PREFS = "ge360_secretary_answers"
    private const val KEY = "applied"
    private val TYPES = setOf("DDT", "FATTURA", "SCONTRINO", "RICEVUTA", "FIR")

    internal fun parse(rows: JSONArray): List<Answer> = (0 until rows.length()).mapNotNull { i ->
        runCatching {
            val o = rows.getJSONObject(i)
            val target = o.getString("target")
            require(target == "document" || target == "expense")
            Answer(o.getString("id"), target == "document", o.getString("recordId"), o.getJSONObject("values"))
        }.getOrNull()?.takeIf { it.id.isNotBlank() && it.recordId.isNotBlank() }
    }.distinctBy { it.id }

    /** The document with its empty fields filled, or null when there is nothing to write. */
    internal fun fill(document: ScannerDocument, values: JSONObject): ScannerDocument? {
        val type = values.optString("type").takeIf { it in TYPES && document.type == "ALTRO" }
        val day = values.optString("document_date").takeIf { runCatching { LocalDate.parse(it) }.isSuccess && document.documentDate.isBlank() }
        val number = values.optString("document_number").trim().takeIf { it.isNotEmpty() && document.documentNumber.isBlank() }
        val supplier = values.optString("supplier").trim().takeIf { it.isNotEmpty() && document.supplier.isBlank() }
        val total = values.optLong("total_amount").takeIf { it > 0 && document.totalAmount == null }?.let(EconomicEngine::euroDouble)
        return document.copy(type = type ?: document.type, documentDate = day ?: document.documentDate,
            documentNumber = number ?: document.documentNumber, supplier = supplier ?: document.supplier,
            totalAmount = total ?: document.totalAmount).takeIf { it != document }
    }

    /** A business expense still without category or site. [site] is the archived site with the chosen identifier. */
    internal fun fill(expense: FinanceRecord, values: JSONObject, site: JobsiteRecord?): FinanceRecord? {
        if (expense.scope != FinanceScope.BUSINESS || expense.type != FinanceType.EXPENSE) return null
        val category = values.optString("category").takeIf {
            it in FinanceStore.BUSINESS_EXPENSE_CATEGORIES && (expense.category.isBlank() || expense.category == "Altro")
        }
        val place = site?.takeIf { it.ge360Id == values.optString("jobsite_id") && expense.jobsiteId.isBlank() }
        return expense.copy(category = category ?: expense.category, jobsiteId = place?.ge360Id ?: expense.jobsiteId,
            jobsiteCode = place?.code ?: expense.jobsiteCode, jobsiteTitle = place?.title ?: expense.jobsiteTitle).takeIf { it != expense }
    }

    /** Never on the main thread. An answer that cannot be written does not stop the others. */
    fun receive(context: Context, response: JSONObject): Int {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val answers = parse(response.getJSONArray("decisions"))
        val used = prefs.getStringSet(KEY, emptySet()).orEmpty().toMutableSet()
        // The server stops sending what the phone has written: identifiers it no longer sends can be forgotten.
        used.retainAll(answers.map { it.id }.toSet())
        val written = answers.filter { it.id !in used }.count { answer ->
            runCatching { if (answer.document) document(context, answer) else expense(context, answer) }
                .onSuccess { used += answer.id }.getOrDefault(false)
        }
        prefs.edit().putStringSet(KEY, used).apply()
        return written
    }

    private fun document(context: Context, answer: Answer): Boolean = DocumentStore(context).use { store ->
        val current = store.getByGe360Id(answer.recordId) ?: return@use false
        val filled = fill(current, answer.values) ?: return@use false
        store.save(filled, expected = current)
        true
    }

    private fun expense(context: Context, answer: Answer): Boolean = FinanceStore(context).use { store ->
        val current = store.getByGe360Id(answer.recordId) ?: return@use false
        if (store.managedElsewhere(current)) return@use false
        val site = answer.values.optString("jobsite_id").takeIf { it.isNotBlank() }
            ?.let { id -> JobsiteStore(context).use { it.getByGe360Id(id) } }
        val filled = fill(current, answer.values, site) ?: return@use false
        store.save(filled)
        true
    }
}
