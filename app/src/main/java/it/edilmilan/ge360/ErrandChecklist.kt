package it.edilmilan.ge360

import android.app.Activity
import android.widget.LinearLayout
import android.widget.Toast
import it.edilmilan.ge360.core.common.ui.geCheckRow
import it.edilmilan.ge360.core.common.ui.geLoad
import it.edilmilan.ge360.core.common.ui.geSectionLabel

/** La checklist, uguale in Oggi e da Jarvis: un tocco e la cosa è presa. Vuota non si vede. */
internal class ErrandChecklist(private val host: Activity, private val all: Boolean) : LinearLayout(host) {
    init { orientation = VERTICAL }

    fun refresh() {
        val app = host.applicationContext
        host.geLoad(work = { ErrandStore.list(app) }) { result ->
            val items = result.getOrNull() ?: return@geLoad
            removeAllViews()
            val today = SiteDayStore.today()
            val tomorrow = today.plusDays(1)
            listOf("Da prendere e fare oggi" to Errands.forDay(items, today, today), "Domani" to Errands.forDay(items, tomorrow, today),
                "Più avanti" to items.filter { all && it.due?.isAfter(tomorrow) == true }.sortedBy { it.due }).filter { it.second.isNotEmpty() }.forEach { (title, rows) ->
                addView(host.geSectionLabel(title + rows.count { !it.done }.let { if (it == 0) " ✓" else " · $it" }))
                rows.forEach(::row)
            }
        }
    }

    private fun row(item: Errands.Item) {
        val what = when (item.kind) { Errands.Kind.BUY -> "da comprare"; Errands.Kind.BRING -> "da portare"; Errands.Kind.TODO -> "da fare" }
        addView(host.geCheckRow(item.name, listOf(item.amount, what, item.site).filter { it.isNotEmpty() }.joinToString(" · "), item.done) {
            val app = host.applicationContext
            host.geLoad(work = { ErrandStore.setDone(app, item, !item.done) }) { saved ->
                saved.onFailure { Toast.makeText(host, it.message ?: "Non salvato", Toast.LENGTH_LONG).show() }
                refresh()
            }
        })
    }
}
