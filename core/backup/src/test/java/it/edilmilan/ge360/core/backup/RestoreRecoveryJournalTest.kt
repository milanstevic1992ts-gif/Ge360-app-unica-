package it.edilmilan.ge360.core.backup

import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.security.MessageDigest

class RestoreRecoveryJournalTest {
    @get:Rule val folder = TemporaryFolder()

    private fun sha(bytes: ByteArray) = MessageDigest.getInstance("SHA-256")
        .digest(bytes).joinToString("") { "%02x".format(it) }

    @Test fun pendingSurvivesNewInstanceAndOriginalRemoval() {
        val root = folder.newFolder()
        val source = File(folder.root, "source.ge360.zip").apply { writeText("test archive") }
        val bytes = source.readBytes()
        RestoreRecoveryJournal(root).publish(source, sha(bytes))
        source.delete()
        val restarted = RestoreRecoveryJournal(root)
        assertTrue(restarted.hasPending())
        assertArrayEquals(bytes, restarted.verifiedPending().readBytes())
        assertThrows(IllegalStateException::class.java) { restarted.requireIdle() }
        restarted.complete(restarted.verifiedPending())
        assertFalse(RestoreRecoveryJournal(root).hasPending())
    }

    @Test fun corruptCopyIsRejectedAndRetained() {
        val root = folder.newFolder()
        val source = File(folder.root, "source.ge360.enc").apply { writeText("ciphertext") }
        val journal = RestoreRecoveryJournal(root)
        val copy = journal.publish(source, sha(source.readBytes()))
        copy.writeText("corrupted")
        assertThrows(IllegalStateException::class.java) { journal.verifiedPending() }
        assertTrue(journal.hasPending())
        assertTrue(copy.exists())
    }

    @Test fun failedPublicationLeavesNoPendingMarker() {
        val root = folder.newFolder()
        val source = File(folder.root, "source.ge360.zip").apply { writeText("archive") }
        val journal = RestoreRecoveryJournal(root)
        assertThrows(IllegalStateException::class.java) { journal.publish(source, "0".repeat(64)) }
        assertFalse(journal.hasPending())
        assertTrue(root.listFiles()!!.isEmpty())
    }

    @Test fun secondRestoreCannotReplacePendingSnapshot() {
        val root = folder.newFolder()
        val source = File(folder.root, "source.ge360.zip").apply { writeText("original") }
        val journal = RestoreRecoveryJournal(root)
        journal.publish(source, sha(source.readBytes()))
        source.writeText("partial state")
        assertThrows(IllegalStateException::class.java) { journal.publish(source, sha(source.readBytes())) }
        assertEquals("original", journal.verifiedPending().readText())
    }

    @Test fun abandonedStagingFileIsNotPending() {
        val root = folder.newFolder()
        File(root, "pending-stage.partial").writeText("incomplete")
        val journal = RestoreRecoveryJournal(root)
        assertFalse(journal.hasPending())
        journal.reclaimAbandonedStage()
        assertTrue(root.listFiles()!!.isEmpty())
    }

    @Test fun failedDirectorySyncAfterPublicationRetainsRecoveryCopy() {
        val root = folder.newFolder()
        val source = File(folder.root, "source.ge360.zip").apply { writeText("archive") }
        val journal = RestoreRecoveryJournal(root) { directory ->
            if (directory == root) error("simulated fsync failure")
        }
        assertThrows(IllegalStateException::class.java) { journal.publish(source, sha(source.readBytes())) }
        assertTrue(journal.hasPending())
        assertEquals("archive", journal.verifiedPending().readText())
        assertThrows(IllegalStateException::class.java) { journal.prepareReplay() }
        assertEquals("archive", RestoreRecoveryJournal(root).prepareReplay().readText())
    }
}
