package it.edilmilan.ge360.sync

import it.edilmilan.ge360.messaggi.MessagePullSnapshot
import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class MessagePullProtocolTest {
    private fun payload(): JSONObject = JSONObject()
        .put("app", "GE360").put("module", "messaggi").put("formatVersion", 1)
        .put("templates", JSONArray().put(JSONObject()
            .put("title", "Caffè 🔒").put("body", "A/B \"ciao\" \\ \n\t\u0001")
            .put("category", "Altro").put("tags", "").put("favorite", true)
            .put("usage_count", 2).put("created_at", 1).put("updated_at", 2).put("last_used_at", 0)))
    private val pythonChecksum = "40c3d7429d742d666a298c45eaba52d9336273312e559a24b00eb97cb5554da0"
    private fun wire(payload: JSONObject = payload()) = JSONObject().put("name", "messaggi")
        .put("schema", MessagePullSnapshot.SCHEMA).put("serverRevision", 3)
        .put("checksum", pythonChecksum).put("payload", payload)
    private fun parse(row: JSONObject) =
        MessagePullProtocol.parse(row, DataHubProtocol.State(3, pythonChecksum))

    @Test fun checksumMatchesPythonCanonicalUnicodeAndEscapes() {
        assertEquals(pythonChecksum, MessagePullSnapshot.checksum(payload()))
        assertEquals(1, parse(wire()).count)
    }
    @Test fun changedPayloadRejectedDespiteMatchingHeader() {
        val altered = payload()
        altered.getJSONArray("templates").getJSONObject(0).put("body", "altered")
        assertTrue(runCatching { parse(wire(altered)) }.isFailure)
    }
    @Test fun schemaOrRevisionMismatchRejected() {
        assertTrue(runCatching { parse(wire().put("schema", "unexpected")) }.isFailure)
        assertTrue(runCatching { parse(wire().put("serverRevision", 4)) }.isFailure)
        assertTrue(runCatching { parse(wire().put("serverRevision", "3")) }.isFailure)
    }
    @Test fun missingOrCoercedFieldsRejected() {
        val p = payload()
        val row = p.getJSONArray("templates").getJSONObject(0)
        row.put("favorite", "true")
        assertTrue(runCatching { MessagePullSnapshot.validate(p) }.isFailure)
        row.put("favorite", true).remove("body")
        assertTrue(runCatching { MessagePullSnapshot.validate(p) }.isFailure)
    }
    @Test fun unknownFieldsRejected() {
        assertTrue(runCatching { MessagePullSnapshot.validate(payload().put("extra", "ignored")) }.isFailure)
    }
    @Test fun emptyTemplatesValidButRequireFullSnapshotShape() {
        assertTrue(MessagePullSnapshot.validate(payload().put("templates", JSONArray())).isEmpty())
        assertTrue(runCatching { MessagePullSnapshot.validate(payload().apply { remove("templates") }) }.isFailure)
    }
}
