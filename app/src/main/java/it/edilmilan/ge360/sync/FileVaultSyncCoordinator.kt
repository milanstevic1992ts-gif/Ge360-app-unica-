package it.edilmilan.ge360.sync

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.provider.DocumentsContract
import it.edilmilan.ge360.core.backup.BackupOperationGate
import it.edilmilan.ge360.core.backup.RestoreRecoveryState
import it.edilmilan.ge360.core.bridge.*
import it.edilmilan.ge360.galleria.GalleryStore
import it.edilmilan.ge360.scanner.DocumentStore
import it.edilmilan.ge360.scanner.ToolWarrantyArchive
import java.io.File
import java.io.InputStream
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** User-triggered, resumable by repeating the scan. No automatic external sharing. */
object FileVaultSyncCoordinator {
    private val running = AtomicBoolean(false)
    data class Summary(val uploaded: Int, val unchanged: Int, val unavailable: Int, val failed: Int) {
        fun message() = "File Vault: $uploaded inviati, $unchanged già verificati, " +
            "$unavailable non disponibili, $failed errori. Nessun originale eliminato."
    }
    private data class Source(val module: String, val id: String, val jobsite: String,
                              val mime: String, val storedHash: String, val open: () -> InputStream?)

    fun start(context: Context, callback: (String) -> Unit) {
        if (!running.compareAndSet(false, true)) {
            callback("Sincronizzazione file già in corso"); return
        }
        val app = context.applicationContext
        try {
            thread(name = "ge360-vault-sync", isDaemon = true) {
                val message = try {
                    BackupOperationGate.runExclusive {
                        RestoreRecoveryState.journal(app).requireIdle()
                        sync(app).message()
                    }
                } catch (_: Exception) {
                    "File Vault non completato: verifica backend HTTPS, credenziale, versione e backup/ripristino."
                } finally {
                    running.set(false)
                }
                Handler(Looper.getMainLooper()).post { callback(message) }
            }
        } catch (_: Exception) {
            running.set(false)
            callback("Impossibile avviare File Vault")
        }
    }

    private fun sync(app: Context): Summary {
        val config = SecureBridgeSettings(app).get(BridgeService.JARVIS)
        val client = VaultFileClient(config)
        client.checkCapability()
        val sources = mutableListOf<Source>()
        val roots = listOf(File(app.filesDir, "scanner"), ToolWarrantyArchive.root(app)).map { it.canonicalFile }
        val docs = DocumentStore(app)
        try {
            for (d in docs.list()) {
                sources += Source("scanner", d.ge360Id, d.jobsiteId, "application/pdf", "") {
                    if (d.pdfPath.isBlank()) null else {
                        val f = File(d.pdfPath).canonicalFile
                        if (!f.isFile || roots.none { f.path.startsWith(it.path + File.separator) }) null
                        else f.inputStream()
                    }
                }
            }
        } finally { docs.close() }
        val gallery = GalleryStore(app)
        try {
            for (p in gallery.list()) {
                sources += Source("galleria", p.ge360Id, p.jobsiteId, p.mimeType.lowercase(java.util.Locale.ROOT), p.sha256) {
                    val uri = Uri.parse(p.localUri)
                    if (uri.scheme != "content" || !DocumentsContract.isDocumentUri(app, uri)) null
                    else app.contentResolver.openInputStream(uri)
                }
            }
        } finally { gallery.close() }
        var uploaded = 0
        var unchanged = 0
        var unavailable = 0
        var failed = 0
        for (source in sources) {
            var staged: File? = null
            try {
                // Refuse malformed IDs, unsupported content and inaccessible files.
                if (!VaultFileIdentity.canonicalUuid(source.id) ||
                    (source.jobsite.isNotBlank() && !VaultFileIdentity.canonicalUuid(source.jobsite)) ||
                    source.mime !in VaultFileIdentity.mimeTypes) {
                    unavailable++; continue
                }
                val input = source.open()
                if (input == null) { unavailable++; continue }
                input.use { stream ->
                    val target = File.createTempFile("vault-sync-", ".part", app.cacheDir)
                    staged = target
                    target.outputStream().use { output ->
                        val buffer = ByteArray(64 * 1024)
                        var total = 0L
                        while (true) {
                            val n = stream.read(buffer)
                            if (n < 0) break
                            total += n
                            require(total <= VaultFileIdentity.MAX_BYTES)
                            output.write(buffer, 0, n)
                        }
                        require(total > 0)
                    }
                }
                val copy = checkNotNull(staged)
                val digest = VaultFileIdentity.digest(copy)
                require(source.storedHash.isBlank() || source.storedHash.equals(digest, true)) {
                    "Contenuto locale cambiato"
                }
                if (client.sync(source.module, source.id, source.jobsite, source.mime, copy, digest)) uploaded++
                else unchanged++
            } catch (_: Exception) {
                // No retry loop. A repeated manual sync checks the verified server identity.
                failed++
            } finally { staged?.delete() }
        }
        return Summary(uploaded, unchanged, unavailable, failed)
    }
}
