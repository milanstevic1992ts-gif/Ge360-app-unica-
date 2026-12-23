package it.edilmilan.ge360.preventivi

import android.content.Context
import java.io.File
import java.util.UUID

/**
 * The exact PDF given to the client, one for each estimate: the last one handed over.
 * The preview files are deleted after a day; this copy waits for the server, which keeps every version.
 */
object SentEstimatePdfs {
    private const val FOLDER = "estimate_sent"
    private val uuid = Regex("^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$")

    fun root(context: Context): File = File(context.filesDir, FOLDER)

    /** Never stops the sending: a missing copy only means that the archive on the server does not get it. */
    internal fun keep(context: Context, estimateId: String, prepared: PreparedEstimatePdf): Boolean =
        !prepared.content.draft && keep(root(context), estimateId, prepared.file)

    internal fun keep(root: File, estimateId: String, pdf: File): Boolean = runCatching {
        require(uuid.matches(estimateId) && pdf.length() > 0)
        check(root.isDirectory || root.mkdirs())
        val partial = File(root, "${UUID.randomUUID()}.tmp")
        try {
            pdf.copyTo(partial)
            check(partial.renameTo(File(root, "$estimateId.pdf")))
        } finally { partial.delete() }
        true
    }.getOrDefault(false)

    /** Estimate identifier and its PDF. */
    fun all(root: File): Map<String, File> = root.listFiles().orEmpty()
        .filter { it.isFile && it.extension == "pdf" && uuid.matches(it.nameWithoutExtension) }
        .associateBy { it.nameWithoutExtension }
}
