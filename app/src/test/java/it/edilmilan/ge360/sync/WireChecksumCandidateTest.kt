package it.edilmilan.ge360.sync

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class WireChecksumCandidateTest {
    @Test fun pythonFixtureUnicodeArraysAndNull() {
        val payload = JSONObject("""{"z":null,"a":["caffè 🔒","a/b\n",1,true,-2]}""")
        assertEquals("192d513269b3f703db48d39fc23e5c6b164e9f99c20d99a8527181e771943a9e",
            WireChecksumCandidate.candidate(payload))
    }
    @Test fun keyOrderDoesNotChangeCandidate() {
        assertEquals(WireChecksumCandidate.candidate(JSONObject("""{"a":1,"b":2}""")),
            WireChecksumCandidate.candidate(JSONObject("""{"b":2,"a":1}""")))
    }
    @Test fun unsupportedScientificNumbersFailClosed() {
        assertNull(WireChecksumCandidate.candidate(JSONObject().put("n", 1e-7)))
    }
    @Test fun outboundUsesActualSerializedJson() {
        val payload = JSONObject().put("n", 12.5).put("count", 1)
        assertEquals(WireChecksumCandidate.candidate(JSONObject(payload.toString())),
            WireChecksumCandidate.outbound(payload))
    }
}
