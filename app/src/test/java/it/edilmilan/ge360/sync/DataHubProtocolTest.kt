package it.edilmilan.ge360.sync

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class DataHubProtocolTest {
    private val digest = "a".repeat(64)
    private fun row(name: String = "clienti", status: String = "created", revision: Any = 1) =
        JSONObject().put("name", name).put("status", status).put("serverRevision", revision).put("checksum", digest)
    private fun reply(vararg rows: JSONObject) = JSONObject().put("status", "ok").put("deviceId", "android-test")
        .put("results", JSONArray(rows.toList()))
    private fun validate(response: JSONObject, expected: Map<String, Int> = mapOf("clienti" to 0)) =
        DataHubProtocol.acknowledgements(response, "android-test", expected)
    private fun reject(response: JSONObject, expected: Map<String, Int> = mapOf("clienti" to 0)) {
        assertTrue(runCatching { validate(response, expected) }.isFailure)
    }

    @Test fun newContractsAreIsolatedFromLegacyBatches() {
        assertEquals(listOf(listOf("clienti", "spese"), listOf("compensi"), listOf("agenda"), listOf("fisco_registro")),
            DataHubProtocol.pushBatches(listOf("fisco_registro", "clienti", "agenda", "spese", "compensi")))
        assertEquals(listOf(listOf("agenda")), DataHubProtocol.pushBatches(listOf("agenda")))
        assertTrue(DataHubProtocol.pushBatches(emptyList()).isEmpty())
    }

    @Test fun materialArchivesTravelAloneAndEvidenceComesBeforeCosts() {
        assertEquals(listOf(listOf("clienti"), listOf("materiali_prove"), listOf("materiali_costi"),
            listOf("ripartizioni"), listOf("avanzamento")),
            DataHubProtocol.pushBatches(listOf("avanzamento", "materiali_costi", "clienti", "ripartizioni", "materiali_prove")))
        assertEquals(setOf("clienti"), DataHubProtocol.supported(null,
            listOf("clienti", "materiali_prove", "materiali_costi", "ripartizioni", "avanzamento")))
    }

    @Test fun batchesStaySmallAndKeepEveryModule() {
        val names = (1..18).map { "m$it" } + "agenda"
        val batches = DataHubProtocol.pushBatches(names)
        assertTrue(batches.all { it.size <= 4 })
        assertEquals(names, batches.flatten())
        assertEquals(listOf("agenda"), batches.last())
    }
    @Test fun onlyDeclaredServersAllowAutomaticRetry() {
        fun caps(vararg f: String) = JSONObject().put("features", JSONArray(f.toList()))
        assertTrue(DataHubProtocol.appliesOnce(caps("sync.push", "sync.compare-and-set-v1")))
        assertFalse(DataHubProtocol.appliesOnce(caps("sync.push")))
        assertFalse(DataHubProtocol.appliesOnce(null))
    }
    @Test fun olderServersNeverReceiveTheFiscalRegister() {
        assertEquals(setOf("clienti"), DataHubProtocol.supported(null, listOf("clienti", "fisco_registro")))
        val declared = JSONObject().put("syncModules", JSONArray(listOf("clienti")))
        assertEquals(setOf("clienti"), DataHubProtocol.supported(declared, listOf("clienti", "fisco_registro")))
    }

    @Test fun validCreatedUpdatedAndUnchanged() {
        assertTrue(validate(reply(row())).single().accepted)
        assertTrue(validate(reply(row(status = "updated", revision = 3)), mapOf("clienti" to 2)).single().accepted)
        assertTrue(validate(reply(row(status = "unchanged", revision = 2)), mapOf("clienti" to 2)).single().accepted)
    }
    @Test fun missingResultsRejected() { reject(JSONObject().put("status", "ok").put("deviceId", "android-test")) }
    @Test fun emptyResultsRejected() { reject(reply()) }
    @Test fun unexpectedNameRejected() { reject(reply(row(name = "spese"))) }
    @Test fun duplicateAckRejected() { reject(reply(row(), row()), mapOf("clienti" to 0, "spese" to 0)) }
    @Test fun wrongDeviceRejected() { reject(reply(row()).put("deviceId", "another")) }
    @Test fun wrongEnvelopeStatusRejected() { reject(reply(row()).put("status", "error")) }
    @Test fun revisionMissingOrWrongTypeRejected() {
        reject(reply(row().apply { remove("serverRevision") }))
        reject(reply(row(revision = "1")))
        reject(reply(row(revision = -1)))
        reject(reply(row(revision = 1.5)))
        reject(reply(row(revision = 2147483648L)))
    }
    @Test fun invalidRevisionTransitionsRejected() {
        reject(reply(row(revision = 2)))
        reject(reply(row(status = "updated", revision = 5)), mapOf("clienti" to 2))
        reject(reply(row(status = "unchanged", revision = 3)), mapOf("clienti" to 2))
    }
    @Test fun checksumMissingOrInvalidRejected() {
        reject(reply(row().apply { remove("checksum") }))
        reject(reply(row().put("checksum", "not-a-hash")))
    }
    @Test fun conflictsAndChecksumErrorsAreNotAccepted() {
        assertFalse(validate(reply(row(status = "conflict", revision = 4))).single().accepted)
        assertFalse(validate(reply(row(status = "checksum_mismatch", revision = 0))).single().accepted)
    }
    @Test fun unknownStatusRejected() { reject(reply(row(status = "successful"))) }
    @Test fun stateRequiresExplicitArrayAndUniquePositiveRevisions() {
        assertTrue(runCatching { DataHubProtocol.state(JSONObject()) }.isFailure)
        assertTrue(DataHubProtocol.state(JSONObject().put("modules", JSONArray())).isEmpty())
        val state = JSONObject().put("modules", JSONArray().put(row()))
        assertEquals(1, DataHubProtocol.state(state).getValue("clienti").revision)
        assertTrue(runCatching { DataHubProtocol.state(JSONObject().put("modules", JSONArray().put(row()).put(row()))) }.isFailure)
        assertTrue(runCatching { DataHubProtocol.state(JSONObject().put("modules", JSONArray().put(row(revision = 0)))) }.isFailure)
    }
    @Test fun unchangedMustMatchKnownServerChecksum() {
        val expected = mapOf("clienti" to 2)
        assertTrue(runCatching {
            DataHubProtocol.acknowledgements(reply(row(status = "unchanged", revision = 2)),
                "android-test", expected, mapOf("clienti" to "b".repeat(64)))
        }.isFailure)
        assertTrue(DataHubProtocol.acknowledgements(reply(row(status = "unchanged", revision = 2)),
            "android-test", expected, mapOf("clienti" to digest)).single().accepted)
    }
    @Test fun updateCannotClaimIdenticalChecksum() {
        assertTrue(runCatching {
            DataHubProtocol.acknowledgements(reply(row(status = "updated", revision = 3)),
                "android-test", mapOf("clienti" to 2), mapOf("clienti" to digest))
        }.isFailure)
    }

    @Test fun reportCarriesNamesOnly() {
        val caps = JSONObject("""{"features":["sync.report-v1"]}""")
        assertTrue(DataHubProtocol.acceptsReport(caps))
        assertFalse(DataHubProtocol.acceptsReport(null))
        val report = DataHubProtocol.report("android-1", 2, listOf("spese", "clienti", "spese"))
        assertEquals("""["clienti","spese"]""", report.getJSONArray("conflicts").toString())
        assertEquals(2, report.getInt("pending"))
        assertEquals(3, report.length())
    }
}
