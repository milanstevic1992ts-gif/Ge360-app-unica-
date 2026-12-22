package it.edilmilan.ge360.preventivi

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.min


/**
 * Formato ufficiale del preventivo EDIL MILAN STEVIC (dicembre 2026):
 * copertina, eventuale rilievo 2D, capitolato voce per voce con i riferimenti
 * normativi, quadro economico con IVA, condizioni, chiusura con firma e QR.
 *
 * Usa solo importi e testi già salvati nel preventivo: non ricalcola nulla.
 * Pagine A4 (595 × 842 pt), testo vettoriale.
 */
private typealias PageDraw = (Canvas, Int, Int) -> Unit

internal object EstimatePremiumPdf {

    private const val W = 595f
    private const val H = 842f
    private const val M = 48f
    private const val CW = W - 2 * M
    private const val HEADER_H = 88f
    private const val BODY_TOP = HEADER_H + 28f
    private const val BODY_BOTTOM = 782f
    private const val FOOT_Y = 798f
    private const val MAX_PAGES = 60

    private val BLU = Ge360Brand.PdfBlue
    private val BLU2 = Ge360Brand.PdfBlueSoft
    private val ORO = Ge360Brand.PdfGold
    private val ORO_T = Ge360Brand.PdfGoldText
    private val TESTO = Ge360Brand.PdfText
    private val SCURO = Ge360Brand.PdfInk
    private val GRIGIO = Ge360Brand.PdfGrey
    private val LINEA = Ge360Brand.PdfLine
    private val FONDO = Ge360Brand.PdfPanel
    private val BOZZA = Ge360Brand.PdfDraft

    private const val NOME = "EDIL MILAN STEVIC"
    private const val SOTTO = "Restauri & Costruzioni"
    private const val TAG = "RISTRUTTURAZIONI  •  IMPIANTI  •  FINITURE — TRIESTE"
    private const val PIEDE = "Ristrutturazioni · Impianti · Finiture — Trieste"
    private const val TELEFONO = "347 852 5176"
    private const val SITO = "triesteincostruzione.com"

    private val REGULAR: Typeface = Typeface.create("sans-serif", Typeface.NORMAL)
    private val BOLD: Typeface = Typeface.create("sans-serif", Typeface.BOLD)
    private val BLACK: Typeface = Typeface.create("sans-serif-black", Typeface.NORMAL)

    private class Block(val height: Float, val keepNext: Boolean = false, val draw: (Canvas, Float) -> Unit)

    private class Doc(
        val context: Context,
        val r: EstimateRecord,
        val content: EstimatePdfContent
    ) {
        val issued = Date(r.createdAt)
        val expires = Date(r.createdAt + r.validityDays.coerceAtLeast(1) * 86_400_000L)
        val taxable = r.finalTotal

        val number = r.number.ifBlank { "—" }
        val pages = mutableListOf<PageDraw>()
        var capitolatoPage = 0
        val usedNorms = mutableSetOf<String>()
        val logo: Bitmap? = bitmap(R.drawable.ems_pdf_logo)
        val codes = listOf(R.drawable.closing_wa, R.drawable.ems_pdf_qr_sito, R.drawable.closing_recensioni)
            .map { BitmapFactory.decodeResource(context.resources, it) }

        private fun bitmap(id: Int): Bitmap? = runCatching { BitmapFactory.decodeResource(context.resources, id) }.getOrNull()
        fun recycle() { logo?.recycle(); codes.forEach { it.recycle() } }
    }

    // ------------------------------------------------------------------ entry point

    @JvmOverloads
    fun render(context: Context, record: EstimateRecord, content: EstimatePdfContent, plans: List<EstimatePlanSnapshot>, out: File, photos: List<Bitmap> = emptyList()) {
        val d = Doc(context, record, content)
        try {
            d.pages.add { c: Canvas, n: Int, t: Int -> cover(c, d); footer(c, n, t) }
            coverDetails(d)
            // La planimetria c'è solo se al preventivo è collegato un rilievo misurato.
            for (plan in plans) plan.rooms.chunked(14).forEachIndexed { index, rows ->
                d.pages.add { c, n, t ->
                    planPage(c, d, plan, rows, index)
                    footer(c, n, t)
                }
            }
            capitolato(d)
            valueGuide(d, photos)
            quadro(d)
            condizioni(d)
            d.pages.add { c: Canvas, n: Int, t: Int -> closing(c, d); footer(c, n, t) }
            check(d.pages.size <= MAX_PAGES) { "Preventivo troppo lungo per il PDF" }
            val document = PdfDocument()
            try {
                d.pages.forEachIndexed { i, draw ->
                    val page = document.startPage(PdfDocument.PageInfo.Builder(W.toInt(), H.toInt(), i + 1).create())
                    try {
                        page.canvas.drawColor(Ge360Brand.PdfPaper)
                        draw(page.canvas, i + 1, d.pages.size)
                    } finally { document.finishPage(page) }
                }
                out.outputStream().use { document.writeTo(it) }
            } finally { document.close() }
            if (!EstimateClosingLinks.attach(out)) android.util.Log.w("GE360", "PDF con soli QR, formato link non supportato")
        } finally { d.recycle() }
    }

    // ------------------------------------------------------------------ text helpers

