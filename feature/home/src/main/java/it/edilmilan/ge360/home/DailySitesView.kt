package it.edilmilan.ge360.home

import it.edilmilan.ge360.core.common.ui.GeSheetBuilder
import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.view.Gravity
import android.view.View
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.google.android.material.card.MaterialCardView
import com.google.android.material.snackbar.Snackbar
import it.edilmilan.ge360.attrezzi.JobResource
import it.edilmilan.ge360.attrezzi.MaterialInventoryStore
import it.edilmilan.ge360.attrezzi.ResourceKind
import it.edilmilan.ge360.attrezzi.TomorrowPlanner
import it.edilmilan.ge360.attrezzi.ToolsStore
import it.edilmilan.ge360.attrezzi.VanPreparationStore
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.centrocantiere.JobsiteTodoActivity
import it.edilmilan.ge360.centrocantiere.JobsiteTodoPolicy
import it.edilmilan.ge360.centrocantiere.JobsiteWorkflowStore
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTouch
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.applyGe360Card
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geFilterRow
import it.edilmilan.ge360.core.common.ui.geInput
import it.edilmilan.ge360.core.common.ui.gePrimaryButton
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSignatureText
import java.time.LocalDate

/**
 * Operatività di oggi, cantiere per cantiere: avanzamento, cose da fare in scadenza,
 * da portare e da comprare. Un tocco su un attrezzo o materiale lo segna portato in cantiere
 * (con Annulla); "+ Aggiungi" serve per quello a cui il sistema non ha pensato.
 */
class DailySitesView(context: Context) : LinearLayout(context) {
    private var expanded: String? = null

    init {
        orientation = VERTICAL
    }

    private data class Site(
        val job: JobsiteRecord,
        val percent: Int,
        val urgent: List<String>,
        val resources: List<JobResource>,
        val plan: TomorrowPlanner.Plan
    )

    fun refresh() {
        removeAllViews()
        val today = LocalDate.now()
        val sites = runCatching { load(today) }.getOrElse {
            addView(context.geSignatureText("Cantieri del giorno non disponibili.", GeType.BODY_SM)); return
        }
        addView(context.geSignatureText("CANTIERE PER CANTIERE", GeType.EYEBROW, true).apply { setPadding(0, dp(GeSpace.LG), 0, dp(GeSpace.XS)) })
        if (sites.isEmpty()) {
            addView(context.geSignatureText("Nessun cantiere in corso oggi.", GeType.BODY_SM)); return
        }
        if (expanded == null) expanded = sites.first().job.ge360Id
        sites.forEach { addView(siteCard(it, today)) }
        val toBuy = sites.flatMap { it.plan.toBuy }
        if (toBuy.isNotEmpty()) addView(supplierCard(sites, toBuy))
    }

    private fun load(today: LocalDate): List<Site> {
        val app = context.applicationContext
        val planned = VanPreparationStore(app).list().filter { it.date == today.toString() && !it.completed }.map { it.jobsiteId }.toSet()
        val jobs = JobsiteStore(app).use { store -> store.list(status = JobsiteStore.STATUS_ACTIVE) }
            .sortedByDescending { it.ge360Id in planned }
        if (jobs.isEmpty()) return emptyList()
        val resources = ToolsStore(app).use { tools -> jobs.associate { it.ge360Id to tools.jobResources(it.ge360Id) } }
        val workflow = JobsiteWorkflowStore(app)
        return try {
            MaterialInventoryStore(app).use { stock ->
                jobs.map { job ->
                    val tasks = runCatching { workflow.tasks(job.ge360Id) }.getOrDefault(emptyList())
                    val percent = runCatching { workflow.summary(job.ge360Id).completionPercent }.getOrDefault(0)
                    val urgent = tasks.filter { JobsiteTodoPolicy.urgent(it, today) }
                        .map { it.title + " · " + JobsiteTodoPolicy.dueLabel(it, today).lowercase() }
                    val plan = TomorrowPlanner.plan(listOf(TomorrowPlanner.Job(job.ge360Id, job.displayTitle())), resources,
                        { name, unit -> stock.findByName(name, unit)?.stockQty }, 0)
                    Site(job, percent, urgent, resources[job.ge360Id].orEmpty(), plan)
                }
            }
        } finally {
            workflow.close()
        }
    }

