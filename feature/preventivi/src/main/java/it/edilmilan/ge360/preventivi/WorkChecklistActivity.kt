package it.edilmilan.ge360.preventivi

import android.content.Context
import android.content.Intent
import android.graphics.Typeface
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import com.google.android.material.card.MaterialCardView
import com.google.android.material.snackbar.Snackbar
import it.edilmilan.ge360.core.common.ui.BaseGeActivity
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeTouch
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.applyGe360Card
import it.edilmilan.ge360.core.common.ui.buildScreenHeaderWithSubtitle
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geScreen
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSignatureText
import java.text.DateFormat
import java.util.Date

/** Checklist del cantiere: le lavorazioni del preventivo per stanza, da spuntare. */
class WorkChecklistActivity : BaseGeActivity() {
    private lateinit var estimates: EstimateStore
    private lateinit var progress: WorkProgressStore
    private lateinit var root: LinearLayout
    private lateinit var headerSlot: LinearLayout
    private lateinit var body: LinearLayout
    private var estimate: EstimateRecord? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        estimates = EstimateStore(applicationContext).managed()
        progress = WorkProgressStore(applicationContext).managed()
        estimate = estimates.getByGe360Id(intent.getStringExtra(EXTRA_ESTIMATE_ID).orEmpty())
        root = geScreen()
        headerSlot = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        body = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        root.addView(headerSlot)
        // La lista resta la stessa: dopo ogni spunta non si torna in cima.
        root.addView(ScrollView(this).apply { addView(body) }, LinearLayout.LayoutParams(-1, 0, 1f))
        setContentView(root)
        render()
    }

    private fun render() {
        val record = estimate
        headerSlot.removeAllViews()
        body.removeAllViews()
        if (record == null) {
            headerSlot.addView(buildScreenHeaderWithSubtitle(this, "Checklist lavori", "Preventivo non trovato", onBack = { finish() }))
            return
        }
        val statuses = progress.statuses(record.ge360Id)
        val rooms = WorkProgress.rooms(record.items, statuses)
        val done = rooms.sumOf { it.done }
        val total = rooms.sumOf { it.total }
        headerSlot.addView(buildScreenHeaderWithSubtitle(this, "Checklist lavori",
            "${record.number} · $done di $total fatte · ${WorkProgress.percent(rooms)}%", onBack = { finish() }))
        variantWarning(record)?.let { body.addView(it) }
        if (rooms.isEmpty()) body.addView(geSignatureText("Nessuna lavorazione in questo preventivo.", GeType.BODY))
        rooms.forEach { room -> body.addView(roomCard(record, room, statuses)) }
        body.addView(geSecondaryButton("Storico delle spunte") { showHistory(record) })
        body.addView(geSignatureText("Tocca una lavorazione per segnarla fatta, tocca di nuovo per tornare indietro. " +
            "Tieni premuto per «in corso». Ogni cambio resta nello storico.", GeType.BODY_SM))
    }

    private fun roomCard(record: EstimateRecord, room: WorkProgress.Room, statuses: Map<String, String>): View =
        MaterialCardView(this).apply {
            applyGe360Card()
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.MD) }
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(dp(GeSpace.LG), dp(GeSpace.MD), dp(GeSpace.LG), dp(GeSpace.SM))
                addView(geSignatureText("${room.name} · ${room.done} di ${room.total} fatte", GeType.H3, true))
                room.items.forEach { item -> addView(itemRow(record, item, statuses[item.ge360Id] ?: WorkProgress.TODO)) }
            })
        }

    private fun itemRow(record: EstimateRecord, item: EstimateItem, status: String): View =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            minimumHeight = dp(GeTouch.COMFORTABLE)
            isClickable = true
            isFocusable = true
            addView(TextView(context).apply {
                text = when (status) { WorkProgress.DONE -> "☑"; WorkProgress.IN_PROGRESS -> "◐"; else -> "☐" }
                textSize = 24f
                setTextColor(if (status == WorkProgress.DONE) Ge360Brand.Success else Ge360Brand.TextSecondary)
                setPadding(0, 0, dp(GeSpace.MD), 0)
            })
            addView(LinearLayout(context).apply {
                orientation = LinearLayout.VERTICAL
                addView(TextView(context).apply {
                    text = item.name.ifBlank { "Lavorazione" }
                    textSize = GeType.BODY
                    setTextColor(Ge360Brand.Text)
                    if (status == WorkProgress.DONE) setTypeface(typeface, Typeface.BOLD)
                })
                addView(TextView(context).apply {
                    text = listOf(quantityLabel(item), WorkProgress.label(status)).filter { it.isNotBlank() }.joinToString(" · ")
                    textSize = GeType.BODY_SM
                    setTextColor(Ge360Brand.TextSecondary)
                })
            }, LinearLayout.LayoutParams(0, -2, 1f))
            contentDescription = "${item.name}, ${WorkProgress.label(status)}"
            setOnClickListener { change(record, item, WorkProgress.nextOnTap(status)) }
            setOnLongClickListener {
                val options = listOf(WorkProgress.TODO, WorkProgress.IN_PROGRESS, WorkProgress.DONE)
                AlertDialog.Builder(context).setTitle(item.name)
                    .setItems(options.map(WorkProgress::label).toTypedArray()) { _, i -> change(record, item, options[i]) }
                    .setNegativeButton("Annulla", null).show()
                true
            }
        }

    private fun quantityLabel(item: EstimateItem): String {
        if (item.unit == "corpo" || item.quantity <= 0.0) return "a corpo"
        val q = java.math.BigDecimal.valueOf(item.quantity).setScale(2, java.math.RoundingMode.HALF_UP)
            .stripTrailingZeros().toPlainString().replace('.', ',')
        return "$q ${item.unit}"
    }

    private fun change(record: EstimateRecord, item: EstimateItem, status: String) {
        val previous = runCatching { progress.set(record.ge360Id, item.ge360Id, status) }.getOrElse {
            Snackbar.make(root, it.message ?: "Non salvato", Snackbar.LENGTH_LONG).show(); return
        }
        render()
        if (previous == status) return
        Snackbar.make(root, "${item.name.take(40)}: ${WorkProgress.label(status).lowercase()}", Snackbar.LENGTH_LONG)
            .setAction("Annulla") { runCatching { progress.set(record.ge360Id, item.ge360Id, previous) }; render() }
            .show()
    }

    /** Su una variante: avvisa se toglie lavorazioni gia' fatte nel preventivo originale. */
    private fun variantWarning(record: EstimateRecord): View? {
        val parentId = runCatching {
            estimates.linkedDocuments(record.ge360Id)
                .firstOrNull { it.child == record.ge360Id && it.type == EstimateRelationTypes.VARIANT }?.parent
        }.getOrNull() ?: return null
        val parent = estimates.getByGe360Id(parentId) ?: return null
        val removed = WorkProgress.removedButDone(parent.items, progress.statuses(parent.ge360Id), record.items)
        if (removed.isEmpty()) return null
        return MaterialCardView(this).apply {
            applyGe360Card(fill = Ge360Brand.DangerSoft)
            layoutParams = LinearLayout.LayoutParams(-1, -2).apply { topMargin = dp(GeSpace.MD) }
            addView(geSignatureText("Attenzione: questa variante toglie lavorazioni già fatte nell'originale ${parent.number}:\n" +
                removed.joinToString("\n") { "• ${it.room.ifBlank { "Generale" }} · ${it.name}" },
                GeType.BODY_SM, true).apply { setPadding(dp(GeSpace.LG), dp(GeSpace.MD), dp(GeSpace.LG), dp(GeSpace.MD)) })
        }
    }

    private fun showHistory(record: EstimateRecord) {
        val names = record.items.associate { it.ge360Id to it.name }
        val rows = progress.history(record.ge360Id)
        val text = if (rows.isEmpty()) "Nessuna spunta registrata." else rows.joinToString("\n") {
            DateFormat.getDateTimeInstance(DateFormat.SHORT, DateFormat.SHORT).format(Date(it.at)) + " · " +
                (names[it.itemId] ?: "Voce rimossa") + ": " + WorkProgress.label(it.previous).lowercase() +
                " → " + WorkProgress.label(it.status).lowercase()
        }
        AlertDialog.Builder(this).setTitle("Storico · ${record.number}").setMessage(text)
            .setPositiveButton("Chiudi", null).show()
    }

    companion object {
        const val EXTRA_ESTIMATE_ID = "ge360_checklist_estimate_id"
        fun open(context: Context, estimateGe360Id: String) {
            context.startActivity(Intent(context, WorkChecklistActivity::class.java)
                .putExtra(EXTRA_ESTIMATE_ID, estimateGe360Id))
        }
    }
}
