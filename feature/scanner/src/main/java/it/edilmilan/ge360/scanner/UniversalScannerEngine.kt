package it.edilmilan.ge360.scanner

import android.graphics.Bitmap
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.google.android.gms.tasks.Tasks
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException

/** Called on a worker only. Render the canonical PDF one page at a time; no bitmap is retained in the Activity. */
internal object UniversalScannerEngine {
    fun read(file: File, cancelled: () -> Boolean, progress: (Int, Int) -> Unit): ScanQualityPolicy.Report {
        val pages = mutableListOf<ScanQualityPolicy.Page>()
        var count = 0
        var error: String? = null
        try {
            val fd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
            val renderer = try { PdfRenderer(fd) } catch (e: Exception) { fd.close(); throw e }
            renderer.use { pdf ->
                    count = pdf.pageCount
                    val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
                    try {
                        for (index in 0 until minOf(count, ScanQualityPolicy.MAX_OCR_PAGES)) {
                            if (cancelled()) { error = "Lettura interrotta"; break }
                            progress(index + 1, count)
                            var bitmap: Bitmap? = null
                            var handedOff = false
                            try {
                                pdf.openPage(index).use { page ->
                                    val (w, h) = ScanQualityPolicy.renderSize(page.width, page.height)
                                    bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                                    bitmap!!.eraseColor(Ge360Brand.PrintPaper)
                                    page.render(bitmap!!, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                                }
                                val image = bitmap!!
                                val task = recognizer.process(InputImage.fromBitmap(image, 0))
                                // Keep the bitmap valid even if the bounded wait expires.
                                task.addOnCompleteListener(java.util.concurrent.Executor { it.run() }) { image.recycle() }
                                handedOff = true
                                val text = Tasks.await(task, 30, TimeUnit.SECONDS).text
                                pages += ScanQualityPolicy.page(index, text)
                            } catch (_: TimeoutException) {
                                pages += ScanQualityPolicy.page(index, null)
                                error = "Tempo OCR esaurito"
                                break
                            } catch (_: Exception) {
                                pages += ScanQualityPolicy.page(index, null)
                            } finally {
                                if (!handedOff) bitmap?.recycle()
                            }
                        }
                    } finally { recognizer.close() }
            }
        } catch (e: Exception) { error = e.message ?: "PDF non leggibile" }
        return ScanQualityPolicy.Report(count, pages.toList(), error)
    }
}
