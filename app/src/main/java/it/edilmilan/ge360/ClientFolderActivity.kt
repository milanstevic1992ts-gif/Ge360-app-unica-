package it.edilmilan.ge360

import android.content.Context
import android.content.Intent
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Bundle
import android.widget.*
import androidx.core.content.FileProvider
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.clienti.ClientStore
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.core.common.JobsiteFlow
import it.edilmilan.ge360.core.common.economy.EconomicEngine
import it.edilmilan.ge360.core.common.ui.*
import it.edilmilan.ge360.galleria.*
import it.edilmilan.ge360.preventivi.savedEstimatePdf
import it.edilmilan.ge360.spese.FinanceType
import java.io.File

internal fun Context.scaledPhoto(path: String, edge: Int): android.graphics.Bitmap? {
    val uri = Uri.parse(path)
    require(uri.scheme == "content")
    val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    fun decode() = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it,null,options) }
    decode()
    options.inSampleSize = 1
    while (maxOf(options.outWidth, options.outHeight) / options.inSampleSize > edge) options.inSampleSize *= 2
    options.inJustDecodeBounds = false
    return decode()
}

internal fun ClosingData.payments() = live.receipts.values.filter { it.type == FinanceType.INCOME }.map {
    val method = it.note.substringAfterLast(" · ","").takeIf { value ->
        value in listOf("Bonifico","Contanti","Assegno")
    } ?: "Metodo non disponibile"
    "${it.date} · $method · ${LiveRules.euro(EconomicEngine.cents(it.amount))}"
}

