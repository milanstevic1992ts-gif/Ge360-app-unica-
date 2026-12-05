package it.edilmilan.ge360.core.backup

import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.security.MessageDigest

/**
 * Private, persistent undo archive. Its published filename is also the pending
 * restore marker and contains the expected SHA-256. No cache or rotation owns it.
 * Call mutating methods under BackupOperationGate.
 */
class RestoreRecoveryJournal(private val directory: File) {
    private val pendingName = Regex("^pending-[0-9a-f]{64}\\.ge360\\.(zip|enc)$")

    private fun pendingFiles(): List<File> {
        if (!directory.exists()) return emptyList()
        return requireNotNull(directory.listFiles()) { "Registro recupero non accessibile" }
            .filter { it.name.startsWith("pending-") && it.name != "pending-stage.partial" }
    }

    fun hasPending(): Boolean = pendingFiles().isNotEmpty()

    fun requireIdle() {
        check(!hasPending()) { "Ripristino precedente incompleto: esegui prima il recupero dei dati." }
    }

    fun publish(source: File, expectedSha256: String): File {
        requireIdle()
        require(Regex("^[0-9a-f]{64}$").matches(expectedSha256)) { "Checksum recupero non valido" }
        val suffix = when {
            source.name.endsWith(".ge360.enc") -> "enc"
            source.name.endsWith(".ge360.zip") -> "zip"
            else -> error("Formato copia di recupero non riconosciuto")
        }
        check(directory.isDirectory || directory.mkdirs()) { "Impossibile creare registro recupero" }
        val stage = File(directory, "pending-stage.partial")
        val target = File(directory, "pending-$expectedSha256.ge360.$suffix")
        try {
            FileInputStream(source).use { input ->
                FileOutputStream(stage).use { output ->
                    input.copyTo(output, 64 * 1024)
                    output.fd.sync()
                }
            }
            check(sha256(stage) == expectedSha256) { "Copia di recupero non integra" }
            // Same directory; refuse to proceed if atomic publication is unavailable.
            Files.move(stage.toPath(), target.toPath(), StandardCopyOption.ATOMIC_MOVE)
            return target
        } finally {
            stage.delete()
        }
    }

    fun verifiedPending(): File {
        val file = pendingFiles().singleOrNull() ?: error("Registro recupero assente o ambiguo")
        check(file.isFile && pendingName.matches(file.name)) { "Registro recupero non valido" }
        val expected = file.name.removePrefix("pending-").substringBefore(".")
        check(sha256(file) == expected) { "Copia di recupero danneggiata: non verrà applicata" }
        return file
    }

    fun complete(file: File) {
        check(pendingFiles().singleOrNull() == file) { "Registro recupero cambiato" }
        check(file.delete()) { "Impossibile chiudere il registro recupero" }
    }

    private fun sha256(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        FileInputStream(file).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                if (count > 0) digest.update(buffer, 0, count)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}