    private fun tp(size: Float, face: Typeface, color: Int, spacing: Float = 0f) =
        TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = size; typeface = face; this.color = color; letterSpacing = spacing }

    private fun fill(color: Int) = Paint(Paint.ANTI_ALIAS_FLAG).apply { this.color = color; style = Paint.Style.FILL }

    private fun stroke(color: Int, width: Float) = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        this.color = color; style = Paint.Style.STROKE; strokeWidth = width
    }

    private fun sl(text: CharSequence, paint: TextPaint, width: Float, mult: Float = 1.0f,
                   align: Layout.Alignment = Layout.Alignment.ALIGN_NORMAL): StaticLayout =
        StaticLayout.Builder.obtain(text, 0, text.length, paint, width.toInt().coerceAtLeast(1))
            .setAlignment(align).setIncludePad(false).setLineSpacing(0f, mult).build()

    private fun Canvas.layout(l: Layout, x: Float, y: Float) { save(); translate(x, y); l.draw(this); restore() }

    /** `**grassetto**` → grassetto scuro. */
    private fun rich(src: String): CharSequence {
        val out = SpannableStringBuilder()
        src.split("**").forEachIndexed { i, part ->
            val start = out.length
            out.append(part)
            if (i % 2 == 1 && part.isNotEmpty()) {
                out.setSpan(StyleSpan(Typeface.BOLD), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                out.setSpan(ForegroundColorSpan(SCURO), start, out.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
            }
        }
        return out
    }

    private fun labelled(label: String, text: String, labelColor: Int): CharSequence = SpannableStringBuilder().apply {
        append(label)
        setSpan(StyleSpan(Typeface.BOLD), 0, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        setSpan(ForegroundColorSpan(labelColor), 0, label.length, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        append("   ").append(text)
    }

    private fun euro(v: Double) = String.format(Locale.ITALY, "€ %,.2f", v)
    private fun num(v: Double) = String.format(Locale.ITALY, "%.2f", v)
    private fun pct(v: Double) = if (v % 1.0 == 0.0) v.toInt().toString() else String.format(Locale.ITALY, "%.1f", v)

    private fun dateLong(d: Date) = SimpleDateFormat("d MMMM yyyy", Locale.ITALY).format(d)
    private fun dateShort(d: Date) = SimpleDateFormat("dd / MM / yyyy", Locale.ITALY).format(d)
    private fun dateSlash(d: Date) = SimpleDateFormat("dd/MM/yyyy", Locale.ITALY).format(d)
    private fun two(n: Int) = n.toString().padStart(2, '0')

    // ------------------------------------------------------------------ shared page parts

    private fun footer(c: Canvas, n: Int, total: Int) {
        c.drawLine(M, FOOT_Y, W - M, FOOT_Y, stroke(LINEA, 0.8f))
        val y = FOOT_Y + 13f
        c.drawText(NOME, M, y, tp(7.4f, BLACK, BLU, 0.02f))
        c.drawText(PIEDE, W / 2, y, tp(7.4f, REGULAR, GRIGIO).apply { textAlign = Paint.Align.CENTER })
        c.drawText("${two(n)} / ${two(total)}", W - M, y, tp(7.4f, BLACK, BLU).apply { textAlign = Paint.Align.RIGHT })
    }

    private fun header(c: Canvas, d: Doc, label: String) {
        c.drawRect(0f, 0f, W, HEADER_H, fill(BLU))
        c.drawRect(0f, 0f, 6f, HEADER_H, fill(ORO))
        c.drawText(NOME, M, 42f, tp(14.5f, BLACK, Ge360Brand.PdfPaper, 0.01f))
        c.drawText("$SOTTO · $TAG", M, 58f, tp(7.4f, REGULAR, Ge360Brand.PdfOnBlue, 0.03f))
        val right = W - M
        c.drawText(label, right, 38f, tp(7.8f, BLACK, Ge360Brand.PdfPaper, 0.04f).apply { textAlign = Paint.Align.RIGHT })
        c.drawText("Preventivo n. ${d.number} · ${dateShort(d.issued)}", right, 52f,
            tp(7.4f, REGULAR, Ge360Brand.PdfOnBlue).apply { textAlign = Paint.Align.RIGHT })
        if (d.content.draft) c.drawText(d.content.heading, right, 68f, tp(7.6f, BLACK, ORO).apply { textAlign = Paint.Align.RIGHT })
    }

    private fun brand(c: Canvas, d: Doc, y: Float) {
        d.logo?.let { c.drawBitmap(it, null, RectF(M, y, M + 88f, y + 88f), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG)) }
        val x = M + 108f
        c.drawText(NOME, x, y + 38f, tp(23f, BLACK, BLU))
        c.drawText(SOTTO, x, y + 56f, tp(12f, BOLD, BLU2))
        c.drawText(TAG, x, y + 72f, tp(7.4f, REGULAR, GRIGIO, 0.06f))
    }

    private fun topBar(c: Canvas) {
        c.drawRect(0f, 0f, W, 10f, fill(BLU))
        c.drawRect(0f, 0f, W * 0.34f, 10f, fill(ORO))
    }

    /** Box blu con importo complessivo e badge oro. Restituisce l'altezza. */
    private fun priceBox(c: Canvas, d: Doc, y: Float, badge: String): Float {
        val h = 64f
        c.drawRoundRect(RectF(M, y, W - M, y + h), 9f, 9f, fill(BLU))
        c.drawText("IMPORTO COMPLESSIVO", M + 17f, y + 22f, tp(7.4f, BOLD, Ge360Brand.PdfPaper, 0.04f))
        val amount = if (SimpleEstimatePricing.pendingItems(d.r).isEmpty()) "${euro(d.taxable)} + IVA" else "Importo da definire"
        val paint = tp(23f, BLACK, Ge360Brand.PdfPaper)
        paint.textSize *= min(1f, 290f / paint.measureText(amount))
        c.drawText(amount, M + 17f, y + 50f, paint)

        val bp = tp(10f, BLACK, BLU, 0.02f)
        val bw = bp.measureText(badge) + 38f
        val by = y + h / 2 - 15f
        c.drawRoundRect(RectF(W - M - 17f - bw, by, W - M - 17f, by + 30f), 6f, 6f, fill(ORO))
        c.drawText(badge, W - M - 17f - bw + 19f, by + 18.5f, bp)
        return h
    }

    // ------------------------------------------------------------------ 1. copertina

    private fun coverIcon(c: Canvas, index: Int, x: Float, y: Float) {
        c.save()
        c.translate(x + 14f, y + 15f)
        c.drawCircle(0f, 0f, 14f, fill(FONDO))
        val line = stroke(BLU, 1.5f).apply { strokeJoin = Paint.Join.ROUND }
        val gold = stroke(ORO_T, 1.8f)
        val shape = Path()
        when (index) {
            0 -> {
                shape.moveTo(0f, -9f); shape.lineTo(7f, -6f)
                shape.quadTo(8f, 5f, 0f, 9f); shape.quadTo(-8f, 5f, -7f, -6f); shape.close()
                c.drawLines(floatArrayOf(-4f, 0f, -1f, 3f, -1f, 3f, 4f, -3f), gold)
            }
            1 -> {
                shape.moveTo(-9f, -4f); shape.lineTo(0f, -8f); shape.lineTo(9f, -4f); shape.lineTo(0f, 0f); shape.close()
                for (offset in listOf(0f, 4f))
                    c.drawLines(floatArrayOf(-9f, offset, 0f, offset + 4f, 0f, offset + 4f, 9f, offset), if (offset == 0f) gold else line)
            }
            2 -> {
                c.drawRoundRect(RectF(-9f, -5f, 9f, 7f), 2f, 2f, line)
                c.drawLine(-4f, -7f, 4f, -7f, line)
                c.drawCircle(0f, 1f, 3.5f, gold)
            }
            else -> {
                shape.moveTo(-10f, 0f); shape.lineTo(0f, -9f); shape.lineTo(10f, 0f)
                shape.moveTo(-7f, -2f); shape.lineTo(-7f, 7f); shape.lineTo(7f, 7f); shape.lineTo(7f, -2f)
                c.drawRect(-2f, 1f, 2f, 7f, gold)
            }
        }
        c.drawPath(shape, line)
        c.restore()
    }

    private fun cover(c: Canvas, d: Doc) {
        val r = d.r
        topBar(c)
        brand(c, d, 30f)
        var y = 143f
        if (d.content.draft) {
            val p = tp(8.6f, BLACK, Ge360Brand.PdfPaper, 0.03f)
            val left = W - M - p.measureText(d.content.heading) - 22f
            c.drawRoundRect(RectF(left, y - 14f, W - M, y + 6f), 4f, 4f, fill(BOZZA))
            c.drawText(d.content.heading, left + 11f, y, p)
        }
        c.drawText("PROPOSTA TECNICO-ECONOMICA", M, y, tp(8f, BOLD, ORO_T, 0.05f))
        val title = coverTitle(r)
        y += 9f
        c.layout(title, M, y)
        y += title.height + 18f
        c.drawRect(M, y - 11f, M + 3f, y + 3f, fill(ORO))
        c.drawText(EstimateValueGuide.coverLine(r), M + 10f, y, tp(12f, BOLD, BLU2))
        y += 10f
        coverDescription(r)?.let {
            c.layout(it, M, y)
            y += it.height + 4f
        }
        y += 10f
        // dati del preventivo
        val place = EstimateParty.workPlace(r).ifBlank { "Da definire" }
        val cells = listOf(
            "PREVENTIVO N." to d.number, "DATA EMISSIONE" to dateLong(d.issued),
            "CLIENTE" to r.clientName.ifBlank { "Da definire" }, "INDIRIZZO CANTIERE" to place,
            "VALIDITÀ" to "Fino al ${dateLong(d.expires)}", "REFERENTE" to "Milan Stevic"
        )
        val rowH = 38f
        val box = RectF(M, y, W - M, y + rowH * 3 + 8f)
        c.drawRoundRect(box, 11f, 11f, fill(Ge360Brand.PdfPaper))
        c.drawRoundRect(box, 11f, 11f, stroke(LINEA, 2f))
        val colW = (CW - 28f) / 2
        cells.forEachIndexed { i, (k, v) ->
            val col = i % 2; val row = i / 2
            val cx = M + 14f + col * (colW + 14f)
            val cy = y + 4f + row * rowH
            if (row > 0) c.drawLine(M + 14f, cy, W - M - 14f, cy, stroke(LINEA, 1f))
            c.drawText(k, cx, cy + 15f, tp(6.6f, BOLD, BLU2, 0.05f))
            val value = TextUtilsShim.ellipsize(v, tp(10.2f, BOLD, SCURO), colW - 4f)
            c.drawText(value, cx, cy + 30f, tp(10.2f, BOLD, SCURO))
        }
        c.drawLine(M + 14f + colW + 7f, y + 10f, M + 14f + colW + 7f, y + rowH * 3 - 2f, stroke(LINEA, 1f))
        val benefits = listOf(
            "A regola d’arte" to "Seguiamo le norme UNI applicabili e le istruzioni dei produttori.",
            "Materiali professionali" to if (r.materialsClient.isNotBlank())
                "Distinguiamo le tue forniture da quelle comprese nell’offerta."
                else "Scegliamo i prodotti in base al supporto e all’ambiente.",
            "Foto delle lavorazioni" to "Su richiesta, concordiamo quali fasi fotografare prima di coprirle.",
            "Rispetto degli ambienti" to "Organizziamo il lavoro tenendo conto dei passaggi e delle superfici da preservare."
        )
        val start = box.bottom + (590f - box.bottom - 135f) / 2
        c.drawText("Perché scegliere Edil Milan Stevic", M, start + 13f, tp(15f, BLACK, BLU))
        benefits.forEachIndexed { i, (heading, detail) ->
            val x = M + (i % 2) * 256f
            val top = start + 28f + (i / 2) * 55f
            coverIcon(c, i, x, top)
            c.drawText(heading, x + 36f, top + 10f, tp(11f, BOLD, BLU))
            c.layout(sl(detail, tp(9.4f, REGULAR, TESTO), 206f, 1.06f), x + 36f, top + 15f)
        }
        y = 590f
        y += priceBox(c, d, y, "NESSUN ANTICIPO")
        val width = CW / 3
        val labels = listOf("Al 40% dei lavori verificati", "All’80% dei lavori verificati", "Alla consegna")
        EstimatePaymentPlan.rates(r).forEachIndexed { i, rate ->
            val x = M + width * i
            if (i > 0) c.drawLine(x, y + 10f, x, y + 52f, stroke(LINEA, 1f))
            val center = x + width / 2
            val paint = tp(11f, BLACK, BLU).apply { textAlign = Paint.Align.CENTER }
            val amount = "${rate.percent}%  ·  ${rate.price}"
            paint.textSize *= min(1f, (width - 10f) / paint.measureText(amount))
            c.drawText(amount, center, y + 23f, paint)
            c.drawText(labels[i], center, y + 41f, tp(9.4f, REGULAR, TESTO).apply { textAlign = Paint.Align.CENTER })
        }
        c.drawText("Il valore di un lavoro si misura anche negli anni dopo la consegna.", W / 2, 730f,
            tp(10.6f, BOLD, BLU2).apply { textAlign = Paint.Align.CENTER })
        y = 748f
        c.drawLine(M, y, W - M, y, stroke(LINEA, 1f))
        c.drawText("CONTATTO DIRETTO", M, y + 18f, tp(7.4f, BOLD, BLU2, 0.05f))
        c.drawText("Milan Stevic  ·  $TELEFONO", M, y + 33f, tp(9f, BOLD, SCURO))
        c.drawText(SITO, W - M, y + 33f, tp(8f, REGULAR, BLU2).apply { textAlign = Paint.Align.RIGHT })
    }

    // ------------------------------------------------------------------ flow pages (capitolato, quadro, condizioni)

    private fun titleOf(r: EstimateRecord) = r.title.ifBlank { r.workType }.ifBlank { "Preventivo lavori" }
    private fun coverTitle(r: EstimateRecord): StaticLayout {
        val title = sl(titleOf(r), tp(26f, BLACK, BLU), CW, 1.05f)
        return if (title.height <= 70) title else sl("Preventivo lavori", tp(26f, BLACK, BLU), CW)
    }

    private fun coverDescription(r: EstimateRecord): StaticLayout? {
        if (r.generalDescription.isBlank()) return null
        val sub = sl(rich(r.generalDescription.trim()), tp(11f, REGULAR, GRIGIO), CW, 1.25f)
        return if (sub.height <= 32) sub else sl("Descrizione completa nelle pagine seguenti.", tp(11f, REGULAR, GRIGIO), CW)
    }

    private fun coverDetails(d: Doc) {
        val r = d.r
        val details = mutableListOf<Block>()
        if (coverTitle(r).text.toString() != titleOf(r)) details += paragraphBlock(titleOf(r))
        val paint = tp(10.2f, BOLD, SCURO)
        for ((key, value) in listOf("Cliente" to r.clientName, "Indirizzo cantiere" to EstimateParty.workPlace(r))) {
            if (paint.measureText(value) > (CW - 28f) / 2 - 4f || value.lines().size > 1)
                details += paragraphBlock("**$key:** $value")
        }
        if (r.generalDescription.isNotBlank() &&
            sl(rich(r.generalDescription.trim()), tp(11f, REGULAR, GRIGIO), CW, 1.25f).height > 32)
            details += paragraphBlock(r.generalDescription)
        if (details.isNotEmpty()) flow(d, { "OGGETTO" }, "PREVENTIVO", "Descrizione dell’intervento", null, details)
    }

    // Suddivisione sulle righe effettive del carattere di stampa, inclusi accenti e grassetti.
    private fun textBlocks(layout: Layout, x: Float, limit: Int = 380): List<Block> {
        return EstimatePageBreaks.ranges(layout.lineCount, limit, layout::getLineTop, layout::getLineBottom).map { lines ->
            val top = layout.getLineTop(lines.first)
            val height = (layout.getLineBottom(lines.last) - top).toFloat()
            Block(height) { c, y ->
                c.save()
                c.clipRect(x, y, x + layout.width, y + height)
                c.layout(layout, x, y - top)
                c.restore()
            }
        }
    }

    /**
     * Impagina i blocchi su una o più pagine interne con testata. La prima pagina
     * porta occhiello, titolo e introduzione; le successive "(segue)".
     */
    private fun flow(d: Doc, label: (Int) -> String, kicker: String, title: String, intro: String?, blocks: List<Block>,
                     gap: Float = 18f) {
        var index = 0
        var first = true
        while (index < blocks.size || first) {
            val pageTitle = if (first) title else "$title (segue)"
            val titleL = sl(pageTitle, tp(20f, BLACK, BLU), CW, 1.05f)
            check(titleL.height <= 140) { "Titolo troppo lungo per il formato ufficiale" }
            val introL = if (first && !intro.isNullOrBlank()) sl(rich(intro), tp(9.2f, REGULAR, GRIGIO), CW, 1.4f) else null
            var top = BODY_TOP + 10f + 8f + titleL.height + (introL?.let { 11f + it.height } ?: 0f) + 30f
            val pageBlocks = mutableListOf<Pair<Block, Float>>()
            while (index < blocks.size) {
                val b = blocks[index]
                val fits = top + b.height <= BODY_BOTTOM
                // Titoli di capitolo, di voce e di fase restano attaccati al testo che segue.
                var chain = b.height
                var last = index
                while (blocks[last].keepNext && last + 1 < blocks.size) chain += gap + blocks[++last].height
                val orphan = last > index && top + chain > BODY_BOTTOM && chain <= 420f
                if ((!fits || orphan) && pageBlocks.isNotEmpty()) break
                check(fits) { "Blocco fuori pagina" }
                pageBlocks += b to top
                top += b.height + gap
                index++
            }
            val pageLabel = label(d.pages.size)
            val k = kicker
            d.pages.add { c: Canvas, n: Int, t: Int ->
                header(c, d, pageLabel)
                var y = BODY_TOP + 10f
                c.drawText(k, M, y, tp(7.8f, BOLD, BLU2, 0.05f))
                y += 8f
                c.layout(titleL, M, y); y += titleL.height
                introL?.let { y += 11f; c.layout(it, M, y); y += it.height }
                y += 16f
                c.drawRect(M, y, W - M, y + 1.5f, fill(ORO))
                pageBlocks.forEach { (b, at) -> b.draw(c, at) }
                footer(c, n, t)
            }
            first = false
            check(d.pages.size <= MAX_PAGES) { "Preventivo troppo lungo per il PDF" }
        }
    }

    // ------------------------------------------------------------------ 2. capitolato

    private fun capitolato(d: Doc) {
        val label = { _: Int -> "CAPITOLATO LAVORI / ${two(++d.capitolatoPage)}" }
        val chapters = EstimateChapters.of(d.r)
        if (chapters.isEmpty()) {
            flow(d, label, "LAVORAZIONI E RIFERIMENTI", "Lavorazioni", null, paragraphBlock("Nessuna voce inserita.", GRIGIO))
            return
        }
        val blocks = mutableListOf<Block>()
        if (chapters.size > 2) blocks += overview(chapters)
        for (chapter in chapters) {
            if (chapters.size > 1) blocks += chapterBlock(chapter.title)
            chapter.works.forEach { blocks += faseBlocks(d, it) }
        }
        technicalNote(d)?.let { blocks += it }
        flow(d, label, "LAVORAZIONI E RIFERIMENTI", chapters.singleOrNull()?.title ?: "Capitolato dei lavori",
            "Ogni lavorazione riporta sotto il testo le disposizioni applicabili o le norme tecniche di riferimento, dove previste.",
            blocks, gap = 7f)
    }

    /** Colpo d'occhio sui lavori di ogni ambiente, prima del dettaglio. */
    private fun overview(chapters: List<EstimateChapters.Chapter>): List<Block> =
        listOf(headingBlock("I lavori in ogni ambiente")) + chapters.flatMap { chapter ->
            paragraphBlock("**${chapter.title}:** " + chapter.works.joinToString(", ") { work ->
                RoomLump.workNames(work.item).ifBlank { work.item.name.trim() }
            } + ".")
        }

    private fun chapterBlock(title: String): Block {
        val text = sl(title, tp(15f, BLACK, BLU), CW - 24f, 1.05f)
        return Block(text.height + 24f, true) { c, y ->
            c.drawRoundRect(RectF(M, y + 8f, W - M, y + text.height + 22f), 5f, 5f, fill(FONDO))
            c.drawRect(M, y + 8f, M + 4f, y + text.height + 22f, fill(ORO))
            c.layout(text, M + 14f, y + 15f)
        }
    }

    private fun faseBlocks(d: Doc, work: EstimateChapters.Work): List<Block> {
        val item = work.item
        val parts = mutableListOf<Block>()
        val heading = sl("${two(work.number)}   ${work.title}", tp(12f, BOLD, BLU), CW, 1.12f)
        parts += textBlocks(heading, M, 120).map { Block(it.height, true, it.draw) }
        work.sameAs?.let {
            return parts + descriptionBlocks(listOf(EstimateDescriptionParts.Line(
                "Si esegue come descritto alla voce ${two(it)}, con gli stessi criteri e riferimenti.")))
        }
        val description = EstimateDescriptionParts.of(item)
        parts += descriptionBlocks(description.lines.ifEmpty { listOf(EstimateDescriptionParts.Line(defaultLine(item))) })
        val norm = EstimateNorms.forItem(item)
        // I riferimenti scritti nella voce valgono più di quelli dedotti dal nome: una sola nota, senza doppioni.
        val references = description.references.ifBlank { norm?.text.orEmpty() }
        if (references.isNotBlank()) {
            d.usedNorms += EstimateNorms.keysFor(item)
            val label = if (description.references.isNotBlank()) "Riferimenti tecnici, ove applicabili" else norm!!.label
            val note = sl(labelled(label.uppercase(Locale.ITALY), references, ORO_T),
                tp(9f, REGULAR, GRIGIO), CW - 32f, 1.3f)
            // La nota resta nella stessa pagina dell'ultima riga del testo.
            parts[parts.lastIndex] = parts.last().let { Block(it.height, true, it.draw) }
            parts += Block(note.height + 18f) { c, y ->
                c.drawRoundRect(RectF(M, y, W - M, y + note.height + 16f), 4f, 4f, fill(FONDO))
                c.drawRect(M, y, M + 3f, y + note.height + 16f, fill(ORO))
                c.layout(note, M + 14f, y + 8f)
            }
        }
        return parts
    }

    private fun descriptionBlocks(lines: List<EstimateDescriptionParts.Line>): List<Block> = lines.flatMap { line ->
        if (line.heading) textBlocks(sl(line.text, tp(10.8f, BOLD, BLU), CW - 8f, 1.2f), M + 8f, 120)
            .map { Block(it.height + 1f, true, it.draw) }
        else textBlocks(sl(rich(line.text), tp(10.5f, REGULAR, TESTO), CW - 19f, 1.3f), M + 19f, 320).mapIndexed { i, part ->
            Block(part.height + 2f) { c, y ->
                if (i == 0) c.drawCircle(M + 8f, y + 6f, 2f, fill(ORO))
                part.draw(c, y)
            }
        }
    }

    private fun defaultLine(item: EstimateItem): String =
        if (item.unit in listOf("corpo", "forfait") || item.priceMode == "body") "Lavorazione eseguita a corpo, come descritta in sopralluogo."
        else if (item.quantity <= 0.0) "Quantità da definire."
        else "Quantità prevista: ${num(item.quantity)} ${item.unit}."

    private fun technicalNote(d: Doc): Block? {
        val notes = mutableListOf<String>()
        if (d.usedNorms.any { it in EstimateNorms.UNI_KEYS }) notes += "i riferimenti UNI/EN sono criteri tecnici di esecuzione, non dichiarazioni di certificazione."
        if (d.usedNorms.any { it == "controsoffitto" || it == "cartongesso" })
            notes += "Le lastre H2 offrono maggiore resistenza all'umidità ambientale ma non sostituiscono un sistema impermeabilizzante nelle aree esposte all'acqua."
        if (notes.isEmpty()) return null
        val l = sl(rich("**Nota tecnica:** " + notes.joinToString(" ")), tp(9f, REGULAR, GRIGIO), CW, 1.4f)
        return Block(l.height + 9f) { c, y -> c.drawLine(M, y, W - M, y, stroke(LINEA, 1f)); c.layout(l, M, y + 8f) }
    }

    private fun paragraphBlock(text: String, color: Int = TESTO, size: Float = 10f): List<Block> =
        textBlocks(sl(rich(text), tp(size, REGULAR, color), CW, 1.3f), M)


    private fun headingBlock(text: String): Block = Block(20f, true) { c, y ->
        c.drawText(text.uppercase(Locale.ITALY), M, y + 17f, tp(8.4f, BLACK, BLU, 0.04f))
    }

    // ------------------------------------------------------------------ 3. quadro economico

    private fun valueGuide(d: Doc, photos: List<Bitmap>) {
        // Quattro riquadri stanno in una pagina con l'impegno finale.
        val (supplies, trades) = EstimateValueGuide.highlights(d.r).partition { it.title == "Forniture" }
        val points = trades.take(4 - supplies.size) + supplies
        if (points.isEmpty()) return
        val blocks = mutableListOf<Block>()
        if (photos.isNotEmpty()) blocks += Block(132f, true) { c, y ->
            val w = (CW - 8f * (photos.size - 1)) / photos.size
            photos.forEachIndexed { index, photo ->
                val x = M + index * (w + 8f)
                val scale = min(w / photo.width, 112f / photo.height)
                val dx = (w - photo.width * scale) / 2
                val dy = (112f - photo.height * scale) / 2
                c.drawRect(x, y, x + w, y + 112f, fill(FONDO))
                c.drawBitmap(photo, null, RectF(x + dx, y + dy, x + w - dx, y + 112f - dy), Paint(Paint.FILTER_BITMAP_FLAG))
            }
            c.drawText("ESEMPI DI LAVORAZIONE  /  EDIL MILAN STEVIC", M, y + 126f, tp(8f, BOLD, BLU2, 0.04f))
        }
        points.forEachIndexed { index, point ->
            val title = sl(point.offered, tp(12f, BLACK, BLU), CW - 30f, 1.1f)
            val risk = sl(point.risk, tp(10.5f, REGULAR, TESTO), CW - 30f, 1.2f)
            val detail = sl(point.care, tp(10f, BOLD, BLU2), CW - 30f, 1.2f)
            val proof = sl("Da documentare, se concordato — " + point.proof +
                if (point.reference.isBlank()) "" else "  ·  " + point.reference, tp(8.7f, REGULAR, TESTO), CW - 30f, 1.2f)
            val h = 37f + title.height + risk.height + detail.height + proof.height
            blocks += Block(h, index == points.lastIndex) { c, y ->
                c.drawRoundRect(RectF(M, y, W - M, y + h), 7f, 7f, fill(FONDO))
                c.drawRect(M, y + 10f, M + 3f, y + 11f + title.height, fill(ORO))
                var top = y + 10f
                for (line in listOf(title, risk, detail, proof)) {
                    c.layout(line, M + 15f, top)
                    top += line.height + 5f
                }
            }
        }
        val promise = sl(EstimateValueGuide.PROMISE, tp(10.5f, BOLD, Ge360Brand.PdfPaper), CW - 30f, 1.2f)
        blocks += Block(promise.height + 24f) { c, y ->
            c.drawRoundRect(RectF(M, y, W - M, y + promise.height + 24f), 7f, 7f, fill(BLU))
            c.layout(promise, M + 15f, y + 12f)
        }
        flow(d, { "IL VALORE DEI LAVORI" }, "EDIL MILAN STEVIC", EstimateValueGuide.TITLE,
            EstimateValueGuide.intro(d.r, points.first()), blocks, gap = 6f)
    }

    private fun quadro(d: Doc) {
        val r = d.r
        val blocks = mutableListOf<Block>()
        blocks += Block(64f) { c, y -> priceBox(c, d, y, "0 € DI ANTICIPO") }
        val adjustments = mutableListOf<Pair<String, String>>()
        if (r.discountValue != 0.0 || r.surchargeValue != 0.0 || r.rounding != 0.0) {
            adjustments += "Totale lavorazioni" to euro(r.subtotal)
            if (r.discountValue != 0.0) adjustments += "Sconto" to (if (r.discountType == "percent") "${pct(r.discountValue)}%" else "− ${euro(r.discountValue)}")
            if (r.surchargeValue != 0.0) adjustments += "Maggiorazione" to (if (r.surchargeType == "percent") "${pct(r.surchargeValue)}%" else euro(r.surchargeValue))
            if (r.rounding != 0.0) adjustments += "Arrotondamento" to euro(r.rounding)
        }
        if (adjustments.isNotEmpty()) blocks += Block(adjustments.size * 16f) { c, y ->
            adjustments.forEachIndexed { i, (k, v) ->
                val yy = y + i * 16f + 11f
                c.drawText(k, M + 4f, yy, tp(8.2f, REGULAR, TESTO))
                c.drawText(v, W - M - 4f, yy, tp(8.2f, BOLD, SCURO).apply { textAlign = Paint.Align.RIGHT })
            }
        }

        blocks += Block(10f, true) { c, y -> c.drawText("PAGAMENTI COLLEGATI ALL'AVANZAMENTO", M, y + 9f, tp(7.8f, BLACK, BLU2, 0.04f)) }
        EstimatePaymentPlan.rates(r).forEachIndexed { i, rate ->
            val k = listOf("PRIMO AVANZAMENTO", "SECONDO AVANZAMENTO", "SALDO ALLA CONSEGNA")[i]
            val textL = sl(rate.condition, tp(10f, REGULAR, TESTO), CW - 71f, 1.25f)
            val h = 58f + textL.height + 12f
            blocks += Block(h) { c, y ->
                c.drawCircle(M + 10.5f, y + 14f, 10.5f, fill(ORO))
                c.drawText("${i + 1}", M + 10.5f, y + 17.5f, tp(9f, BLACK, BLU).apply { textAlign = Paint.Align.CENTER })
                val box = RectF(M + 31f, y, W - M, y + h)
                c.drawRoundRect(box, 11f, 11f, fill(Ge360Brand.PdfPaper))
                c.drawRoundRect(box, 11f, 11f, stroke(LINEA, 2f))
                c.drawText(k, box.left + 20f, y + 22f, tp(8.8f, BOLD, BLU, 0.02f))
                c.drawText("${rate.percent}%", box.right - 20f, y + 22f, tp(12f, BLACK, BLU2).apply { textAlign = Paint.Align.RIGHT })
                c.drawText(rate.price, box.left + 20f, y + 46f, tp(17f, BLACK, BLU))

                c.layout(textL, box.left + 20f, y + 56f)
            }
        }
        val promise = sl(rich("**Nessun anticipo.** Le fasi sono indicative. Contano il valore dei lavori verificati e la consegna finale. Eventuali extra saranno concordati per iscritto prima dell’esecuzione."),
            tp(8.2f, REGULAR, TESTO), CW - 40f, 1.4f)
        blocks += Block(promise.height + 44f) { c, y ->
            c.drawRoundRect(RectF(M, y, W - M, y + promise.height + 44f), 8f, 8f, fill(FONDO))
            c.drawText("IL NOSTRO IMPEGNO", M + 20f, y + 22f, tp(9f, BLACK, BLU, 0.03f))
            c.layout(promise, M + 20f, y + 30f)
        }
        val optional = r.items.filter { it.optional }
        if (optional.isNotEmpty()) {
            blocks += headingBlock("Opzioni facoltative — non comprese nel totale")
            optional.forEach { item ->
                val name = item.name + if (item.room.isNotBlank()) " — ${item.room}" else ""
                // Il totale di una voce facoltativa è zero per definizione nel calcolo del preventivo.
                val priced = item.copy(included = true, optional = false)
                val price = if (SimpleEstimatePricing.isToDefine(priced)) "da definire"
                    else "${euro(calculateItemTotal(priced, r.calculationVersion))} + IVA"
                val description = descriptionBlocks(EstimateDescriptionParts.of(item).lines)
                val heading = paragraphBlock("$name · **$price**")
                blocks += if (description.isEmpty()) heading else heading.map { Block(it.height, true, it.draw) }
                blocks += description
            }
        }
        flow(d, { "QUADRO ECONOMICO" }, "OFFERTA ECONOMICA", "Pagamenti in tre fasi",
            "Nessun versamento alla firma né prima dell'avvio: ogni pagamento è collegato al completamento di una fase di lavoro definita e verificabile.",
            blocks, gap = 9f)
    }

    // ------------------------------------------------------------------ 4. condizioni

    private fun condizioni(d: Doc) {
        val r = d.r
        val blocks = mutableListOf<Block>()
        fun section(title: String, paragraphs: List<String>) {
            val ps = paragraphs.map { it.trim() }.filter { it.isNotEmpty() }
            if (ps.isEmpty()) return
            blocks += headingBlock(title)
            ps.forEach { blocks += paragraphBlock(it) }
        }
        section("Note tecniche", listOf(
            "Le lavorazioni riguardano esclusivamente quanto espressamente descritto nel capitolato. Eventuali interventi ulteriori saranno valutati separatamente.",
            if (r.materialsIncluded.isNotBlank()) "**Materiali compresi:** ${r.materialsIncluded.trim()}" else "",
            if (r.materialsClient.isNotBlank()) "**Forniture a carico della committenza:** ${r.materialsClient.trim()}" else ""
        ))
        section("Esclusioni", listOf(
            r.exclusions,
            "Sono esclusi gli interventi idraulici, elettrici e le modifiche impiantistiche non espressamente inclusi nel capitolato e gli imprevisti nascosti emersi in corso d'opera (umidità, muffe, danni strutturali, tubazioni o tracce non visibili). Tali interventi saranno valutati e concordati separatamente, prima della loro esecuzione. Qualsiasi lavoro aggiuntivo dovrà essere autorizzato per iscritto."
        ))
        section("Validità dell'offerta", listOf(
            "Il presente preventivo è valido per ${r.validityDays} giorni dalla data di emissione, dal ${dateSlash(d.issued)} al ${dateSlash(d.expires)}. Trascorso tale termine, prezzi, disponibilità e condizioni potranno essere aggiornati prima dell'eventuale accettazione." +
                if (d.content.draft) " **Documento provvisorio: importi e lavorazioni da confermare prima dell'accettazione.**" else ""
        ))
        if (r.finalNotes.isNotBlank()) section("Note", listOf(r.finalNotes))
        section("Riservatezza e tutela del documento", listOf(
            "Il presente preventivo è redatto esclusivamente per la valutazione della committenza e per l'eventuale affidamento dei lavori all'impresa emittente.",
            "Resta ferma la libertà della committenza di richiedere e confrontare altre offerte; non è tuttavia autorizzata la riproduzione, cessione o trasmissione, totale o parziale, del presente documento a terzi artigiani, imprese o professionisti allo scopo di utilizzarne descrizioni, lavorazioni, struttura, prezzi o soluzioni tecniche come base per la formulazione di preventivi concorrenti.",
            "Qualsiasi utilizzo del documento diverso dalla finalità per cui è stato redatto dovrà essere preventivamente autorizzato per iscritto dall'impresa. Ogni uso improprio o non autorizzato sarà considerato utilizzo non consentito del preventivo; l'impresa si riserva di tutelare il proprio lavoro e i propri contenuti nelle forme consentite dalla legge."
        ))
        blocks += paragraphBlock("**Precisazioni economiche:** preventivo n. ${d.number}. Importo complessivo ${euro(d.taxable)} + IVA.")
        flow(d, { "CONDIZIONI DELL'OFFERTA" }, "CONDIZIONI E TUTELA", "Accordi chiari, fin dall'inizio",
            "Lavorazioni comprese, esclusioni, condizioni di validità e utilizzo della proposta commerciale.", blocks, gap = 7f)
    }

    // ------------------------------------------------------------------ 5. chiusura

    private fun closing(c: Canvas, d: Doc) {
        topBar(c)
        brand(c, d, 23f)
        c.drawText(EstimateValueGuide.closingTitle(d.r), M, 143f, tp(22f, BLACK, BLU))
        c.drawText("Prima di confrontare i totali, verifica cosa comprende ogni offerta.", M, 165f, tp(12f, BOLD, BLU2))
        c.drawRoundRect(RectF(M, 181f, W - M, 305f), 9f, 9f, fill(FONDO))
        EstimateValueGuide.questions(d.r).forEachIndexed { index, question ->
            val y = 201f + index * 23f
            c.drawText(two(index + 1), M + 15f, y, tp(10.5f, BLACK, BLU2))
            c.drawRect(M + 36f, y - 9f, M + 38f, y + 1f, fill(ORO))
            c.drawText(question, M + 48f, y, tp(10.5f, REGULAR, TESTO))
        }
        c.drawText("I nostri impegni", M, 330f, tp(15f, BLACK, BLU))
        c.drawText("Nessun anticipo. Due rate del 40% a lavori verificati e saldo del 20% alla consegna.",
            M, 349f, tp(10.5f, BOLD, BLU))
        c.drawText("Concordiamo gli extra per iscritto prima di eseguirli. Alla consegna verifichiamo insieme i lavori.",
            M, 366f, tp(10.3f, REGULAR, TESTO))
        c.drawLine(M, 380f, W - M, 380f, stroke(LINEA, 1f))
        c.drawText("Hai un dubbio? Parliamone prima di decidere.", M, 403f, tp(15f, BLACK, BLU))
        c.drawText("Scrivimi, visita il sito o leggi le parole di chi ci ha già affidato i lavori.", M, 423f, tp(10.8f, REGULAR, TESTO))
        val labels = listOf("WhatsApp", "Sito web", "Recensioni Google")
        val captions = listOf(TELEFONO, SITO, "Apri la scheda Google")
        with(EstimateClosingLinks) {
            labels.forEachIndexed { i, label ->
                val x = left(i).toFloat()
                val center = x + WIDTH / 2f
                val y = TOP.toFloat()
                c.drawRoundRect(RectF(x, y, x + WIDTH, BOTTOM.toFloat()), 8f, 8f, fill(BLU))
                c.drawText(label, center, y + 17f, tp(11f, BLACK, Ge360Brand.PdfPaper).apply { textAlign = Paint.Align.CENTER })
                c.drawBitmap(d.codes[i], null, RectF(center - 42f, y + 24f, center + 42f, y + 108f), null)
                c.drawText(captions[i], center, y + 123f, tp(9.4f, BOLD, ORO).apply { textAlign = Paint.Align.CENTER })
            }
        }
        c.drawText("Inquadra un codice o tocca il riquadro in un lettore PDF compatibile.", W / 2, 596f,
            tp(9.5f, REGULAR, BLU2).apply { textAlign = Paint.Align.CENTER })
        val box = RectF(M, 617f, W - M, 775f)
        c.drawRoundRect(box, 10f, 10f, stroke(LINEA, 1.5f))
        val heading = if (d.content.draft) d.content.heading else "PER ACCETTAZIONE"
        val hp = tp(10f, BLACK, if (d.content.draft) BOZZA else BLU)
        c.drawText(TextUtilsShim.ellipsize("$heading   ·   PREVENTIVO N. ${d.number}", hp, CW - 34f), M + 17f, 641f, hp)
        val amount = if (SimpleEstimatePricing.pendingItems(d.r).isEmpty()) "${euro(d.taxable)} + IVA" else "Importo da definire"
        c.drawText("$amount    ·    Valido fino al ${dateLong(d.expires)}", M + 17f, 662f, tp(11f, BOLD, BLU2))
        if (d.content.draft) {
            c.drawText("Bozza da verificare. Per la firma attendi la versione definitiva.", M + 17f, 698f, tp(11f, BOLD, TESTO))
            return
        }
        val declaration = "Il committente dichiara di aver letto e accettato il capitolato, il quadro economico e le condizioni dell’offerta."
        c.layout(sl(declaration, tp(10f, REGULAR, TESTO), CW - 34f, 1.2f), M + 17f, 674f)
        val sw = (CW - 68f) / 3
        listOf("LUOGO E DATA", "FIRMA DEL COMMITTENTE", "TIMBRO E FIRMA DELL’IMPRESA").forEachIndexed { i, label ->
            val x = M + 17f + i * (sw + 17f)
            c.drawLine(x, 749f, x + sw, 749f, stroke(GRIGIO, 0.8f))
            c.drawText(label, x, 763f, tp(7.7f, BOLD, BLU2))
        }
    }

    // ------------------------------------------------------------------ planimetria

    private class Shape(val room: EstimatePlanRoom, val pts: List<DoubleArray>, val walls: List<EstimatePlanWall>, val sign: Int, val manual: Boolean)

    private fun dir(d: Int): IntArray = when (((d % 360) + 360) % 360) {
        in 45..134 -> intArrayOf(0, 1)
        in 135..224 -> intArrayOf(-1, 0)
        in 225..314 -> intArrayOf(0, -1)
        else -> intArrayOf(1, 0)
    }

    private fun shapes(plan: EstimatePlanSnapshot): List<Shape> = plan.rooms.map { r ->
        if (r.hasWallProfile) {
            var x = 0.0; var y = 0.0
            val rel = mutableListOf(doubleArrayOf(0.0, 0.0))
            r.walls.forEach { w -> val v = dir(w.direction); x += v[0] * w.length; y += v[1] * w.length; rel += doubleArrayOf(x, y) }
            val minX = rel.minOf { it[0] }; val minY = rel.minOf { it[1] }
            var area = 0.0
            for (i in 0 until rel.size - 1) area += rel[i][0] * rel[i + 1][1] - rel[i + 1][0] * rel[i][1]
            Shape(r, rel.map { doubleArrayOf(r.x + it[0] - minX, r.y + it[1] - minY) }, r.walls, if (area < 0) -1 else 1, false)
        } else {
            val x0 = r.x; val y0 = r.y; val w = r.width; val h = r.height
            val pts = if (r.mode == EstimatePlanRoom.MODE_L && r.cutWidth > 0 && r.cutHeight > 0) {
                val cw = min(r.cutWidth, w); val ch = min(r.cutHeight, h)
                listOf(doubleArrayOf(x0, y0), doubleArrayOf(x0 + w, y0), doubleArrayOf(x0 + w, y0 + h - ch), doubleArrayOf(x0 + w - cw, y0 + h - ch),
                    doubleArrayOf(x0 + w - cw, y0 + h), doubleArrayOf(x0, y0 + h), doubleArrayOf(x0, y0))
            } else listOf(doubleArrayOf(x0, y0), doubleArrayOf(x0 + w, y0), doubleArrayOf(x0 + w, y0 + h), doubleArrayOf(x0, y0 + h), doubleArrayOf(x0, y0))
            Shape(r, pts, emptyList(), 1, r.mode == EstimatePlanRoom.MODE_MANUAL)
        }
    }

    private fun planPage(c: Canvas, d: Doc, plan: EstimatePlanSnapshot, rowsOnPage: List<EstimatePlanRoom>, index: Int) {
        header(c, d, "RILIEVO E PLANIMETRIA")
        var y = BODY_TOP + 10f
        c.drawText("RILIEVO IN SOPRALLUOGO", M, y, tp(7.8f, BOLD, BLU2, 0.05f)); y += 8f
        val fallback = "Planimetria dell'intervento"
        val title = sl(plan.title.ifBlank { fallback }, tp(20f, BLACK, BLU), CW, 1.05f)
            .let { if (it.height <= 70) it else sl(fallback, tp(20f, BLACK, BLU), CW, 1.05f) }
        c.layout(title, M, y); y += title.height + 11f
        val intro = sl("Planimetria 2D ricavata dal rilievo eseguito in cantiere: ambienti, misure delle pareti e posizione di porte e finestre.",
            tp(9.2f, REGULAR, GRIGIO), CW, 1.4f)
        c.layout(intro, M, y); y += intro.height + 14f
        c.drawLine(M, y, W - M, y, stroke(LINEA, 1f)); y += 14f
        val last = (index + 1) * 14 >= plan.rooms.size
        val rows = rowsOnPage.size + if (last && plan.rooms.size > 1) 1 else 0
        val tableH = 22f + rows * 19f
        val noteH = 22f
        val boxH = (BODY_BOTTOM - y - 14f - tableH - noteH).coerceIn(150f, 380f)
        val box = RectF(M, y, W - M, y + boxH)
        c.drawRoundRect(box, 8f, 8f, fill(Ge360Brand.PdfPlanPaper))
        c.drawRoundRect(box, 8f, 8f, stroke(LINEA, 1.5f))
        drawPlan(c, shapes(plan), RectF(box.left + 8f, box.top + 8f, box.right - 8f, box.bottom - 8f))
        y = box.bottom + 14f
        // tabella
        val cols = floatArrayOf(92f, 88f, 64f, 60f, 58f, 70f, 0f)
        cols[6] = CW - cols.take(6).sum()
        val heads = listOf("AMBIENTE", "FORMA", "PAVIMENTO M²", "SOFFITTO M²", "PARETI M²", "PERIMETRO ML", "ALTEZZA M")
        fun row(values: List<String>, yy: Float, headRow: Boolean, total: Boolean) {
            var x = M
            values.forEachIndexed { i, v ->
                val p = when {
                    headRow -> tp(6.4f, BLACK, BLU2, 0.04f)
                    total || i == 0 -> tp(7.8f, BOLD, BLU)
                    else -> tp(7.8f, REGULAR, TESTO)
                }
                val text = TextUtilsShim.ellipsize(v, p, cols[i] - 10f)
                if (i < 2) c.drawText(text, x + 6f, yy, p) else { p.textAlign = Paint.Align.RIGHT; c.drawText(text, x + cols[i] - 6f, yy, p) }
                x += cols[i]
            }
        }
        c.drawRect(M, y, W - M, y + 20f, fill(FONDO))
        row(heads, y + 13f, true, false); y += 20f
        rowsOnPage.forEach { r ->
            row(listOf(r.name, r.mode, num(r.floorM2), if (r.ceilingM2 > 0) num(r.ceilingM2) else "—", if (r.wallsM2 > 0) num(r.wallsM2) else "—",
                num(r.perimeterMl), if (r.roomHeight > 0) num(r.roomHeight) else "—"), y + 13f, false, false)
            y += 19f
            c.drawLine(M, y, W - M, y, stroke(LINEA, 0.8f))
        }
        if (last && plan.rooms.size > 1) {
            c.drawRect(M, y, W - M, y + 19f, fill(FONDO))
            row(listOf("Totale", "", num(plan.rooms.sumOf { it.floorM2 }), num(plan.rooms.sumOf { it.ceilingM2 }),
                num(plan.rooms.sumOf { it.wallsM2 }), num(plan.rooms.sumOf { it.perimeterMl }), ""), y + 13f, false, true)
            y += 19f
        }
        c.drawText("Superfici pareti al lordo: porte e finestre non vengono sottratte dai m². Disegno schematico, non in scala di stampa." +
                if (plan.rooms.any { room -> room.walls.any { it.open } }) " Tratteggio: lato senza muro." else "",
            M, y + 14f, tp(7f, REGULAR, GRIGIO))
    }

    private fun drawPlan(c: Canvas, shapes: List<Shape>, area: RectF) {
        val all = shapes.flatMap { it.pts }
        val mnX = all.minOf { it[0] }; val mxX = all.maxOf { it[0] }
        val mnY = all.minOf { it[1] }; val mxY = all.maxOf { it[1] }
        val pad = 30f
        val k = min((area.width() - 2 * pad) / max(mxX - mnX, 0.5).toFloat(), (area.height() - 2 * pad - 16f) / max(mxY - mnY, 0.5).toFloat())
        val ox = area.left + (area.width() - (mxX - mnX).toFloat() * k) / 2
        val oy = area.top + pad + ((area.height() - 2 * pad - 16f) - (mxY - mnY).toFloat() * k) / 2
        fun X(x: Double) = ox + (x - mnX).toFloat() * k
        fun Y(y: Double) = oy + (y - mnY).toFloat() * k
        val grid = stroke(Ge360Brand.PdfPlanGrid, 0.5f)
        var gx = ceil(mnX); while (gx <= mxX) { c.drawLine(X(gx), Y(mnY), X(gx), Y(mxY), grid); gx += 1.0 }
        var gy = ceil(mnY); while (gy <= mxY) { c.drawLine(X(mnX), Y(gy), X(mxX), Y(gy), grid); gy += 1.0 }
        fun path(s: Shape) = Path().apply {
            s.pts.forEachIndexed { i, p -> if (i == 0) moveTo(X(p[0]), Y(p[1])) else lineTo(X(p[0]), Y(p[1])) }
            close()
        }
        shapes.forEach { c.drawPath(path(it), fill(Ge360Brand.PdfPaper)) }
        val wall = stroke(BLU, 2.5f).apply { strokeJoin = Paint.Join.MITER }
        val dashed = stroke(BLU, 1.4f).apply { pathEffect = DashPathEffect(floatArrayOf(4.5f, 3f), 0f) }
        shapes.forEach { s ->
            if (s.walls.none { it.open }) c.drawPath(path(s), if (s.manual) dashed else wall)
            else s.walls.forEachIndexed { i, w ->
                val a = s.pts[i]; val b = s.pts[i + 1]
                c.drawLine(X(a[0]), Y(a[1]), X(b[0]), Y(b[1]), if (w.open) dashed else wall)
            }
        }
        val labels = mutableListOf<(Canvas) -> Unit>()
        val qp = tp(6.8f, REGULAR, GRIGIO).apply { textAlign = Paint.Align.CENTER }
        fun quota(a: DoubleArray, b: DoubleArray, nx: Int, ny: Int) {
            val len = hypot(b[0] - a[0], b[1] - a[1])
            if (len * k < 26f) return
            val mx = (X(a[0]) + X(b[0])) / 2 - nx * 9f
            val my = (Y(a[1]) + Y(b[1])) / 2 - ny * 9f
            val vertical = abs(b[0] - a[0]) < 1e-6
            val t = String.format(Locale.ITALY, "%.2f", len)
            labels.add { cv: Canvas ->
                cv.save()
                if (vertical) cv.rotate(-90f, mx, my)
                cv.drawText(t, mx, my + 2.4f, qp)
                cv.restore()
            }
        }
        val gap = stroke(Ge360Brand.PdfPaper, 4.5f)
        val win = stroke(BLU, 1f)
        val leaf = stroke(ORO, 1.3f)
        val arc = stroke(ORO, 0.9f).apply { pathEffect = DashPathEffect(floatArrayOf(2.2f, 1.7f), 0f) }
        shapes.forEach { s ->
            if (s.walls.isNotEmpty()) {
                s.walls.forEachIndexed { i, w ->
                    val a = s.pts[i]; val b = s.pts[i + 1]
                    val v = dir(w.direction)
                    val nx = if (s.sign > 0) -v[1] else v[1]
                    val ny = if (s.sign > 0) v[0] else -v[0]
                    quota(a, b, nx, ny)
                    w.openings.forEach opening@{ o ->
                        val s0 = max(0.0, o.offset); val s1 = min(w.length, s0 + o.width)
                        if (s1 <= s0) return@opening
                        val p0x = X(a[0] + v[0] * s0); val p0y = Y(a[1] + v[1] * s0)
                        val p1x = X(a[0] + v[0] * s1); val p1y = Y(a[1] + v[1] * s1)
                        c.drawLine(p0x, p0y, p1x, p1y, gap)
                        if (o.window) {
                            listOf(-1.3f, 1.3f).forEach { t -> c.drawLine(p0x + nx * t, p0y + ny * t, p1x + nx * t, p1y + ny * t, win) }
                        } else {
                            val hx = if (o.hingeAtEnd) p1x else p0x; val hy = if (o.hingeAtEnd) p1y else p0y
                            val fx = if (o.hingeAtEnd) p0x else p1x; val fy = if (o.hingeAtEnd) p0y else p1y
                            val wl = ((s1 - s0) * k).toFloat()
                            val ex = hx + nx * wl; val ey = hy + ny * wl
                            c.drawLine(hx, hy, ex, ey, leaf)
                            val start = Math.toDegrees(kotlin.math.atan2((ey - hy).toDouble(), (ex - hx).toDouble())).toFloat()
                            val end = Math.toDegrees(kotlin.math.atan2((fy - hy).toDouble(), (fx - hx).toDouble())).toFloat()
                            var sweep = end - start
                            while (sweep > 180f) sweep -= 360f
                            while (sweep < -180f) sweep += 360f
                            c.drawArc(RectF(hx - wl, hy - wl, hx + wl, hy + wl), start, sweep, false, arc)
                        }
                    }
                }
            } else {
                val q = s.pts
                quota(q[q.size - 2], q[q.size - 3], 0, -1)
                quota(q[q.size - 2], q[0], 1, 0)
            }
            val xs = s.pts.map { X(it[0]) }; val ys = s.pts.map { Y(it[1]) }
            val cx = (xs.minOrNull()!! + xs.maxOrNull()!!) / 2; val cy = (ys.minOrNull()!! + ys.maxOrNull()!!) / 2
            val name = s.room.name.ifBlank { "Ambiente" }
            val m2 = "${num(s.room.floorM2)} m²" + if (s.manual) " · schema" else ""
            labels.add { cv: Canvas ->
                cv.drawText(name, cx, cy - 2f, tp(8.4f, BOLD, BLU).apply { textAlign = Paint.Align.CENTER })
                cv.drawText(m2, cx, cy + 9f, tp(7f, REGULAR, GRIGIO).apply { textAlign = Paint.Align.CENTER })
            }
        }
        labels.forEach { it(c) }
        // scala 1 m
        val sy = area.bottom - 10f; val sx = area.left + 12f
        val sp = stroke(BLU, 1.6f)
        c.drawLine(sx, sy, sx + k, sy, sp)
        c.drawLine(sx, sy - 3f, sx, sy + 3f, stroke(BLU, 1f))
        c.drawLine(sx + k, sy - 3f, sx + k, sy + 3f, stroke(BLU, 1f))
        c.drawText("1 m", sx + k + 6f, sy + 2.5f, tp(6.8f, REGULAR, GRIGIO))
        c.drawText("Quote in metri", area.right - 12f, sy + 2.5f, tp(6.4f, REGULAR, GRIGIO).apply { textAlign = Paint.Align.RIGHT })
    }
}

/** Accorcia una riga singola con "…" se supera la larghezza. */
private object TextUtilsShim {
    fun ellipsize(text: String, paint: TextPaint, width: Float): String =
        android.text.TextUtils.ellipsize(text, paint, width, android.text.TextUtils.TruncateAt.END).toString()
}