class ClientFolderActivity : BaseGeActivity() {
    companion object {
        internal var export: ((ClientFolderActivity, ClosingData) -> Unit)? = null
        fun install() {
            JobsiteFlow.folder = { a, id ->
                a.startActivity(Intent(a,ClientFolderActivity::class.java).putExtra(Ge360Contracts.EXTRA_CLIENT_ID,id))
            }
        }
    }
    private val customer by lazy { intent.getStringExtra(Ge360Contracts.EXTRA_CLIENT_ID).orEmpty() }
    private lateinit var body: LinearLayout
    private var selected = ""
    private var generation = 0
    internal fun alert(message: String) = Toast.makeText(this,message,Toast.LENGTH_LONG).show()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        selected = savedInstanceState?.getString("selected").orEmpty()
    }
    override fun onSaveInstanceState(outState: Bundle) {
        outState.putString("selected",selected)
        super.onSaveInstanceState(outState)
    }
    override fun onResume() {
        super.onResume()
        refresh()
    }
    private fun refresh() {
        val token = ++generation
        val root = geScreen()
        root.addView(buildScreenHeader(this,"Cartella",onBack = { finish() }))
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(GeSpace.MD)
            setPadding(pad,pad,pad,pad)
        }
        root.addView(ScrollView(this).apply { addView(body) },LinearLayout.LayoutParams(-1,0,1f))
        setContentView(root)
        body.addView(ProgressBar(this))
        geLoad({
            require(customer.isNotBlank())
            val client = ClientStore(this).use { requireNotNull(it.getByGe360Id(customer)) }
            val sites = JobsiteStore(this).use { jobs -> jobs.list().filter {
                it.clientGe360Id == customer || it.clientGe360Id.isBlank() && it.clientId == client.id
            } }
            val job = sites.firstOrNull { it.ge360Id == selected } ?: sites.firstOrNull()
            Triple(client,sites,job?.let { ClosingData(this,it.ge360Id) })
        }) { result ->
            if (!geIsAlive() || token != generation) return@geLoad
            body.removeAllViews()
            result.onFailure { body.addView(geSignatureText("Cartella non disponibile · ${it.message}")) }
                .onSuccess { (client,sites,data) ->
                    body.addView(geSectionLabel(client.fullName()))
                    if (data == null) body.addView(geSignatureText("Nessun cantiere collegato"))
                    else {
                        selected = data.id
                        body.addView(geStatusRow(data.site.displayTitle(),"${data.site.code} · ${data.site.status}",
                            "Cantieri · ${sites.size} ›",GeTone.INFO) {
                            geBottomSheet("Scegli cantiere") { list, sheet ->
                                sites.forEach { site -> list.addView(geStatusRow(site.displayTitle(),site.code,site.status) {
                                    selected = site.ge360Id
                                    sheet.dismiss()
                                    refresh()
                                }) }
                            }.show()
                        })
                        display(data)
                    }
                }
        }
    }

    private fun pdf(file: File, provider: String) {
        runCatching {
            require(file.isFile)
            val uri = FileProvider.getUriForFile(this,"$packageName.$provider",file)
            startActivity(Intent(Intent.ACTION_VIEW).setDataAndType(uri,"application/pdf")
                .addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION))
        }.onFailure { alert("PDF non disponibile o lettore assente") }
    }

    private fun display(data: ClosingData) {
        fun group(title: String, rows: List<String>) {
            body.addView(geStatusRow(title,"${rows.size} voci","Apri ›") {
                geBottomSheet(title) { list, _ ->
                    rows.ifEmpty { listOf("Nessun dato disponibile") }.forEach { list.addView(geStatusRow(it)) }
                }.show()
            })
        }
        body.addView(geSectionLabel("Archivio offline"))
        body.addView(geStatusRow("Preventivi ed extra","PDF e rettifiche","Apri ›") {
            geBottomSheet("Preventivi ed extra") { list, _ ->
                data.estimates.forEach { quote ->
                    list.addView(geStatusRow(quote.title,quote.number,"PDF ›") {
                        geLoad({ savedEstimatePdf(applicationContext,quote) }) { result ->
                            if (geIsAlive()) result.onSuccess { pdf(it,"preventivi.pdf") }
                                .onFailure { alert("PDF non disponibile") }
                        }
                    })
                }
                data.live.changes.forEach { list.addView(geStatusRow(it.title,it.detail,LiveRules.euro(it.amount))) }
                if (list.childCount == 0) list.addView(geSignatureText("Nessun preventivo"))
            }.show()
        })
        group("SAL e incassi",data.live.milestones.map {
            "${it.title} · ${it.status} · ${LiveRules.euro(EconomicEngine.cents(it.amount))}"
        } + data.payments())
        val scans = data.docs.partition { it.type == "DDT" || it.type == "FIR" }
        for ((label,rows) in listOf("Fatture e ricevute" to scans.second,"FIR e DDT" to scans.first)) {
            body.addView(geStatusRow(label,"${rows.size} scansioni","Apri ›") {
                geBottomSheet(label) { list, _ ->
                    if (label == "FIR e DDT") data.firs.forEach {
                        list.addView(geStatusRow("FIR ${it.firNumber}",it.wasteDescription,it.status))
                    }
                    rows.forEach { doc -> list.addView(geStatusRow("${doc.type} ${doc.documentNumber}",doc.supplier,"PDF ›") {
                        pdf(File(doc.pdfPath),"scanner.files")
                    }) }
                    if (list.childCount == 0) list.addView(geSignatureText("Nessun documento"))
                }.show()
            })
        }
        data.attachments.forEach { doc -> body.addView(geStatusRow(doc.title,doc.category,"PDF ›") {
            pdf(File(doc.filePath),"scanner.files")
        }) }
        group("Note e memo",listOf(data.site.notes).filter { it.isNotBlank() } +
            data.notes.map { it.text } + data.memos.map { it.text })
        if (data.archived) body.addView(geSecondaryButton("Riepilogo finale") {
            JobsiteClosingActivity.open(this,data.id)
        })
        body.addView(geSectionLabel("Foto del cantiere"))
        val strip = LinearLayout(this)
        body.addView(strip)
        for (phase in listOf(GalleryPhases.BEFORE,GalleryPhases.DURING,GalleryPhases.AFTER)) {
            val photos = data.photos.filter { it.phase == phase }
            val cell = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
            val preview = ImageView(this).apply { scaleType = ImageView.ScaleType.CENTER_CROP }
            cell.addView(preview,LinearLayout.LayoutParams(-1,dp(GeTouch.MINIMUM * 2)))
            cell.addView(geSignatureText("$phase · ${photos.size}"))
            strip.addView(cell,LinearLayout.LayoutParams(0,-2,1f))
            cell.setOnClickListener {
                startActivity(Intent(this,GalleryActivity::class.java).putExtra(Ge360Contracts.EXTRA_JOBSITE_ID,data.id))
            }
            photos.firstOrNull()?.let { photo -> geLoad({ scaledPhoto(photo.localUri,320) }) {
                if (geIsAlive()) preview.setImageBitmap(it.getOrNull())
            } }
        }
        export?.let { action -> body.addView(gePrimaryButton("Esporta dossier") { action(this,data) }) }
    }
}
