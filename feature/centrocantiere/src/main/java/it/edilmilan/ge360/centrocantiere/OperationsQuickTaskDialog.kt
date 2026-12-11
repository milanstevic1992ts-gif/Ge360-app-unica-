package it.edilmilan.ge360.centrocantiere

import android.app.DatePickerDialog
import android.content.Context
import android.view.View
import android.view.ViewGroup
import android.view.WindowManager
import android.widget.*
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.edilmilan.ge360.core.common.ui.*
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.UUID

/** One offline composer for Home, Jarvis and Calendar. The host verifies scope and
 * commits the canonical workflow record. No financial or personnel assignment writes. */
class OperationsQuickTaskDialog(
    private val context: Context,
    private val sites: List<Pair<String,String>>,
    private val suggestions: Map<String,List<String>>,
    private val preferredScope: String?,
    private val initialDate: LocalDate = LocalDate.now(),
    private val defaultCategory: OperationsCategory = OperationsCategory.GENERAL,
    private val allowedCategories: Set<OperationsCategory> = OperationsCategory.values().toSet(),
    private val initialTitle: String = "",
    private val submit: (QuickCaptureRequest,(Result<Unit>)->Unit)->Unit
) {
    fun show():AlertDialog {
        val scopes=listOf("" to "Scegli cantiere")+sites.filter { it.first.isNotBlank() }.distinctBy { it.first }
        val categories=(listOf(defaultCategory)+OperationsCategory.values().filter { it!=defaultCategory }).filter { it in allowedCategories }
        require(categories.isNotEmpty())
        val body=LinearLayout(context).apply {
            orientation=LinearLayout.VERTICAL
            setPadding(context.dp(20),context.dp(8),context.dp(20),context.dp(12))
        }
        fun label(value:String)=TextView(context).apply { text=value; textSize=13f; setTextColor(Ge360Brand.Text) }
        fun spinner(values:List<String>)=Spinner(context).apply {
            adapter=ArrayAdapter(context,android.R.layout.simple_spinner_dropdown_item,values)
            minimumHeight=context.dp(48)
        }
        val title=EditText(context).apply {
            applyGe360Input(); hint="Es. portare il laser"; isSingleLine=true
            filters=arrayOf(android.text.InputFilter.LengthFilter(180)); setText(initialTitle)
        }
        val site=spinner(scopes.map { it.second })
        site.setSelection(scopes.indexOfFirst { it.first==preferredScope }.coerceAtLeast(0))
        if(scopes.size==2) site.setSelection(1)
        body.addView(label("Cosa devi fare?")); body.addView(title)
        body.addView(label("Dove?")); body.addView(site)
        val reuse=context.geSecondaryButton("Riusa una lavorazione precedente") {
            val values=suggestions[scopes.getOrNull(site.selectedItemPosition)?.first].orEmpty().take(5)
            if(values.isNotEmpty()) MaterialAlertDialogBuilder(context).setTitle("Attività precedenti")
                .setItems(values.toTypedArray()) { _,i -> title.setText(values[i]); title.setSelection(title.text.length) }.show()
        }
        body.addView(reuse)
        fun updateReuse() { reuse.visibility=if(suggestions[scopes.getOrNull(site.selectedItemPosition)?.first].isNullOrEmpty()) View.GONE else View.VISIBLE }
        site.onItemSelectedListener=object:AdapterView.OnItemSelectedListener {
            override fun onItemSelected(parent:AdapterView<*>?,view:View?,position:Int,id:Long)=updateReuse()
            override fun onNothingSelected(parent:AdapterView<*>?)=updateReuse()
        }
        updateReuse()
        var date:LocalDate?=initialDate
        var days=1
        val format=DateTimeFormatter.ofPattern("EEE d MMM yyyy",Locale.ITALY)
        fun dateLabel()=when(date) {
            null -> "Senza data"
            LocalDate.now() -> "Oggi · "+date!!.format(format)
            LocalDate.now().plusDays(1) -> "Domani · "+date!!.format(format)
            else -> date!!.format(format)
        }
        val dateButton=context.geSecondaryButton(dateLabel()+" ▾") {}
        val durationButton=context.geSecondaryButton("Durata: 1 giorno") {}
        fun redrawDate() {
            dateButton.text=dateLabel()+" ▾"
            durationButton.text="Durata: "+days+if(days==1) " giorno" else " giorni"
            durationButton.isEnabled=date!=null
        }
        dateButton.setOnClickListener {
            MaterialAlertDialogBuilder(context).setTitle("Quando?")
                .setItems(arrayOf("Oggi","Domani","Scegli data","Senza data")) { _,i ->
                    when(i) {
                        0 -> { date=LocalDate.now(); redrawDate() }
                        1 -> { date=LocalDate.now().plusDays(1); redrawDate() }
                        2 -> {
                            val d=date ?: initialDate
                            DatePickerDialog(context,{_,y,m,day -> date=LocalDate.of(y,m+1,day); redrawDate()},d.year,d.monthValue-1,d.dayOfMonth).show()
                        }
                        3 -> { date=null; days=1; redrawDate() }
                    }
                }.show()
        }
        durationButton.setOnClickListener {
            val start=date ?: return@setOnClickListener
            MaterialAlertDialogBuilder(context).setTitle("Durata della lavorazione")
                .setItems(arrayOf("1 giorno","2 giorni","3 giorni","5 giorni","Scegli data finale")) { _,i ->
                    if(i==4) {
                        val end=start.plusDays(days.toLong()-1)
                        DatePickerDialog(context,{_,y,m,d ->
                            val chosen=LocalDate.of(y,m+1,d)
                            if(chosen<start || chosen>start.plusDays(365)) Toast.makeText(context,"Data finale non valida",Toast.LENGTH_SHORT).show()
                            else { days=java.time.temporal.ChronoUnit.DAYS.between(start,chosen).toInt()+1; redrawDate() }
                        },end.year,end.monthValue-1,end.dayOfMonth).show()
                    } else { days=listOf(1,2,3,5)[i]; redrawDate() }
                }.show()
        }
        body.addView(label("Quando?")); body.addView(dateButton)
        val details=LinearLayout(context).apply { orientation=LinearLayout.VERTICAL; visibility=View.GONE }
        val category=spinner(categories.map { it.label })
        val note=EditText(context).apply {
            applyGe360Input(); hint="Nota, materiali da portare, dettagli…"; minLines=2
            filters=arrayOf(android.text.InputFilter.LengthFilter(2000))
        }
        val owner=EditText(context).apply {
            applyGe360Input(); hint="Referente (facoltativo)"; isSingleLine=true
            filters=arrayOf(android.text.InputFilter.LengthFilter(120))
        }
        details.addView(durationButton); details.addView(label("Categoria")); details.addView(category)
        details.addView(owner); details.addView(note)
        val toggle=context.geSecondaryButton("+ Dettagli facoltativi") {}
        toggle.setOnClickListener {
            details.visibility=if(details.visibility==View.VISIBLE) View.GONE else View.VISIBLE
            toggle.text=if(details.visibility==View.VISIBLE) "− Dettagli facoltativi" else "+ Dettagli facoltativi"
        }
        body.addView(toggle); body.addView(details)
        val error=label("").apply { visibility=View.GONE; setTextColor(Ge360Brand.Danger) }
        body.addView(error)
        val dialog=MaterialAlertDialogBuilder(context).setTitle("Nuova attività")
            .setView(ScrollView(context).apply { addView(body) })
            .setPositiveButton("Salva",null).setNeutralButton("Salva e altra",null).setNegativeButton("Annulla",null).create()
        var session=QuickTaskSubmission()
        var busy=false
        fun enableTree(v:View,enabled:Boolean) {
            v.isEnabled=enabled
            if(v is ViewGroup) for(i in 0 until v.childCount) enableTree(v.getChildAt(i),enabled)
        }
        fun buttons(enabled:Boolean) {
            listOf(AlertDialog.BUTTON_POSITIVE,AlertDialog.BUTTON_NEUTRAL,AlertDialog.BUTTON_NEGATIVE).forEach { dialog.getButton(it).isEnabled=enabled }
        }
        dialog.setOnShowListener {
            fun save(another:Boolean) {
                if(busy) return
                val scope=scopes.getOrNull(site.selectedItemPosition)?.first.orEmpty()
                if(scope.isBlank()) { error.text="Scegli un cantiere o attività aziendale"; error.visibility=View.VISIBLE; return }
                if(title.text.isBlank()) { title.error="Scrivi cosa devi fare"; return }
                val request=session.freeze(scope,title.text.toString(),date,days,
                    categories[category.selectedItemPosition.coerceIn(0,categories.lastIndex)],note.text.toString(),owner.text.toString())
                busy=true; dialog.setCancelable(false); enableTree(body,false); buttons(false)
                error.text="Salvataggio…"; error.visibility=View.VISIBLE
                submit(request) { result ->
                    busy=false
                    if(dialog.isShowing) {
                        dialog.setCancelable(true); buttons(true)
                        result.onSuccess {
                            if(!another) dialog.dismiss()
                            else {
                                session=QuickTaskSubmission()
                                enableTree(body,true)
                                title.setText(""); note.setText(""); owner.setText("")
                                category.setSelection(0); days=1; redrawDate()
                                details.visibility=View.GONE; toggle.text="+ Dettagli facoltativi"
                                error.visibility=View.GONE; title.requestFocus()
                            }
                        }.onFailure {
                            error.text="Salvataggio non confermato. Riprova con gli stessi dati o annulla e verifica il calendario."
                            error.visibility=View.VISIBLE
                            // Keep frozen payload and disabled inputs; cancel remains explicit.
                        }
                    }
                }
            }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener { save(false) }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { save(true) }
            title.requestFocus()
            dialog.window?.setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE or WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE)
        }
        dialog.show()
        return dialog
    }
}
