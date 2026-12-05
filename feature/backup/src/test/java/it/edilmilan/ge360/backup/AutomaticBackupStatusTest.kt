package it.edilmilan.ge360.backup

import org.junit.Assert.assertTrue
import org.junit.Assert.assertFalse
import org.junit.Test

class AutomaticBackupStatusTest {
    @Test fun allCopiesSuccessful() {
        val status = automaticBackupStatus(BackupDestination.COPIED, BackupDestination.COPIED, 0)
        assertTrue(status.startsWith("Backup automatico riuscito"))
        assertTrue(status.contains("Drive: OK"))
        assertTrue(status.contains("Cartella telefono: OK"))
    }

    @Test fun failedDriveIsNotFullSuccess() {
        val status = automaticBackupStatus(BackupDestination.FAILED, BackupDestination.COPIED, 0)
        assertTrue(status.startsWith("Backup automatico parziale"))
        assertTrue(status.contains("Drive: ERRORE"))
        assertTrue(status.contains("Archivio interno: OK"))
    }

    @Test fun failedPersistentCopyIsNotFullSuccess() {
        val status = automaticBackupStatus(BackupDestination.COPIED, BackupDestination.FAILED, 0)
        assertTrue(status.startsWith("Backup automatico parziale"))
        assertTrue(status.contains("Cartella telefono: ERRORE"))
    }

    @Test fun unconfiguredDestinationsAreExplicit() {
        val status = automaticBackupStatus(BackupDestination.NOT_CONFIGURED, BackupDestination.NOT_CONFIGURED, 0)
        assertTrue(status.startsWith("Backup automatico riuscito"))
        assertTrue(status.contains("Drive: non configurato"))
        assertTrue(status.contains("Cartella telefono: non configurato"))
        assertFalse(status.contains("Drive: OK"))
    }

    @Test fun missingPhotosAreReported() {
        val status = automaticBackupStatus(BackupDestination.COPIED, BackupDestination.COPIED, 3)
        assertTrue(status.startsWith("Backup automatico parziale"))
        assertTrue(status.contains("Foto saltate: 3"))
    }

    @Test fun interruptedCopyIsNotFullSuccess() {
        val status = automaticBackupStatus(BackupDestination.COPIED, BackupDestination.INTERRUPTED, 0)
        assertTrue(status.startsWith("Backup automatico parziale"))
        assertTrue(status.contains("Cartella telefono: interrotto"))
    }
    @Test fun encryptionRequiredIsPartialNotSuccessful() {
        val status = automaticBackupStatus(
            BackupDestination.PROTECTION_REQUIRED, BackupDestination.PROTECTION_REQUIRED, 0
        )
        org.junit.Assert.assertTrue(status.startsWith("Backup automatico parziale"))
        org.junit.Assert.assertTrue(status.contains("bloccato: attiva cifratura"))
    }
}
