package it.edilmilan.ge360

import android.content.Context
import android.content.Intent
import android.graphics.*
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.TextPaint
import android.text.StaticLayout
import android.text.Layout
import android.widget.*
import androidx.core.content.FileProvider
import androidx.documentfile.provider.DocumentFile
import it.edilmilan.ge360.ClientDossierPlan.FileRef
import it.edilmilan.ge360.ClientDossierPlan.Folder
import it.edilmilan.ge360.clienti.ClientBackupManager
import it.edilmilan.ge360.core.common.ui.*
import it.edilmilan.ge360.galleria.GalleryPhases
import it.edilmilan.ge360.preventivi.savedEstimatePdf
import java.io.*
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

internal fun exportSheet(host: ClientFolderActivity, initial: ClosingData) = with(host) {
    geBottomSheet("Esporta dossier",initial.site.displayTitle()) { body, sheet ->
        fun choice(a: String,b: String): RadioButton {
            val group = RadioGroup(host)
            fun option(title: String) = RadioButton(host).apply {
                id = android.view.View.generateViewId()
                text = title
                minHeight = dp(GeTouch.MINIMUM)
                group.addView(this)
            }
            option(a).isChecked = true
            val second = option(b)
            body.addView(group)
            return second
        }
        val internalCopy = choice("Per il cliente · lavori, incassi e foto","Interno · include costi, margine e note")
        val zip = choice("PDF unico","ZIP con originali consentiti")
        val include = CheckBox(host).apply { text = "Ho verificato le foto da condividere con il cliente" }
        body.addView(include)
        body.addView(geSignatureText("Senza conferma, il dossier cliente non contiene foto. Controlla prima la galleria."))
        val warranty = geInput("Garanzie per il cliente (facoltativo)", false)
        body.addView(warranty)
        val tree = ClientBackupManager.configuredTree(host)
        fun start(drive: Boolean, preview: Boolean = false) {
            val privateCopy = internalCopy.isChecked
            val archive = zip.isChecked && !preview
            val terms = warranty.text.toString().trim()
            val photos = privateCopy || include.isChecked
            fun launch() {
                sheet.dismiss()
                val progress = geBottomSheet("Preparazione dossier") { list, _ ->
                    list.addView(ProgressBar(host))
                    list.addView(geSignatureText(if (drive) "Copia su Drive in corso…" else "Generazione in corso…"))
                }.apply { setCancelable(false); show() }
                geLoad({
                    val fresh = ClosingData(applicationContext,initial.id)
                    check(fresh.live.client?.ge360Id == initial.live.client?.ge360Id &&
                        (!photos || privateCopy || fresh.photos == initial.photos)) { "Dati aggiornati, riapri la cartella" }
                    DossierExport(applicationContext,fresh,privateCopy,photos,terms)
                        .write(archive,if (drive) requireNotNull(tree) else null)
                }) { result ->
                    if (!geIsAlive()) return@geLoad
                    progress.dismiss()
                    result.onFailure { alert(it.message ?: "Esportazione non riuscita") }.onSuccess { file ->
                        if (drive) alert("Copia completata nella cartella configurata")
                        else runCatching {
                            val uri = FileProvider.getUriForFile(host,"$packageName.preventivi.pdf",file)
                            val mime = if (archive) "application/zip" else "application/pdf"
                            val action = if (preview) Intent(Intent.ACTION_VIEW).setDataAndType(uri,mime)
                                else Intent(Intent.ACTION_SEND).setType(mime).putExtra(Intent.EXTRA_STREAM,uri)
                            action.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                            startActivity(Intent.createChooser(action,if (privateCopy) "Solo uso interno" else "Dossier cliente"))
                        }.onFailure { alert("Nessuna app disponibile per aprire il dossier") }
                    }
                }
            }
            if (privateCopy) GeSheetBuilder(host).setTitle("Solo uso interno")
                .setMessage("Contiene dati riservati. Non inviare al cliente. Continuare?")
                .setPositiveButton("Continua") { _, _ -> launch() }.setNegativeButton("Annulla",null).show()
            else launch()
        }
        body.addView(geSecondaryButton("Anteprima PDF") { start(false,true) })
        body.addView(gePrimaryButton("Condividi") { start(false) })
        if (tree != null) body.addView(geSecondaryButton("Copia su Drive") { start(true) })
    }.show()
    Unit
}

private class DossierExport(val ctx: Context, val data: ClosingData, val privateCopy: Boolean, val photos: Boolean, val terms: String) {
    val site = data.site
    val audience = if (privateCopy) "INTERNO RISERVATO" else "CLIENTE"
    val client = data.live.client?.fullName() ?: site.clientName.ifBlank { "Non disponibile" }
    val customer = ClientDossierPlan.safe("Cliente $client")
    val job = ClientDossierPlan.safe("${site.code} ${site.displayTitle()}")
    val root = "$customer/$job/"
    val temp = File(ctx.cacheDir,"estimate_pdf_express/${UUID.randomUUID()}")
    fun money(cents: Long?) = cents?.let(LiveRules::euro) ?: "Non disponibile"

