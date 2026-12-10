package it.edilmilan.ge360.scanner

import android.content.Context
import android.net.Uri
import android.util.AtomicFile
import org.json.JSONObject
import java.io.File
import java.time.LocalDate
import java.util.UUID

/** Device-local, unconfirmed PDF queue. No database or financial rows are created. */
internal class ScanDraftStore(context: Context) {
    private val app = context.applicationContext
    private val dir = File(app.filesDir, "scanner_pending")
    data class Draft(val id: String, val pdfPath: String, val requestedType: String,
                     val jobsiteId: String, val jobsiteCode: String, val jobsiteTitle: String,
                     val createdAt: Long)

    fun capture(uri: Uri, type: String, jobsiteId: String, jobsiteCode: String, jobsiteTitle: String): Draft {
        val id = UUID.randomUUID().toString()
        val now = LocalDate.now()
        val folder = File(app.filesDir, "scanner/${now.year}/${now.monthValue.toString().padStart(2, '0')}")
        check(folder.isDirectory || folder.mkdirs()) { "Cartella scanner non disponibile" }
        check(dir.isDirectory || dir.mkdirs()) { "Cartella bozze non disponibile" }
        val file = File(folder, "GE360-$id.pdf")
        val temp = File(folder, "GE360-$id.part")
        val draft = Draft(id, file.absolutePath, type, jobsiteId, jobsiteCode, jobsiteTitle, System.currentTimeMillis())
        val marker = AtomicFile(File(dir, "$id.json"))
        try {
            app.contentResolver.openInputStream(uri).use { input ->
                requireNotNull(input) { "Flusso PDF non leggibile" }
                temp.outputStream().use { out ->
                    val buffer = ByteArray(64 * 1024)
                    var size = 0L
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        size += count
                        require(size <= ScanQualityPolicy.MAX_PDF_BYTES) { "PDF superiore a 100 MB" }
                        out.write(buffer, 0, count)
                    }
                    out.fd.sync()
                }
            }
            val header = temp.inputStream().use { input ->
                val bytes = ByteArray(5)
                runCatching { java.io.DataInputStream(input).readFully(bytes) }.isSuccess &&
                    bytes.contentEquals("%PDF-".toByteArray(Charsets.US_ASCII))
            }
            require(header && temp.length() > 5) { "File PDF non valido" }
            // Publish marker first: it is never offered until the complete PDF exists.
            val stream = marker.startWrite()
            try {
                stream.write(JSONObject().apply {
                    put("id", id); put("pdf", file.absolutePath); put("type", type)
                    put("job", jobsiteId); put("code", jobsiteCode); put("title", jobsiteTitle)
                    put("created", draft.createdAt)
                }.toString().toByteArray(Charsets.UTF_8))
                marker.finishWrite(stream)
            } catch (e: Exception) { marker.failWrite(stream); throw e }
            check(temp.renameTo(file)) { "Impossibile completare il PDF" }
            return draft
        } catch (e: Exception) {
            marker.delete()
            temp.delete()
            file.delete()
            throw e
        }
    }
    fun list(scope: String): List<Draft> = dir.listFiles().orEmpty().filter { it.extension == "json" }
        .mapNotNull { marker ->
            runCatching {
                val json = JSONObject(AtomicFile(marker).readFully().toString(Charsets.UTF_8))
                val id = json.getString("id")
                require(ScanQualityPolicy.validId(id) && marker.name == "$id.json")
                val file = File(json.getString("pdf")).canonicalFile
                val scanner = File(app.filesDir, "scanner").canonicalFile
                require(file.path.startsWith(scanner.path + File.separator) && file.name == "GE360-$id.pdf" && file.isFile)
                Draft(id, file.path, json.optString("type"), json.optString("job"), json.optString("code"),
                    json.optString("title"), json.optLong("created"))
            }.getOrNull()
        }.filter { ScanQualityPolicy.visibleInScope(scope, it.jobsiteId) }.sortedByDescending { it.createdAt }

    /** Marker removal only, after the canonical document row exists. */
    fun complete(draft: Draft) {
        require(ScanQualityPolicy.validId(draft.id))
        AtomicFile(File(dir, "${draft.id}.json")).delete()
    }
    /** Discard only an enumerated pending PDF, and only if there is no archived UUID. */
    fun discard(draft: Draft, archived: Boolean) {
        require(ScanQualityPolicy.validId(draft.id))
        if (!archived) {
            val current = list("").firstOrNull { it.id == draft.id } ?: return
            check(File(current.pdfPath).delete()) { "Impossibile eliminare la bozza" }
        }
        complete(draft)
    }
}
