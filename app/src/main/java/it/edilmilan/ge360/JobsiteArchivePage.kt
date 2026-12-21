package it.edilmilan.ge360

import android.content.Context
import android.widget.LinearLayout
import androidx.core.widget.doAfterTextChanged
import it.edilmilan.ge360.JobsiteToday.Item
import it.edilmilan.ge360.attrezzi.MaterialEvidenceActivityV13
import it.edilmilan.ge360.attrezzi.MaterialsActivity
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.centrocantiere.JobsiteArchiveActivity
import it.edilmilan.ge360.centrocantiere.JobsiteArchiveCategories
import it.edilmilan.ge360.centrocantiere.JobsiteArchiveStore
import it.edilmilan.ge360.centrocantiere.JobsiteMemoTypes
import it.edilmilan.ge360.centrocantiere.JobsiteTodoActivity
import it.edilmilan.ge360.centrocantiere.JobsiteWorkflowStore
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.clienti.ClientRecord
import it.edilmilan.ge360.clienti.ClientStore
import it.edilmilan.ge360.core.common.JobsiteFlow
import it.edilmilan.ge360.core.common.ui.*
import it.edilmilan.ge360.galleria.GalleryActivity
import it.edilmilan.ge360.galleria.GalleryStore
import it.edilmilan.ge360.scanner.DocumentStore
import it.edilmilan.ge360.scanner.FirActivity
import it.edilmilan.ge360.scanner.FirStore
import it.edilmilan.ge360.scanner.ScannerActivity
import java.time.Instant

internal data class JobsiteArchiveRead(val site: JobsiteRecord, val client: ClientRecord?, val items: List<Item>) {
    companion object {
        const val DOCUMENTS = "Documenti"
        const val FIR = "FIR"
        const val PHOTOS = "Foto"
        const val NOTES = "Appunti"
        const val MEMOS = "Accordi"
        const val PLANS = "Planimetrie"
        val KINDS = listOf(DOCUMENTS, FIR, PHOTOS, NOTES, MEMOS, PLANS)

        fun read(context: Context, id: String): JobsiteArchiveRead {
            val site = JobsiteStore(context).use { requireNotNull(it.getByGe360Id(id)) { "Cantiere non trovato" } }
            fun date(at: Long) = Instant.ofEpochMilli(at).atZone(SiteDayStore.ZONE).toLocalDate()
            val items = mutableListOf<Item>()
            DocumentStore(context).use { it.forJobsite(id) }.forEach { doc ->
                items += Item(doc.createdAt, DOCUMENTS, "${doc.type} ${doc.supplier}".trim(), listOf(doc.documentNumber,
                    LiveRules.date(doc.documentDate)?.format(liveDate) ?: doc.documentDate).filter { it.isNotBlank() }.joinToString(" · "), doc.ocrText, doc.ge360Id)
            }
            FirStore(context).use { it.forJobsite(id) }.forEach { fir ->
                items += Item(fir.createdAt, FIR, "FIR ${fir.firNumber}".trim(), listOf(fir.wasteDescription, fir.status.lowercase()).filter { it.isNotBlank() }.joinToString(" · "),
                    "${fir.eerCode} ${fir.transporter} ${fir.destinationPlant}", fir.ge360Id)
            }
            // Una riga per giorno e momento: cento foto non devono nascondere il resto.
            GalleryStore(context).use { it.list(id) }.groupBy { date(it.createdAt) to it.phase }.forEach { (group, photos) ->
                items += Item(photos.maxOf { it.createdAt }, PHOTOS, "${photos.size} foto · ${group.second.lowercase()}",
                    photos.map { it.note }.filter { it.isNotBlank() }.distinct().joinToString(", "), photos.joinToString(" ") { it.tags + " " + it.fileName })
            }
            JobsiteWorkflowStore(context).use { it.notes(id) }.forEach { items += Item(it.updatedAt, NOTES, it.text, if (it.pinned) "Importante" else "") }
            JobsiteArchiveStore(context).use { store ->
                store.files(id).forEach { file ->
                    val plan = file.category == JobsiteArchiveCategories.PLAN
                    items += Item(file.updatedAt, if (plan) PLANS else DOCUMENTS, file.title.ifBlank { if (plan) "Planimetria" else "Documento del cliente" }, file.note)
                }
                store.memos(id, JobsiteMemoTypes.CLIENT).forEach { items += Item(it.updatedAt, MEMOS, it.text, "Accordo con il cliente") }
                // Il testo riservato non si mostra qui: il telefono in cantiere lo guarda anche il cliente.
                store.memos(id, JobsiteMemoTypes.INTERNAL).forEach { items += Item(it.updatedAt, MEMOS, "Appunto riservato", "Aprilo dalla cartella cantiere") }
            }
            val client = ClientStore(context).use { store -> site.clientGe360Id.takeIf { it.isNotBlank() }?.let(store::getByGe360Id) }
            return JobsiteArchiveRead(site, client, items)
        }
    }
}

