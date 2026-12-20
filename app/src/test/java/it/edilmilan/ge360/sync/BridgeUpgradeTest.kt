package it.edilmilan.ge360.sync

import org.json.JSONArray
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test

class BridgeUpgradeTest {
    private val record = "41fc3c12-6b77-4de5-b261-f9ced48811a5"

    @Test fun onlyDeclaredModulesAreSent() {
        val capabilities = JSONObject().put("syncModules", JSONArray(listOf("clienti", "agenda")))
        assertEquals(setOf("clienti", "agenda"),
            DataHubProtocol.supported(capabilities, listOf("clienti", "agenda", "compensi")))
    }

    @Test fun olderServerNeverReceivesLaterModules() {
        assertEquals(setOf("clienti"), DataHubProtocol.supported(null, listOf("clienti", "agenda", "compensi")))
        assertEquals(setOf("clienti"), DataHubProtocol.supported(JSONObject(), listOf("clienti", "agenda")))
    }

    @Test fun fileIdentityIsStrictButJobsiteIsOptional() {
        val sha = "a".repeat(64)
        assertTrue(FileSyncPolicy.validId(record))
        assertFalse(FileSyncPolicy.validId(record.uppercase()))
        assertEquals("/api/v1/files/sync/galleria/$record/$sha", FileSyncPolicy.path("galleria", record, sha, "vecchio-id"))
        assertTrue(FileSyncPolicy.path("scanner", record, sha, record).endsWith("?jobsite=$record"))
    }

    @Test fun onlyDefiniteRefusalsAreNotRetried() {
        assertTrue(FileSyncPolicy.permanentRefusal(415))
        listOf(401, 403, 404, 500, 503).forEach { assertFalse(FileSyncPolicy.permanentRefusal(it)) }
        assertEquals("image/jpeg", FileSyncPolicy.photoType("image/JPG"))
        assertNull(FileSyncPolicy.photoType("video/mp4"))
    }

    @Test fun onlyManagedScannerPdfsCanBeUploaded() {
        val dir = java.nio.file.Files.createTempDirectory("vault").toFile()
        try {
            val root = dir.resolve("scanner").apply { mkdir() }
            val roots = listOf(root)
            val pdf = root.resolve("ok.PDF").apply { writeText("test") }
            val outside = dir.resolve("scanner-other").apply { mkdir() }.resolve("other.pdf").apply { writeText("test") }
            assertEquals(pdf.canonicalFile, FileSyncPolicy.managedPdf(pdf, roots))
            assertNull(FileSyncPolicy.managedPdf(outside, roots))
            assertNull(FileSyncPolicy.managedPdf(root.resolve("../scanner-other/other.pdf"), roots))
            assertNull(FileSyncPolicy.managedPdf(root.resolve("wrong.txt").apply { writeText("test") }, roots))
        } finally { dir.deleteRecursively() }
    }
}
