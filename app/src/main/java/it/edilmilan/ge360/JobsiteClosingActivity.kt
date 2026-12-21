package it.edilmilan.ge360

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.widget.*
import it.edilmilan.ge360.centrocantiere.*
import it.edilmilan.ge360.core.common.Ge360Contracts
import it.edilmilan.ge360.core.common.JobsiteFlow
import it.edilmilan.ge360.core.common.ui.*
import it.edilmilan.ge360.galleria.GalleryActivity
import it.edilmilan.ge360.scanner.FirActivity
import it.edilmilan.ge360.spese.ExpensesActivity
import it.edilmilan.ge360.JobsiteClosingCheck.Target

class JobsiteClosingActivity : BaseGeActivity() {
    companion object {
        fun install() {
            JobsiteFlow.closing = { a, id -> open(a, id) }
            JobsiteFlow.reopen = { a, id -> open(a, id, true) }
        }
        fun open(host: Activity, id: String, reopen: Boolean = false) {
            host.startActivity(Intent(host, JobsiteClosingActivity::class.java)
                .putExtra(Ge360Contracts.EXTRA_JOBSITE_ID, id).putExtra("reopen", reopen))
        }
    }

    private val id by lazy { intent.getStringExtra(Ge360Contracts.EXTRA_JOBSITE_ID).orEmpty() }
    private var busy = false
    private lateinit var body: LinearLayout
    private val company by lazy { getSharedPreferences("ge360_company", MODE_PRIVATE) }
    private fun alert(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        load()
    }

