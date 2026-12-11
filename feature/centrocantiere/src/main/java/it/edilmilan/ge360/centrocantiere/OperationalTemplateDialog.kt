package it.edilmilan.ge360.centrocantiere

import android.widget.CheckBox
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AlertDialog
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import it.edilmilan.ge360.cantieri.JobsiteRecord
import it.edilmilan.ge360.cantieri.JobsiteStore
import it.edilmilan.ge360.core.common.ui.*
import java.util.UUID

/** Explicit preview, local library and editing. Ordered lines are the sequence. */
internal class OperationalTemplateDialog(private val host:AppCompatActivity,private val job:JobsiteRecord,
    private val refreshed:()->Unit) {
    private data class Library(val custom:List<OperationalTemplate>,val existing:List<WorkflowTask>)
    fun show() {
        host.geLoad(work={
            JobsiteWorkflowStore(host.applicationContext).use { Library(it.customOperationalTemplates(),it.tasks(job.ge360Id)) }
        }) { result ->
            result.onSuccess { lib ->
                val models=OperationalTemplatePolicy.builtIns()+lib.custom
                val labels=listOf("+ Crea modello personalizzato")+models.map { it.title+" · "+it.steps.size+" attività" }
                MaterialAlertDialogBuilder(host).setTitle("Libreria modelli")
                    .setItems(labels.toTypedArray()) { _,i ->
                        if(i==0) edit(null,false) else choose(models[i-1],lib)
                    }.setNegativeButton("Chiudi",null).show()
            }.onFailure { message("Libreria non disponibile") }
        }
    }
    private fun choose(model:OperationalTemplate,lib:Library) {
        val custom=lib.custom.any { it.uuid==model.uuid }
        val actions=listOf("Anteprima e applica","Duplica e personalizza")+(if(custom) listOf("Modifica modello salvato") else emptyList())
        MaterialAlertDialogBuilder(host).setTitle(model.title).setItems(actions.toTypedArray()) { _,i ->
            when(i) { 0->preview(model,lib.existing); 1->edit(model,false); else->edit(model,true) }
        }.setNegativeButton("Annulla",null).show()
    }
    private fun edit(model:OperationalTemplate?,same:Boolean) {
        val box=LinearLayout(host).apply { orientation=LinearLayout.VERTICAL; setPadding(host.dp(16),host.dp(8),host.dp(16),host.dp(8)) }
        val name=EditText(host).apply { hint="Nome modello"; setText(if(same) model?.title.orEmpty() else model?.title?.let { it+" · copia" }.orEmpty()) }
        val lines=EditText(host).apply {
            hint="Una lavorazione per riga"; minLines=5
            setText(model?.steps?.joinToString("\n") { (if(it.technicalCheck) "VERIFICA: " else "")+it.spec.title }.orEmpty())
        }
        val sequence=CheckBox(host).apply { text="Ogni lavorazione dipende dalla precedente"; isChecked=model?.sequential ?: true }
        box.addView(name)
        box.addView(TextView(host).apply { text="Aggiungi, elimina o riordina le righe. Anteponi VERIFICA: per un controllo tecnico da confermare realmente." })
        box.addView(lines); box.addView(sequence)
        val dialog=MaterialAlertDialogBuilder(host).setTitle("Personalizza modello")
            .setView(ScrollView(host).apply { addView(box) }).setNegativeButton("Annulla",null).setPositiveButton("Salva",null).create()
        dialog.setOnShowListener { dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val steps=lines.text.toString().lines().map { it.trim() }.filter { it.isNotBlank() }.map { line ->
                val check=line.startsWith("VERIFICA:",true)
                val title=if(check) line.substringAfter(":").trim() else line
                val old=model?.steps?.firstOrNull { it.spec.title==title }
                OperationalTemplateStep(old?.spec ?: WorkflowTaskTemplate("Lavorazioni",title,
                    if(check) "Verificare le condizioni reali prima di confermare." else ""),old?.days ?: 0,check)
            }
            val draft=OperationalTemplate(if(same) model!!.uuid else UUID.randomUUID().toString(),name.text.toString().trim(),steps,sequence.isChecked)
            val validation=runCatching { OperationalTemplatePolicy.validate(draft) }
            if(validation.isFailure) { name.error=validation.exceptionOrNull()?.message ?: "Modello non valido"; return@setOnClickListener }
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled=false
            host.geLoad(work={JobsiteWorkflowStore(host.applicationContext).use { it.saveOperationalTemplate(draft,if(same) model?.revision else null) }}) { result ->
                result.onSuccess { saved -> dialog.dismiss(); message("Modello salvato"); show() }
                    .onFailure { dialog.getButton(AlertDialog.BUTTON_POSITIVE).isEnabled=true; message(it.message ?: "Salvataggio non riuscito") }
            }
        } }
        dialog.show()
    }
    private fun preview(model:OperationalTemplate,existing:List<WorkflowTask>) {
        val conflicts=OperationalTemplatePolicy.conflicts(model,existing)
        val content=model.steps.mapIndexed { i,step ->
            (i+1).toString()+". "+step.spec.title+(if(step.technicalCheck) " · verifica reale" else "")
        }.joinToString("\n")
        val builder=MaterialAlertDialogBuilder(host).setTitle("Applica "+model.title)
            .setMessage(content+"\n\n"+(if(model.sequential) "Sequenza con precedenze." else "Attività indipendenti.")+
                " Nessuna data o durata viene dedotta."+
                if(conflicts.isEmpty()) "" else "\n\nGià presenti: "+conflicts.joinToString(", ")+". Personalizza prima di applicare.")
            .setNegativeButton("Annulla",null)
        if(conflicts.isEmpty()) builder.setPositiveButton("Conferma e applica") { _,_ ->
            host.geLoad(work={
                val app=host.applicationContext
                val fresh=JobsiteStore(app).use { it.getByGe360Id(job.ge360Id) } ?: error("Cantiere non presente")
                require(fresh.status!=JobsiteStore.STATUS_ARCHIVED && fresh.status!=JobsiteStore.STATUS_COMPLETED)
                JobsiteWorkflowStore(app).use { it.applyOperationalTemplate(fresh,model) }
            }) { result ->
                result.onSuccess { message(it.toString()+" attività aggiunte"); refreshed() }
                    .onFailure { message(it.message ?: "Applicazione non riuscita") }
            }
        } else builder.setNeutralButton("Personalizza") { _,_ -> edit(model,false) }
        builder.show()
    }
    private fun message(text:String) { android.widget.Toast.makeText(host,text,android.widget.Toast.LENGTH_LONG).show() }
}
