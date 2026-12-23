package it.edilmilan.ge360.sync

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DataHubSyncSafetyTest {
    @Test fun freshDeviceCanInitializeEmptyServer() {
        assertTrue(DataHubSyncSafety.canPush(false, 0, 0))
    }

    @Test fun freshOrReinstalledDeviceCannotOverwriteExistingServer() {
        assertFalse(DataHubSyncSafety.canPush(false, 0, 4))
    }

    @Test fun knownMatchingRevisionCanPush() {
        assertTrue(DataHubSyncSafety.canPush(true, 7, 7))
    }

    @Test fun divergedRevisionIsBlocked() {
        assertFalse(DataHubSyncSafety.canPush(true, 6, 7))
    }
    @Test fun newAddressIsAcceptedOnlyForTheSameArchive() {
        val x = DataHubProtocol.State(3, "a".repeat(64))
        val y = DataHubProtocol.State(5, "b".repeat(64))
        val known = mapOf("clienti" to x, "spese" to y)
        assertTrue(DataHubSyncSafety.sameServer(known, known + ("fir" to x)))
        assertFalse(DataHubSyncSafety.sameServer(known, mapOf("clienti" to x)))
        assertFalse(DataHubSyncSafety.sameServer(known, known + ("spese" to y.copy(revision = 6))))
        assertFalse(DataHubSyncSafety.sameServer(known, known + ("spese" to x.copy(revision = 5))))
        assertFalse(DataHubSyncSafety.sameServer(known, emptyMap()))
        assertFalse(DataHubSyncSafety.sameServer(emptyMap(), known))
    }
    @Test fun negativeRevisionsNeverAuthorizeWrites() {
        assertFalse(DataHubSyncSafety.canPush(true, -1, -1))
        assertFalse(DataHubSyncSafety.canPush(false, 0, -1))
    }
}
