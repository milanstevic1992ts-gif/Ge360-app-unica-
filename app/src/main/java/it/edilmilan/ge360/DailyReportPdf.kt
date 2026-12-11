package it.edilmilan.ge360

import android.graphics.Paint
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import it.edilmilan.ge360.giornata.DailyReport
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import java.io.OutputStream

/** Native Android PDF export to a user-selected URI; no storage permission or APK. */
internal object DailyReportPdf {
    fun write(report:DailyReport,output:OutputStream) {
        val doc=PdfDocument()
        try {
            val ink=TextPaint(Paint.ANTI_ALIAS_FLAG).apply{color=Ge360Brand.PrintText;textSize=11f}
            val head=Paint(Paint.ANTI_ALIAS_FLAG).apply{color=Ge360Brand.PrintHeading;textSize=16f;isFakeBoldText=true}
            val content=buildString{
                appendLine(report.jobsiteCode+" · "+report.jobsiteTitle)
                appendLine("Data: "+report.workDate+" · "+if(report.closed)"Chiuso dall'operatore" else "Bozza / aperto")
                listOf("Lavorazioni" to report.doneToday,"Prossimi passi e rinvii" to report.nextSteps,
                    "Impedimenti" to report.issues,"Materiali" to report.materialsNeeded,
                    "Note / personale / riferimenti" to report.notes).forEach{(label,value)->
                    appendLine();appendLine(label.uppercase());appendLine(value.ifBlank{"Non compilato"})
                }
            }
            val layout=StaticLayout.Builder.obtain(content,0,content.length,ink,515)
                .setAlignment(Layout.Alignment.ALIGN_NORMAL).setIncludePad(false).build()
            var start=0;var number=1
            while(start<layout.lineCount) {
                val top=layout.getLineTop(start)
                var end=start+1
                while(end<layout.lineCount && layout.getLineBottom(end)-top<=722)end++
                val bottom=layout.getLineBottom(end-1)
                val page=doc.startPage(PdfDocument.PageInfo.Builder(595,842,number).create())
                val canvas=page.canvas
                canvas.drawColor(Ge360Brand.PrintPaper)
                canvas.drawText("GE360 · Rapportino giornaliero",40f,40f,head)
                canvas.save();canvas.clipRect(40f,62f,555f,62f+(bottom-top).toFloat())
                canvas.translate(40f,62f-top);layout.draw(canvas);canvas.restore()
                canvas.drawText("Pagina "+number,40f,815f,ink)
                doc.finishPage(page)
                start=end;number++
            }
            doc.writeTo(output)
        } finally { doc.close() }
    }
}
