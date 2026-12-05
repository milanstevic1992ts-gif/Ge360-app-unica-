package it.edilmilan.ge360.sync

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class LocalSnapshotFingerprintTest {
    private fun hash(value: JSONObject, schema: String = "test.v1") =
        LocalSnapshotFingerprint.calculate(schema, value)
    @Test fun keyOrderDoesNotChangeFingerprint() {
        assertEquals(hash(JSONObject("""{"a":1,"b":{"c":2,"d":3}}""")),
            hash(JSONObject("""{"b":{"d":3,"c":2},"a":1}""")))
    }
    @Test fun arrayOrderMatters() {
        assertNotEquals(hash(JSONObject().put("rows", JSONArray(listOf(1,2)))),
            hash(JSONObject().put("rows", JSONArray(listOf(2,1)))))
    }
    @Test fun scalarTypeMatters() {
        assertNotEquals(hash(JSONObject().put("v", 1)), hash(JSONObject().put("v", "1")))
        assertNotEquals(hash(JSONObject().put("v", JSONObject.NULL)), hash(JSONObject().put("v", "null")))
    }
    @Test fun schemaAndContentChangesDetected() {
        val value = JSONObject().put("v", "caffè")
        assertNotEquals(hash(value), hash(value, "test.v2"))
        assertNotEquals(hash(value), hash(JSONObject().put("v", "caffe")))
        assertEquals(64, hash(value).length)
    }
}