    private fun siteCard(site: Site, today: LocalDate): View = MaterialCardView(context).apply {
        applyGe360Card()
        layoutParams = LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.SM) }
        val open = expanded == site.job.ge360Id
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(GeSpace.LG), dp(GeSpace.MD), dp(GeSpace.LG), dp(GeSpace.MD))
            addView(LinearLayout(context).apply {
                orientation = HORIZONTAL
                minimumHeight = dp(GeTouch.MINIMUM)
                gravity = Gravity.CENTER_VERTICAL
                isClickable = true
                setOnClickListener { expanded = if (open) null else site.job.ge360Id; refresh() }
                addView(TextView(context).apply {
                    text = site.job.displayTitle()
                    textSize = 16f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(Ge360Brand.Text)
                }, LayoutParams(0, -2, 1f))
                addView(TextView(context).apply {
                    text = "${site.percent}% " + if (open) "▴" else "▾"
                    textSize = 14f
                    setTypeface(typeface, Typeface.BOLD)
                    setTextColor(Ge360Brand.Success)
                })
            })
            addView(TextView(context).apply {
                text = listOf(
                    if (site.urgent.isNotEmpty()) "${site.urgent.size} in scadenza" else "",
                    "${site.plan.tools.size + site.plan.fromStock.size} da portare",
                    "${site.plan.toBuy.size} da comprare"
                ).filter { it.isNotBlank() }.joinToString(" · ")
                textSize = GeType.BODY_SM
                setTextColor(if (site.urgent.isNotEmpty()) Ge360Brand.Danger else Ge360Brand.TextSecondary)
            })
            if (!open) return@apply
            if (site.urgent.isNotEmpty()) {
                addView(label("DA FARE IN SCADENZA"))
                site.urgent.forEach { addView(context.geSignatureText("• $it", GeType.BODY)) }
            }
            addView(label("DA PORTARE"))
            val bring = site.resources.filter { r ->
                r.status in ACTIVE && (r.kind == ResourceKind.TOOL || site.plan.fromStock.any { it.name.equals(r.name.trim(), true) })
            }
            if (bring.isEmpty()) addView(context.geSignatureText("Niente segnato.", GeType.BODY_SM))
            bring.forEach { addView(resourceRow(it, it.name + if (it.kind == ResourceKind.MATERIAL) ": ${TomorrowPlanner.number(it.quantity)} ${it.unit}" else "")) }
            addView(label("DA COMPRARE"))
            if (site.plan.toBuy.isEmpty()) addView(context.geSignatureText("Niente: basta il magazzino.", GeType.BODY_SM))
            site.plan.toBuy.forEach { need ->
                val row = site.resources.firstOrNull { it.kind == ResourceKind.MATERIAL && it.name.trim().equals(need.name, true) && it.status in ACTIVE }
                val text = "${need.name}: ${TomorrowPlanner.number(need.toBuy)} ${need.unit}" +
                    (need.inStock?.let { " (ne hai ${TomorrowPlanner.number(it)})" } ?: "")
                if (row != null) addView(resourceRow(row, text)) else addView(context.geSignatureText("• $text", GeType.BODY))
            }
            addView(LinearLayout(context).apply {
                orientation = HORIZONTAL
                setPadding(0, dp(GeSpace.SM), 0, 0)
                addView(context.geSecondaryButton("+ Aggiungi") { addDialog(site.job) }, LayoutParams(0, -2, 1f).apply { marginEnd = dp(GeSpace.SM) })
                addView(context.geSecondaryButton("Da fare e appunti") { openTodo(site.job) }, LayoutParams(0, -2, 1f))
            })
        })
    }

    private fun label(text: String) = context.geSignatureText(text, GeType.EYEBROW, true).apply {
        setTextColor(Ge360Brand.PrimaryDark)
        setPadding(0, dp(GeSpace.MD), 0, dp(GeSpace.XS))
    }

    /** Un tocco: portato in cantiere. Annulla rimette lo stato di prima. */
    private fun resourceRow(item: JobResource, text: String): View = TextView(context).apply {
        this.text = "☐  $text"
        textSize = GeType.BODY
        minHeight = dp(GeTouch.MINIMUM)
        gravity = Gravity.CENTER_VERTICAL
        setTextColor(if (item.status == "Mancante") Ge360Brand.Warning else Ge360Brand.Text)
        setOnClickListener {
            val previous = item.status
            val saved = runCatching { ToolsStore(context.applicationContext).use { it.saveJobResource(item.copy(status = ON_SITE)) } }
            if (saved.isFailure) return@setOnClickListener
            refresh()
            Snackbar.make(this@DailySitesView, "${item.name}: portato in cantiere", Snackbar.LENGTH_LONG)
                .setAction("Annulla") {
                    runCatching { ToolsStore(context.applicationContext).use { it.saveJobResource(item.copy(status = previous)) } }
                    refresh()
                }.show()
        }
    }

    private fun addDialog(job: JobsiteRecord) {
        var kind = "Materiale da comprare"
        val box = LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(GeSpace.LG), dp(GeSpace.SM), dp(GeSpace.LG), 0)
        }
        val name = context.geInput("Nome, es. Silicone bianco")
        val qty = context.geInput("Quantità, es. 2", inputType = android.text.InputType.TYPE_CLASS_NUMBER or android.text.InputType.TYPE_NUMBER_FLAG_DECIMAL)
        val unit = context.geInput("Unità: sacchi, pz, l…")
        box.addView(context.geFilterRow(KINDS, kind) { kind = it; val tool = it == KINDS[2]; qty.visibility = if (tool) GONE else VISIBLE; unit.visibility = qty.visibility })
        box.addView(name); box.addView(qty); box.addView(unit)
        val dialog = GeSheetBuilder(context).setTitle(job.displayTitle()).setView(box)
            .setNegativeButton("Annulla", null).setPositiveButton("Aggiungi", null).create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val n = name.text.toString().trim()
                if (n.isBlank()) { name.error = "Scrivi il nome"; return@setOnClickListener }
                val tool = kind == KINDS[2]
                val q = if (tool) 1.0 else qty.text.toString().trim().replace(',', '.').toDoubleOrNull()
                if (q == null || q <= 0.0) { qty.error = "Quantità non valida"; return@setOnClickListener }
                val item = JobResource(
                    jobsiteId = job.ge360Id, jobsiteCode = job.code, jobsiteTitle = job.displayTitle(),
                    kind = if (tool) ResourceKind.TOOL else ResourceKind.MATERIAL,
                    name = n, quantity = q, unit = if (tool) "pz" else unit.text.toString().trim().ifBlank { "pz" },
                    status = if (kind == KINDS[0]) "Mancante" else JobResource.STATUS_TO_BRING,
                    note = "Aggiunto da te"
                )
                runCatching { ToolsStore(context.applicationContext).use { it.saveJobResource(item) } }
                    .onSuccess { dialog.dismiss(); expanded = job.ge360Id; refresh() }
                    .onFailure { name.error = it.message ?: "Non salvato" }
            }
        }
        dialog.show()
    }

    private fun supplierCard(sites: List<Site>, toBuy: List<TomorrowPlanner.MaterialNeed>): View = MaterialCardView(context).apply {
        applyGe360Card(fill = Ge360Brand.ForestDark)
        layoutParams = LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.MD) }
        val merged = TomorrowPlanner.Plan(emptyList(), emptyList(), toBuy)
        addView(LinearLayout(context).apply {
            orientation = VERTICAL
            setPadding(dp(GeSpace.LG), dp(GeSpace.MD), dp(GeSpace.LG), dp(GeSpace.MD))
            addView(TextView(context).apply {
                text = "Giro dal fornitore: ${toBuy.size} cose per ${sites.count { it.plan.toBuy.isNotEmpty() }} cantieri"
                textSize = 15f
                setTypeface(typeface, Typeface.BOLD)
                setTextColor(Ge360Brand.OnPrimary)
            })
            addView(context.gePrimaryButton("Manda la lista al fornitore") {
                context.startActivity(Intent.createChooser(Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, TomorrowPlanner.shoppingText(merged, "oggi"))
                }, "Invia lista"))
            })
        })
    }

    private fun openTodo(job: JobsiteRecord) = JobsiteTodoActivity.open(context, job)

    private fun dp(value: Int) = context.dp(value)

    private companion object {
        const val ON_SITE = "In cantiere"
        val ACTIVE = setOf(JobResource.STATUS_TO_BRING, "Mancante")
        val KINDS = listOf("Materiale da comprare", "Materiale che ho", "Attrezzo")
    }
}
