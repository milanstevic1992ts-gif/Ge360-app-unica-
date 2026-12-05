package it.edilmilan.ge360.core.backup

import org.junit.Assert.*
import org.junit.Test

class BackupSecretCodecTest {
    @Test fun unicodeMatchesLegacyUtf8AndRoundTrips() {
        val text = "Živeli! caffè 🔒"
        val chars = text.toCharArray()
        val encoded = BackupSecretCodec.encode(chars)
        assertArrayEquals(text.toByteArray(Charsets.UTF_8), encoded)
        assertArrayEquals(chars, BackupSecretCodec.decode(encoded))
    }

    @Test fun malformedUtf8Rejected() {
        assertTrue(runCatching { BackupSecretCodec.decode(byteArrayOf(0xc3.toByte(), 0x28)) }.isFailure)
    }

    @Test fun unpairedSurrogateRejected() {
        assertTrue(runCatching { BackupSecretCodec.encode(charArrayOf('\uD800')) }.isFailure)
    }
}