/** «Archivio»: una sola ricerca su documenti, FIR, foto, appunti, accordi e planimetrie. */
internal fun LiveJobsite.renderArchive(body: LinearLayout, data: JobsiteArchiveRead) = with(screen) {
    val site = data.site
    val everything = "Tutto"
    val list = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
    fun open(item: Item) = when {
        item.kind == JobsiteArchiveRead.DOCUMENTS && item.id.isNotBlank() ->
            openOn(site, ScannerActivity::class.java) { putExtra(ScannerActivity.EXTRA_OPEN_DOCUMENT_ID, item.id) }
        item.kind == JobsiteArchiveRead.FIR -> openOn(site, FirActivity::class.java) { putExtra(FirActivity.EXTRA_OPEN_FIR_ID, item.id) }
        item.kind == JobsiteArchiveRead.PHOTOS -> openOn(site, GalleryActivity::class.java)
        item.kind == JobsiteArchiveRead.NOTES -> JobsiteTodoActivity.open(this, site)
        else -> openOn(site, JobsiteArchiveActivity::class.java)
    }
    fun fill() {
        list.removeAllViews()
        val found = JobsiteToday.find(data.items, archiveKind, archiveQuery)
        val limit = if (archiveQuery.isBlank() && archiveKind == null) RECENT else MANY
        if (found.isEmpty()) list.addView(geStatusRow(if (data.items.isEmpty()) "Archivio vuoto" else "Nessun risultato",
            if (data.items.isEmpty()) "Scansiona un documento o scatta una foto" else "Prova con un'altra parola", ""))
        found.take(limit).forEach { item ->
            list.addView(geStatusRow(item.title, listOf(item.kind, stampText(item.at), item.detail).filter { it.isNotBlank() }.joinToString(" · "), "›") { open(item) })
        }
        if (found.size > limit) list.addView(geSignatureText("Altri ${found.size - limit}: cerca una parola per trovarli.", GeType.BODY))
    }
    body.addView(geSearchInput("Cerca documento, foto, appunto…").apply {
        setText(archiveQuery)
        setSelection(text.length)
        doAfterTextChanged { archiveQuery = it.toString(); fill() }
    })
    val present = JobsiteArchiveRead.KINDS.filter { kind -> data.items.any { it.kind == kind } }
    if (archiveKind !in present) archiveKind = null
    if (present.size > 1) body.addView(geFilterRow(listOf(everything) + present, archiveKind ?: everything) { archiveKind = it.takeIf { kind -> kind != everything }; fill() })
    body.addView(list)
    fill()
    body.addView(geActionBar(
        gePrimaryButton("Scansiona") { openOn(site, ScannerActivity::class.java) { putExtra(ScannerActivity.EXTRA_SCAN_NOW, true) } },
        geSecondaryButton("Foto") { openCamera(site) }))

    body.addView(geSectionLabel("Apri tutto"))
    fun count(kind: String) = data.items.count { it.kind == kind }
    body.addView(linkRow("Documenti e scanner", "DDT, fatture e scontrini", count(JobsiteArchiveRead.DOCUMENTS).toString()) { openOn(site, ScannerActivity::class.java) })
    body.addView(linkRow("FIR", "Formulari dei rifiuti", count(JobsiteArchiveRead.FIR).toString()) { openOn(site, FirActivity::class.java) })
    body.addView(linkRow("Galleria foto", "Prima, durante e dopo") { openOn(site, GalleryActivity::class.java) })
    body.addView(linkRow("Da fare e appunti", "Burocrazia, cose pratiche e note") { JobsiteTodoActivity.open(this, site) })
    body.addView(linkRow("Cartella cantiere", "Planimetrie, documenti del cliente, accordi e appunti riservati") { openOn(site, JobsiteArchiveActivity::class.java) })
    data.client?.let { person ->
        body.addView(linkRow("Cliente", person.fullName()) { JobsiteFlow.folder?.invoke(this, person.ge360Id) })
    }
    body.addView(linkRow("Magazzino materiali", "Carichi e consumi") { openOn(site, MaterialsActivity::class.java) })
    body.addView(linkRow("Prove di consegna materiali", "Documenti collegati ai materiali") { openOn(site, MaterialEvidenceActivityV13::class.java) })
}

private const val RECENT = 8
private const val MANY = 40