    private fun plan(): ClientDossierPlan.Plan {
        val live = data.live
        val report = data.report
        val board = live.board
        val publicLines = buildList {
            add("LAVORI")
            val items = live.quote?.items.orEmpty().filter { it.included && !it.optional }
            if (items.isEmpty()) add("Elenco lavorazioni non disponibile")
            items.forEach { add(it.name) }
            live.changes.filter { it.accepted }.forEach { add(if (it.amount < 0) "Rimosso · ${it.title}" else "Extra · ${it.title}") }
            add("PAGAMENTI EFFETTUATI")
            addAll(data.payments().ifEmpty { listOf("Nessun incasso registrato") })
            add("GARANZIE")
            add(terms.ifBlank { "Non disponibili" })
        }
        val internalLines = buildList {
            add("CONSUNTIVO INTERNO")
            add("Preventivo ${money(board.quote)} · Extra ${money(board.extras.takeIf { board.quote != null })}")
            add("Incassato ${money(board.paid)} · Spese ${money(board.spent)}")
            add("Margine ${money(board.margin)} · ${report.percent?.let { "$it%" } ?: "Non disponibile"}")
            add("Saldo ${money(board.remaining)}")
            add("Giorni previsti ${report.planned ?: "n.d."} · registrati ${report.actual ?: "n.d."}")
            addAll(data.crew)
            add("SAL E DOCUMENTI")
            live.milestones.forEach { add("${it.title} · ${it.status} · ${it.dueDate}") }
            data.estimates.forEach { add("Preventivo ${it.number} · ${it.status}") }
            data.docs.forEach { add("${it.type} ${it.documentNumber} · ${it.supplier}") }
            data.firs.forEach { add("FIR ${it.firNumber} · ${it.status}") }
            data.attachments.forEach { add(it.title) }
            add("NOTE INTERNE")
            add(site.notes)
            data.notes.forEach { add(it.text) }
            data.memos.forEach { add(it.text) }
        }
        val files = buildList {
            if (photos) data.photos.forEach { image ->
                val folder = when (image.phase) {
                    GalleryPhases.BEFORE -> Folder.BEFORE
                    GalleryPhases.DURING -> Folder.DURING
                    GalleryPhases.AFTER -> Folder.AFTER
                    else -> Folder.DOC
                }
                add(FileRef(folder,image.localUri,image.fileName))
            }
            data.docs.forEach { add(FileRef(Folder.DOC,it.pdfPath,it.type)) }
            data.attachments.forEach { add(FileRef(Folder.DOC,it.filePath,it.title)) }
        }
        return ClientDossierPlan.select(privateCopy,publicLines,internalLines,files)
    }

