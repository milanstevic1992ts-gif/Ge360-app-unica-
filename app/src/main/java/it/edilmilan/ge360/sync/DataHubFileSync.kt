package it.edilmilan.ge360.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Uri
import android.provider.DocumentsContract
import it.edilmilan.ge360.scanner.ToolWarrantyArchive
import android.os.Handler
import android.os.Looper
import it.edilmilan.ge360.core.bridge.BridgeHttpException
import it.edilmilan.ge360.core.bridge.BridgeService
import it.edilmilan.ge360.core.bridge.BridgeServiceConfig
import it.edilmilan.ge360.core.bridge.JsonHttpClient
import it.edilmilan.ge360.core.bridge.SecureBridgeSettings
import it.edilmilan.ge360.galleria.GalleryStore
import it.edilmilan.ge360.preventivi.EstimateStore
import it.edilmilan.ge360.preventivi.SentEstimatePdfs
import it.edilmilan.ge360.scanner.DocumentStore
import java.io.File
import java.io.InputStream
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/** Pure identity and retry rules for the file upload. */
internal object FileSyncPolicy {
    const val MAX_BYTES = 50L * 1024 * 1024
    private val uuid = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")
    private val types = setOf("image/jpeg", "image/png", "image/webp", "image/heic", "image/heif")

    fun managedPdf(file: File, roots: List<File>): File? = runCatching {
        val target = file.canonicalFile
        target.takeIf { it.isFile && it.extension.equals("pdf", ignoreCase = true) &&
            roots.any { root -> it.path.startsWith(root.canonicalPath + File.separator) } }
    }.getOrNull()

    fun validId(value: String): Boolean = uuid.matches(value)
    fun photoType(value: String): String? = value.trim().lowercase().let { if (it == "image/jpg") "image/jpeg" else it }
        .takeIf { it in types }

    /** An unlinked or legacy jobsite must not block the file itself. */
    fun path(module: String, record: String, digest: String, jobsite: String): String =
        "/api/v1/files/sync/$module/$record/$digest" + if (validId(jobsite)) "?jobsite=$jobsite" else ""

    /** The server refused this exact file: repeating the same bytes cannot succeed. */
    fun permanentRefusal(code: Int): Boolean = code in setOf(409, 411, 413, 415, 422)
}

/**
 * Copies photos, scanned PDFs and the estimates given to clients to the GE360 File Vault.
 * Local files are only read: nothing is moved, changed or deleted on the phone,
 * and deleting a photo here does not delete the copy on the server.
 */
object DataHubFileSync {
    data class Summary(val uploaded: Int, val refused: Int, val remaining: Int, val message: String)

    private class Item(val module: String, val record: String, val jobsite: String,
                       val mime: String, val stamp: String, val open: () -> InputStream?)

    private const val PREFS = "ge360_datahub_files"
    private const val KEY_ENDPOINT = "endpoint"
    private const val KEY_STATUS = "last_status"
    private const val FILE = "file:"
    private const val LOOKUP_TIMEOUT_MS = 15_000
    private const val UPLOAD_TIMEOUT_MS = 90_000
    private val running = AtomicBoolean(false)

    fun lastStatus(context: Context): String = context.applicationContext
        .getSharedPreferences(PREFS, Context.MODE_PRIVATE).getString(KEY_STATUS, "").orEmpty()

    /** Photos are heavy: automatic runs wait for a connection without a data limit. */
    fun unmetered(context: Context): Boolean =
        context.getSystemService(ConnectivityManager::class.java)?.isActiveNetworkMetered == false

    fun runAsync(context: Context, maxFiles: Int, callback: (Summary) -> Unit) {
        val app = context.applicationContext
        thread(name = "ge360-file-sync", isDaemon = true) {
            val result = runBlocking(app, maxFiles)
            Handler(Looper.getMainLooper()).post { callback(result) }
        }
    }

    fun runBlocking(context: Context, maxFiles: Int): Summary {
        if (!running.compareAndSet(false, true)) return Summary(0, 0, 0, "Caricamento file già in corso")
        val app = context.applicationContext
        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        return try {
            val result = runCatching { upload(app, maxFiles) }
                .getOrElse { Summary(0, 0, 0, "File: caricamento non completato") }
            prefs.edit().putString(KEY_STATUS, result.message).apply()
            result
        } finally { running.set(false) }
    }

