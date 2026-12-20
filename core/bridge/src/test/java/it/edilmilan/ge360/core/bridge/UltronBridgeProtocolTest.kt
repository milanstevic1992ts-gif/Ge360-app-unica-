package it.edilmilan.ge360.core.bridge

import org.junit.Assert.*
import org.junit.Test
import java.util.UUID

class UltronBridgeProtocolTest {
    @Test fun explicitChannelAndIdempotency() {
        val key = UUID.randomUUID().toString()
        val p = UltronBridgeProtocol.payload("Ciao Ultron", key)
        assertEquals("ge360-ultron", p.getString("channel"))
        assertEquals(key, p.getString("idempotency_key"))
        assertEquals("Ciao Ultron", p.getString("text"))
    }
    @Test fun rejectsUnsafeIdsAndInvalidKeys() {
        assertTrue(UltronBridgeProtocol.validId("req_abc-123"))
        assertFalse(UltronBridgeProtocol.validId("req_../other"))
        assertFalse(UltronBridgeProtocol.validKey("anything"))
        assertThrows(IllegalArgumentException::class.java) {
            UltronBridgeProtocol.payload("", UUID.randomUUID().toString())
        }
    }
    @Test fun noPaidOpenAiEndpointOrInsecureTransport() {
        for (url in listOf("https://api.openai.com", "http://localhost:8765")) {
            assertThrows(IllegalArgumentException::class.java) {
                UltronBridgeClient(BridgeServiceConfig(url, "test"))
            }
        }
    }
    @Test fun fingerprintStable() {
        assertEquals(UltronBridgeProtocol.fingerprint("abc"), UltronBridgeProtocol.fingerprint("abc"))
        assertNotEquals(UltronBridgeProtocol.fingerprint("abc"), UltronBridgeProtocol.fingerprint("abcd"))
    }
}