    private fun render(file: File, plan: ClientDossierPlan.Plan) {
        val pdf = PdfDocument()
        try {
            val ink = TextPaint(Paint.ANTI_ALIAS_FLAG).apply { textSize = 13f; color = Ge360Brand.PrintText }
            var number = 0
            fun page(): PdfDocument.Page {
                val p = pdf.startPage(PdfDocument.PageInfo.Builder(595,842,++number).create())
                val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                    color = Ge360Brand.PrintHeading
                    textSize = 16f
                    isFakeBoldText = true
                }
                p.canvas.drawText("EDIL MILAN STEVIC",44f,43f,paint)
                paint.color = Ge360Brand.PrintAccent
                p.canvas.drawRect(44f,61f,551f,64f,paint)
                paint.textSize = 11f
                paint.color = if (privateCopy) Ge360Brand.PrintDraft else Ge360Brand.PrintSecondary
                p.canvas.drawText("DOSSIER CANTIERE   /   $audience     ·     $number",44f,811f,paint)
                return p
            }
            var current = page()
            try {
                var y = 93
                fun next() { pdf.finishPage(current); current = page(); y = 93 }
                fun text(value: String, size: Float = 13f, bold: Boolean = false) {
                    if (value.isBlank()) return
                    ink.textSize = size
                    ink.isFakeBoldText = bold
                    val layout = StaticLayout.Builder.obtain(value,0,value.length,ink,507)
                        .setAlignment(Layout.Alignment.ALIGN_NORMAL).build()
                    for (i in 0 until layout.lineCount) {
                        val h = layout.getLineBottom(i) - layout.getLineTop(i)
                        if (y + h > 777) next()
                        val canvas = current.canvas
                        canvas.save()
                        canvas.clipRect(44,y,551,y+h)
                        canvas.translate(44f,(y-layout.getLineTop(i)).toFloat())
                        layout.draw(canvas)
                        canvas.restore()
                        y += h
                    }
                    y += 9
                }
                text("Dossier cantiere",32f,true)
                text(audience,16f,true)
                text(site.displayTitle(),22f,true)
                text(client,18f)
                text(site.address.ifBlank { "Indirizzo non disponibile" })
                text(site.code)
                text("Inizio: ${data.report.start ?: "non disponibile"}   Fine: ${data.report.end ?: "non disponibile"}")
                for (folder in listOf(Folder.BEFORE,Folder.AFTER)) {
                    val ref = plan.files.firstOrNull { it.folder == folder } ?: continue
                    val photo = ctx.scaledPhoto(ref.uri,1080) ?: error("Foto non leggibile")
                    if (y > 555) next()
                    text(if (folder == Folder.BEFORE) "Prima" else "Dopo",14f,true)
                    val scale = minOf(507f/photo.width,178f/photo.height)
                    current.canvas.drawBitmap(photo,null,RectF(44f,y.toFloat(),44f+scale*photo.width,y+scale*photo.height),null)
                    y += 191
                }
                next()
                plan.lines.forEach { text(it,13f,it == it.uppercase() && it.length < 45) }
            } finally { pdf.finishPage(current) }
            file.outputStream().use { pdf.writeTo(it) }
        } finally { pdf.close() }
    }

    private fun original(ref: FileRef): InputStream {
        if (ref.uri.startsWith("content://")) {
            require(data.photos.any { it.localUri == ref.uri })
            return requireNotNull(ctx.contentResolver.openInputStream(Uri.parse(ref.uri)))
        }
        val file = File(ref.uri).canonicalFile
        require(privateCopy && listOf(File(ctx.filesDir,"scanner"),it.edilmilan.ge360.scanner.ToolWarrantyArchive.root(ctx))
            .any { folder -> file.path.startsWith(folder.canonicalPath + File.separator) })
        return file.inputStream()
    }

    private fun zip(file: File, pdf: File, plan: ClientDossierPlan.Plan) {
        ZipOutputStream(file.outputStream().buffered()).use { out ->
            fun entry(path: String, write: (OutputStream) -> Unit) {
                out.putNextEntry(ZipEntry(root + path))
                write(out)
                out.closeEntry()
            }
            fun copy(path: String, source: File) = entry(path) { dest -> source.inputStream().use { it.copyTo(dest) } }
            copy("Dossier.pdf",pdf)
            Folder.entries.filter { privateCopy || it.photo }.forEach { entry(it.path + "/") {} }
            if (privateCopy) {
                data.estimates.forEachIndexed { index, estimate ->
                    val folder = if (data.live.changes.any { it.id == estimate.ge360Id }) Folder.EXTRA else Folder.QUOTE
                    copy("${folder.path}/${index+1}-${ClientDossierPlan.safe(estimate.number)}.pdf",
                        savedEstimatePdf(ctx,estimate))
                }
                entry("02 Extra/Rettifiche.txt") { stream ->
                    stream.write(data.live.changes.joinToString("\n") { "${it.title} · ${it.detail} · ${money(it.amount)}" }.toByteArray())
                }
                entry("03 Pagamenti/Incassi.txt") { it.write(data.payments().joinToString("\n").toByteArray()) }
            }
            plan.files.forEachIndexed { index, ref ->
                val ext = if (ref.uri.startsWith("content://")) {
                    val photo = data.photos.first { it.localUri == ref.uri }
                    android.webkit.MimeTypeMap.getSingleton().getExtensionFromMimeType(photo.mimeType)
                        ?.takeIf { it.matches(Regex("[a-zA-Z0-9]+")) } ?: "bin"
                } else "pdf"
                val name = "${index+1}-${ClientDossierPlan.safe(ref.label)}.$ext"
                entry("${ref.folder.path}/$name") { dest -> original(ref).use { check(it.copyTo(dest) > 0) } }
            }
        }
    }

    fun write(archive: Boolean, drive: Uri?): File {
        val plan = plan()
        val cache = temp.parentFile!!
        cache.listFiles()?.filter { it.isDirectory && it.name.length == 36 &&
            it.lastModified() < System.currentTimeMillis() - 86400000L }?.forEach { it.deleteRecursively() }
        check(temp.mkdirs())
        try {
            val pdf = File(temp,"Dossier-$audience.pdf")
            render(pdf,plan)
            val output = if (archive) File(temp,"Dossier-$audience.zip").also { zip(it,pdf,plan) } else pdf
            if (drive != null) {
                fun DocumentFile.folder(name: String) = requireNotNull(findFile(name) ?: createDirectory(name))
                val target = requireNotNull(DocumentFile.fromTreeUri(ctx,drive)).folder(customer).folder(job)
                val mime = if (archive) "application/zip" else "application/pdf"
                val remote = requireNotNull(target.createFile(mime,"${System.currentTimeMillis()}-${output.name}"))
                try {
                    requireNotNull(ctx.contentResolver.openOutputStream(remote.uri)).use { sink ->
                        output.inputStream().use { check(it.copyTo(sink) == output.length()) }
                    }
                } catch (e: Exception) { remote.delete(); throw e }
            }
            return output
        } catch (e: Exception) {
            temp.deleteRecursively()
            throw e
        }
    }
}