    private fun upload(app: Context, maxFiles: Int): Summary {
        val config = SecureBridgeSettings(app).get(BridgeService.JARVIS)
        if (!config.configured || config.token.isBlank()) return Summary(0, 0, 0, "File: server non configurato")
        val http = JsonHttpClient()
        val features = http.request(config, "/api/v1/capabilities").jsonObject().optJSONArray("features")
        fun declares(name: String) = features != null && (0 until features.length()).any { features.optString(it) == name }
        if (!declares("file-vault.sync-v1")) return Summary(0, 0, 0, "File: il server installato non riceve ancora foto e documenti")

        val prefs = app.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val endpoint = config.baseUrl.trimEnd('/')
        // Another server starts from zero: receipts of the previous one prove nothing here.
        if (prefs.getString(KEY_ENDPOINT, null) != endpoint)
            check(prefs.edit().clear().putString(KEY_ENDPOINT, endpoint).commit())

        val pending = items(app, estimates = declares("file-vault.estimates-v1")).filter { item ->
            val known = prefs.getString(FILE + item.module + ":" + item.record, null)
            known != item.stamp && known != "refused|" + item.stamp
        }
        var uploaded = 0
        var refused = 0
        var missing = 0
        var interrupted = false
        for (item in pending) {
            if (uploaded + refused >= maxFiles) break
            val key = FILE + item.module + ":" + item.record
            val outcome = runCatching { send(http, config, item) }
            val error = outcome.exceptionOrNull()
            if (error == null) {
                if (outcome.getOrNull() == true) {
                    prefs.edit().putString(key, item.stamp).apply()
                    uploaded++
                } else {
                    prefs.edit().putString(key, "refused|" + item.stamp).apply()
                    refused++
                }
            } else if (error is BridgeHttpException && FileSyncPolicy.permanentRefusal(error.code)) {
                prefs.edit().putString(key, "refused|" + item.stamp).apply()
                refused++
            } else if (error is java.io.FileNotFoundException || error is SecurityException) {
                // Missing local copy: it can reappear after a restore and must not block the others.
                missing++
            } else {
                interrupted = true
                break
            }
        }
        val remaining = pending.size - uploaded - refused - missing
        return Summary(uploaded, refused, remaining, buildString {
            append("File: $uploaded sul server")
            if (remaining > 0) append(" · $remaining da inviare")
            if (refused > 0) append(" · $refused non inviabili")
            if (missing > 0) append(" · $missing non trovati sul telefono")
            if (interrupted) append(" · connessione interrotta, riprendo dopo")
        })
    }

    /** True when the server holds the verified file, false when it cannot be sent. */
    private fun send(http: JsonHttpClient, config: BridgeServiceConfig, item: Item): Boolean {
        val digest = MessageDigest.getInstance("SHA-256")
        var size = 0L
        (item.open() ?: throw java.io.FileNotFoundException()).use { input ->
            val buffer = ByteArray(64 * 1024)
            while (true) {
                val read = input.read(buffer)
                if (read < 0) break
                size += read
                if (size > FileSyncPolicy.MAX_BYTES) return false
                digest.update(buffer, 0, read)
            }
        }
        if (size == 0L) return false
        val sha = digest.digest().joinToString("") { "%02x".format(it) }
        val path = FileSyncPolicy.path(item.module, item.record, sha, item.jobsite)
        try {
            http.request(config, path, timeoutMs = LOOKUP_TIMEOUT_MS)
            return true
        } catch (error: BridgeHttpException) {
            if (error.code != 404) throw error
        }
        val receipt = http.upload(config, path, item.mime, size, UPLOAD_TIMEOUT_MS) {
            item.open() ?: throw java.io.FileNotFoundException()
        }.jsonObject()
        check(receipt.optString("sha256") == sha) { "Ricevuta file non corrispondente" }
        return true
    }

    /** An older server would refuse the estimates for good: they wait until it declares them. */
    private fun items(app: Context, estimates: Boolean): List<Item> {
        val result = mutableListOf<Item>()
        val gallery = GalleryStore(app)
        try {
            gallery.list().forEach { photo ->
                val type = FileSyncPolicy.photoType(photo.mimeType) ?: return@forEach
                if (photo.localUri.isBlank() || !FileSyncPolicy.validId(photo.ge360Id)) return@forEach
                val uri = Uri.parse(photo.localUri)
                if (uri.scheme != "content" || !DocumentsContract.isDocumentUri(app, uri)) return@forEach
                result += Item("galleria", photo.ge360Id, photo.jobsiteId, type,
                    listOf(photo.sizeBytes, photo.updatedAt, photo.jobsiteId).joinToString("|")) {
                    app.contentResolver.openInputStream(uri)
                }
            }
        } finally { gallery.close() }
        val roots = listOf(File(app.filesDir, "scanner"), ToolWarrantyArchive.root(app))
        val documents = DocumentStore(app)
        try {
            documents.list().forEach { document ->
                val file = FileSyncPolicy.managedPdf(File(document.pdfPath), roots) ?: return@forEach
                if (document.pdfPath.isBlank() || !file.isFile || !FileSyncPolicy.validId(document.ge360Id)) return@forEach
                result += Item("scanner", document.ge360Id, document.jobsiteId, "application/pdf",
                    listOf(file.length(), file.lastModified(), document.jobsiteId).joinToString("|")) { file.inputStream() }
            }
        } finally { documents.close() }
        if (estimates) {
            val root = SentEstimatePdfs.root(app)
            val store = EstimateStore(app)
            try {
                SentEstimatePdfs.all(root).forEach { (id, pdf) ->
                    val file = FileSyncPolicy.managedPdf(pdf, listOf(root)) ?: return@forEach
                    val jobsite = store.getByGe360Id(id)?.jobsiteId.orEmpty()
                    result += Item("preventivi", id, jobsite, "application/pdf",
                        listOf(file.length(), file.lastModified(), jobsite).joinToString("|")) { file.inputStream() }
                }
            } finally { store.close() }
        }
        return result
    }
}
