package it.edilmilan.ge360.preventivi

import android.content.Context
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import android.graphics.Paint
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.core.content.FileProvider
import java.io.File
import java.security.MessageDigest
import java.util.UUID

/** Dedicated provider exposes only the generated estimate cache, not agreement evidence. */
class EstimatePdfFileProvider : FileProvider()

internal data class PreparedEstimatePdf(val file: File, val content: EstimatePdfContent, val hash: String)

internal object EstimatePdfRenderer {
    private const val WIDTH = 595
    private const val HEIGHT = 842
    private const val LEFT = 44
    private const val TOP = 100
    private const val BOTTOM = 786
    private const val MAX_PAGES = 100
    private const val FOLDER = "estimate_pdf_express"

    /**
     * Con il preventivo disponibile genera il formato ufficiale EDIL MILAN STEVIC
     * (capitolato, quadro economico con IVA, condizioni, firma, QR e pianta 2D del
     * rilievo collegato). Se qualcosa va storto ripiega sul PDF Express testuale,
     * così il preventivo si può sempre inviare.
     */
    fun prepare(context: Context, content: EstimatePdfContent, record: EstimateRecord? = null, photos: List<android.graphics.Bitmap> = emptyList()): PreparedEstimatePdf {
        val folder = File(context.cacheDir, FOLDER)
        check(folder.isDirectory || folder.mkdirs()) { "Cache PDF non disponibile" }
        val cutoff = System.currentTimeMillis() - 24 * 60 * 60 * 1000L
        folder.listFiles()?.filter { it.isFile && it.name.endsWith(".pdf") && it.lastModified() < cutoff }
            ?.forEach { runCatching { it.delete() } }
        if (record != null) {
            val premium = File(folder, "${UUID.randomUUID()}-${content.filename}")
            val done = runCatching {
                EstimatePremiumPdf.render(context, record, content, EstimatePlanBridge.read(context, record), premium, photos)
                check(premium.length() > 0) { "PDF vuoto" }
            }
            if (done.isSuccess) return PreparedEstimatePdf(premium, content, hash(premium))
            premium.delete()
            if (photos.isNotEmpty()) error("Foto non inserite. Riprova con altre immagini.")
            android.util.Log.w("GE360", "PDF preventivo: formato ufficiale non disponibile, uso il PDF Express", done.exceptionOrNull())
        }
        // Unique directory is not necessary: a random prefix ensures no overwrite.
        val file = File(folder, "${UUID.randomUUID()}-${content.filename}")
        val paint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = Ge360Brand.PrintText
            textSize = 11.5f
            typeface = Typeface.create("sans-serif", Typeface.NORMAL)
        }
        val layout = StaticLayout.Builder.obtain(content.body, 0, content.body.length, paint, WIDTH - LEFT * 2)
            .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false)
            .setLineSpacing(3f, 1f).setBreakStrategy(Layout.BREAK_STRATEGY_SIMPLE).build()
        val document = PdfDocument()
        try {
            var line = 0
            var pageNumber = 0
            while (line < layout.lineCount) {
                check(++pageNumber <= MAX_PAGES) { "PDF troppo lungo" }
                val start = layout.getLineTop(line)
                var end = line + 1
                while (end < layout.lineCount && layout.getLineBottom(end) - start <= BOTTOM - TOP) end++
                val bottom = layout.getLineBottom(end - 1)
                check(bottom - start <= BOTTOM - TOP) { "Riga troppo alta" }
                val page = document.startPage(PdfDocument.PageInfo.Builder(WIDTH, HEIGHT, pageNumber).create())
                try {
                    val canvas = page.canvas
                    val header = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = Ge360Brand.PrintHeading
                        typeface = Typeface.create("sans-serif", Typeface.BOLD)
                        textSize = 18f
                    }
                    canvas.drawText("EDIL MILAN STEVIC", LEFT.toFloat(), 43f, header)
                    header.textSize = 11f
                    if (content.draft) header.color = Ge360Brand.PrintDraft
                    canvas.drawText(content.heading, LEFT.toFloat(), 64f, header)
                    header.color = Ge360Brand.PrintAccent
                    canvas.drawRect(LEFT.toFloat(), 77f, (WIDTH - LEFT).toFloat(), 79f, header)
                    canvas.save()
                    canvas.clipRect(LEFT.toFloat(), TOP.toFloat(), (WIDTH - LEFT).toFloat(), (TOP + bottom - start).toFloat())
                    canvas.translate(LEFT.toFloat(), (TOP - start).toFloat())
                    layout.draw(canvas)
                    canvas.restore()
                    header.color = Ge360Brand.PrintSecondary
                    header.textSize = 10f
                    header.typeface = Typeface.DEFAULT
                    canvas.drawText("GE360 · Documento preventivo", LEFT.toFloat(), 813f, header)
                    header.textAlign = Paint.Align.RIGHT
                    canvas.drawText("Pagina $pageNumber", (WIDTH - LEFT).toFloat(), 813f, header)
                } finally { document.finishPage(page) }
                line = end
            }
            file.outputStream().use { document.writeTo(it) }
            check(file.length() > 0) { "PDF vuoto" }
            return PreparedEstimatePdf(file, content, hash(file))
        } catch (error: Throwable) {
            file.delete()
            throw error
        } finally { document.close() }
    }

    fun hash(file: File): String {
        val digest = MessageDigest.getInstance("SHA-256")
        file.inputStream().use { stream ->
            val buffer = ByteArray(8192)
            while (true) {
                val n = stream.read(buffer)
                if (n < 0) break
                digest.update(buffer, 0, n)
            }
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }
}

fun savedEstimatePdf(context: Context, record: EstimateRecord): File =
    EstimatePdfRenderer.prepare(context, EstimatePdfPolicy.content(record, false), record).file
