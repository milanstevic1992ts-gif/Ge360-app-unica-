package it.edilmilan.ge360.backup

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class RestoreGraphV11Test {
    private val client = "11111111-1111-4111-8111-111111111111"
    private val job = "22222222-2222-4222-8222-222222222222"
    private val expense = "aaaaaaaa-aaaa-4aaa-8aaa-aaaaaaaaaaaa"
    private val missing = "bbbbbbbb-bbbb-4bbb-8bbb-bbbbbbbbbbbb"
    private val room = "cccccccc-cccc-4ccc-8ccc-cccccccccccc"
    private fun row(id: String, vararg attrs: Pair<String, String>) = JSONObject().put("ge360Id", id).apply {
        attrs.forEach { (k, v) -> put(k, v) }
    }
    private fun mod(field: String, vararg rows: JSONObject) = JSONObject().put(field, JSONArray(rows.toList())).toString()
    private fun data(jobs: String = mod("jobsites", row(job, "clientGe360Id" to client)),
                     daily: String? = null, finance: String = mod("transactions"),
                     scanner: String = mod("documents"), plans: String? = null,
                     clients: String = mod("clients", row(client)),
                     estimates: String = mod("estimates")) =
        RestoreGraphV11.Data(RestoreLinksV10.Snapshot(clients, jobs, estimates, scanner,
            mod("photos"), plans), daily, finance)
    private fun rejects(incoming: RestoreGraphV11.Data, local: RestoreGraphV11.Data = data(), replace: Boolean = true) {
        assertTrue(runCatching { RestoreGraphV11.check(incoming, local, replace) }.isFailure)
    }
    @Test fun validFinanceAndDailyGraph() {
        val incoming = data(
            daily = mod("reports", row(room, "jobsiteId" to job, "workDate" to "2026-12-05")),
            finance = mod("transactions", row(expense, "jobsite_id" to job)),
            scanner = mod("documents", row(missing, "jobsite_id" to job, "expense_ge360_id" to expense)))
        assertTrue(RestoreGraphV11.check(incoming, data(), true).checkedLinks >= 4)
    }
    @Test fun orphanExpenseRejected() {
        rejects(data(finance = mod("transactions", row(expense, "jobsite_id" to missing))))
    }
    @Test fun orphanReportRejected() {
        rejects(data(daily = mod("reports", row(room, "jobsiteId" to missing))))
    }
    @Test fun orphanDocumentExpenseRejected() {
        rejects(data(scanner = mod("documents", row(room, "expense_ge360_id" to expense))))
    }
    @Test fun duplicateExpenseIgnoringUuidCaseRejected() {
        rejects(data(finance = mod("transactions", row(expense), row(expense.uppercase()))))
    }
    @Test fun retainedDailyCannotReferenceRemovedJob() {
        rejects(data(jobs = mod("jobsites")), data(daily = mod("reports", row(room, "jobsiteId" to job))))
    }
    @Test fun mergeMayUseExistingJob() {
        val incoming = data(jobs = mod("jobsites"), finance = mod("transactions", row(expense, "jobsite_id" to job)))
        assertTrue(RestoreGraphV11.check(incoming, data(), false).checkedLinks > 0)
    }
    @Test fun duplicateRoomAcrossPlansRejected() {
        val a = row(job).put("rooms", JSONArray().put(row(room)))
        val b = row(missing).put("rooms", JSONArray().put(row(room)))
        rejects(data(plans = mod("floorPlans", a, b)))
    }
    @Test fun naturalReportKeyCannotMergeDifferentIdentities() {
        val local = data(daily = mod("reports", row(room, "jobsiteId" to job, "workDate" to "2026-12-05")))
        val incoming = data(daily = mod("reports", row(missing, "jobsiteId" to job, "workDate" to "2026-12-05")))
        rejects(incoming, local, false)
    }
    @Test fun duplicateItemAcrossEstimatesRejected() {
        val a = row(job).put("items", JSONArray().put(row(room)))
        val b = row(missing).put("items", JSONArray().put(row(room)))
        rejects(data(estimates = mod("estimates", a, b)))
    }
    @Test fun requiredArrayCannotBeSilentlyMissing() {
        rejects(data(jobs = "{}"))
    }
    @Test fun contradictoryUuidFieldsRejected() {
        rejects(data(finance = mod("transactions", row(expense, "ge360_id" to missing))))
    }
    @Test fun whitespaceCannotHideOrphanCanonicalUuid() {
        rejects(data(jobs = mod("jobsites", row(job, "clientGe360Id" to " $missing "))))
    }
    @Test fun duplicateNumericClientMappingRejected() {
        val a = row(client).put("backupId", 1)
        val b = row(missing).put("backupId", 1)
        rejects(data(clients = mod("clients", a, b)))
    }
}