    private fun page(title: String) {
        val root = geScreen()
        root.addView(buildScreenHeader(this, title, onBack = { finish() }))
        body = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            val pad = dp(GeSpace.MD)
            setPadding(pad,pad,pad,pad)
        }
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1,0,1f))
        setContentView(root)
    }

    private fun <T> runJob(work: () -> T, done: (T) -> Unit) {
        if (busy) return
        busy = true
        geLoad(work) { result ->
            busy = false
            if (geIsAlive()) result.onSuccess(done).onFailure {
                alert(it.message ?: "Operazione non riuscita")
                finish()
            }
        }
    }

    private fun load() {
        page("Fine cantiere")
        body.addView(ProgressBar(this))
        runJob({ ClosingData(applicationContext, id) }) { data ->
            page(if (data.archived) "Cantiere chiuso" else "Fine cantiere")
            body.addView(geStatusRow(data.site.displayTitle(), data.site.clientName, data.site.code))
            if (data.archived) {
                summary(data)
                if (intent.getBooleanExtra("reopen", false)) reopen(data)
            } else checkSheet(data)
        }
    }

    private fun reopen(data: ClosingData) {
        GeSheetBuilder(this).setTitle("Riapri cantiere?")
            .setMessage("Riportare il cantiere tra i lavori in corso?")
            .setPositiveButton("Riapri") { _, _ -> change(data, "", true) }
            .setNegativeButton("Annulla", null).show()
    }

    private fun change(data: ClosingData, reason: String, reopen: Boolean) {
        runJob({
            CloseActions.change(applicationContext, data, reason, reopen)
        }) { if (reopen) finish() else load() }
    }

    private fun fix(target: Target) {
        val screen = when (target) {
            Target.TASKS -> JobsiteCenterActivity::class.java
            Target.PHOTOS -> GalleryActivity::class.java
            Target.FIR -> FirActivity::class.java
            Target.EXPENSES -> ExpensesActivity::class.java
            Target.SAL, Target.EXTRA -> JobsiteHubActivity::class.java
        }
        startActivity(Intent(this,screen).putExtra(Ge360Contracts.EXTRA_JOBSITE_ID,id)
            .putExtra(JobsiteFlow.EXTRA_PAGE, JobsiteFlow.MONEY))
        finish()
    }

    private fun chat(data: ClosingData, message: String) {
        LiveJobsite(this,body,id).whatsapp(data.live,message)
    }

    private fun checkSheet(data: ClosingData) {
        body.addView(geSecondaryButton("Prima di chiudere") { load() })
        val warnings = data.checks.any { !it.ok }
        geBottomSheet("Prima di chiudere", data.site.displayTitle()) { list, sheet ->
            data.checks.forEach { row ->
                list.addView(if (row.ok) geStatusRow(row.title,row.detail,"✓",GeTone.SUCCESS)
                    else geStatusRow(row.title,row.detail,"Sistema ›",GeTone.ACCENT) { fix(row.target) })
            }
            data.live.board.remaining?.takeIf { it > 0 }?.let { due ->
                list.addView(geSecondaryButton("Richiedi saldo su WhatsApp") {
                    chat(data, LiveRules.sal(data.live.client?.firstName.orEmpty(),
                        "il saldo di ${data.site.displayTitle()}",due,data.live.progress,data.live.done,null))
                })
            }
            list.addView(gePrimaryButton(if (warnings) "Chiudi lo stesso" else "Chiudi cantiere") {
                sheet.dismiss()
                if (!warnings) change(data,"",false)
                else geBottomSheet("Motivo della chiusura","Memo interno") { form, dialog ->
                    val note = geInput("Indica cosa resta da sistemare",false)
                    form.addView(note)
                    form.addView(gePrimaryButton("Conferma chiusura") {
                        val reason = note.text.toString().trim()
                        if (reason.isEmpty()) note.error = "Indica il motivo"
                        else { dialog.dismiss(); change(data,reason,false) }
                    })
                }.show()
            })
            list.addView(geSecondaryButton("Torna al cantiere") { sheet.dismiss(); finish() })
        }.show()
    }

    private fun summary(data: ClosingData) {
        val report = data.report
        val money = report.money
        fun row(label: String, value: Any?) { body.addView(geStatusRow(label,value?.toString() ?: "Non disponibile")) }
        fun amount(label: String, cents: Long?) = row(label,cents?.let(LiveRules::euro))
        val percent = report.percent?.toPlainString()?.replace('.',',')
        body.addView(geHeroCard().apply {
            show("Margine finale",money.margin?.let(LiveRules::euro) ?: "Non disponibile",
                percent?.let { "$it%" }.orEmpty(),"Stima all’accettazione non disponibile")
        }.root)
        amount("Preventivo",money.quote)
        amount("Extra confermati",money.extras.takeIf { money.quote != null })
        amount("Incassato",money.paid)
        amount("Speso",money.spent)
        amount("Saldo residuo",money.remaining)
        body.addView(geSectionLabel("Tempi e squadra"))
        row("Giorni previsti",report.planned)
        row("Giorni dalla prima presenza",report.actual)
        row("Inizio registrato",report.start?.format(liveDate))
        row("Fine",report.end?.format(liveDate))
        row("Ore registrate",data.crew.takeIf { it.isNotEmpty() }?.joinToString("\n"))
        row("Cliente alla chiusura",data.closure?.takeIf { it.entityId.startsWith("phase:") }?.detail)
        body.addView(geSectionLabel("Dopo la consegna"))
        val link = company.getString("review_url","").orEmpty()
        if (link.isNotEmpty()) body.addView(geSecondaryButton("Chiedi una recensione Google") {
            chat(data,"Buongiorno, grazie per averci affidato i lavori. Se le fa piacere può lasciare una recensione qui: $link")
        })
        if (report.end != null) body.addView(geSecondaryButton("Promemoria controllo tra 12 mesi") {
            runJob({ CloseActions.remind(applicationContext,data) }) { alert("Controllo in agenda") }
        })
        data.live.client?.let { person ->
            body.addView(gePrimaryButton("Apri cartella cliente") { JobsiteFlow.folder?.invoke(this,person.ge360Id) })
        }
        body.addView(geSecondaryButton("Riapri cantiere") { reopen(data) })
        body.addView(geSecondaryButton("Impostazioni azienda · Recensioni") {
            geBottomSheet("Link recensioni Google") { form, dialog ->
                val field = geInput("https://…",initial = link)
                form.addView(field)
                form.addView(gePrimaryButton("Salva") {
                    val url = field.text.toString().trim()
                    val host = android.net.Uri.parse(url).host.orEmpty()
                    if (url.isEmpty() || url.startsWith("https://") && listOf("google.com","google.it","g.page","goo.gl")
                            .any { host == it || host.endsWith(".$it") }) {
                        company.edit().putString("review_url",url).apply()
                        dialog.dismiss()
                        load()
                    } else field.error = "Verifica il link Google"
                })
            }.show()
        })
    }
}
