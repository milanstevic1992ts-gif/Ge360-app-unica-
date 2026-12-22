package it.edilmilan.ge360.fisco

import android.app.AlertDialog
import android.content.Intent
import it.edilmilan.ge360.scanner.ScannerActivity
import android.content.Context
import android.net.Uri
import android.text.InputType
import android.widget.*
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import it.edilmilan.ge360.scanner.DocumentStore
import it.edilmilan.ge360.spese.*
import java.math.BigDecimal
import java.time.LocalDate
import java.util.concurrent.Executors

internal class RegistroFisco(
    private val a: AppCompatActivity,
    private val aggiorna: () -> Unit,
    private val trasferisci: (Map<String,Long>) -> Unit
) {
    private val worker = Executors.newSingleThreadExecutor()
    private val prefs = a.getSharedPreferences("fatture2026", Context.MODE_PRIVATE)
    private val picker = a.registerForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) carica(uri)
    }
    private val stato = TextView(a)
    private val elenco = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
    private val box = LinearLayout(a).apply {
        orientation = LinearLayout.VERTICAL
        val p = (14 * resources.displayMetrics.density).toInt()
        setPadding(p,p,p,p)
    }
    private val piva = input("La tua partita IVA", prefs.getString("piva","").orEmpty())
    private var generazione = 0
    fun chiudi() = worker.shutdown()
    private fun avviso(msg: String) = Toast.makeText(a,msg,Toast.LENGTH_LONG).show()
    private fun input(t: String, s: String = "") = EditText(a).apply {
        hint = t
        inputType = InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_FLAG_DECIMAL
        setText(s)
    }
    private fun bottone(t: String, run: () -> Unit) = MaterialButton(a).apply {
        text = t
        isAllCaps = false
        setOnClickListener { run() }
    }
    private fun testo(t: String) = TextView(a).apply { text = t; textSize = 15f }
    private var fir = emptyList<CostiFir.Voce>()
    private var proprietari = emptyMap<String,String>()
    private fun db() = a.openOrCreateDatabase("registro_fatture_2026.db", Context.MODE_PRIVATE, null).also {
        it.execSQL("CREATE TABLE IF NOT EXISTS fir_fatture (documento TEXT PRIMARY KEY, fattura TEXT NOT NULL, revisione INTEGER NOT NULL, importo INTEGER NOT NULL)")
        it.execSQL("CREATE TABLE IF NOT EXISTS fatture (chiave TEXT PRIMARY KEY, titolare TEXT NOT NULL, xml BLOB NOT NULL, costo INTEGER, iva INTEGER)")
    }
    private fun esegui(task: () -> Unit) {
        worker.execute {
            try { task() } catch (e: Exception) {
                val messaggio = if (e is PossibleDuplicateExpense) "Possibile duplicato. Controlla il movimento in Spese."
                    else if (e is IllegalArgumentException && e.message?.length in 5..150)
                    e.message!! else "Operazione non riuscita. Controlla documento, importi e archivio."
                ui { if (stato.text == "Controllo archivio…") stato.text = "Archivio da ricontrollare"; avviso(messaggio) }
            }
        }
    }
    private fun ui(task: () -> Unit) = a.runOnUiThread { if (!a.isFinishing && !a.isDestroyed) task() }
    fun pannello(): LinearLayout {
        box.addView(testo("Fatture e cassa · 2026").apply { textSize = 19f })
        box.addView(testo("XML singolo da Aruba · acquisto o vendita riconosciuti dalla partita IVA. Il documento non registra un pagamento."))
        box.addView(piva)
        box.addView(bottone("Carica fattura XML") {
            val id = piva.text.toString().trim()
            if (!id.matches(Regex("[0-9]{11}"))) avviso("Inserisci 11 cifre")
            else {
                prefs.edit().putString("scelta",id).apply()
                picker.launch(arrayOf("*/*"))
            }
        })
        box.addView(stato)
        box.addView(bottone("Verifica fatture, DDT e FIR") { aggiornaRegistro(true) })
        box.addView(bottone("Costi FIR · smaltimenti") { costiFir(null) })
        box.addView(elenco)
        box.addView(bottone("Cassa contanti · entrata / uscita") { cassa() })
        return box
    }

    private fun carica(uri: Uri) {
        val id = prefs.getString("scelta","").orEmpty()
        esegui {
            val bytes = a.contentResolver.openInputStream(uri)!!.use { stream ->
                val out = java.io.ByteArrayOutputStream()
                val buf = ByteArray(8192)
                while (true) {
                    val n = stream.read(buf)
                    if (n < 0) break
                    require(out.size()+n <= 1600000) { "XML troppo grande, massimo 1,6 MB" }
                    out.write(buf,0,n)
                }
                out.toByteArray()
            }
            val f = FatturaXml.leggi(bytes.decodeToString(throwOnInvalidSequence=true), id)
            ui {
                AlertDialog.Builder(a).setTitle(if (f.vendita) "Emessa · ricavo" else "Ricevuta · acquisto")
                    .setMessage("${f.nome}\nN. ${f.numero} · ${f.data}\nTotale ${FatturaXml.euro(f.totale)}\nPartita IVA azienda $id\nArchivia per il controllo?")
                    .setNegativeButton("Annulla",null).setPositiveButton("Archivia") { _,_ -> esegui {
                        db().use { db ->
                            db.beginTransaction()
                            try {
                                db.rawQuery("SELECT titolare,chiave FROM fatture",null).use { c ->
                                    while (c.moveToNext()) {
                                        require(c.getString(0)==id) { "Archivio associato a un’altra partita IVA" }
                                        require(c.getString(1)!=f.chiave) { "Fattura già archiviata" }
                                    }
                                }
                                db.execSQL("INSERT INTO fatture(chiave,titolare,xml) VALUES(?,?,?)",arrayOf(f.chiave,id,bytes))
                                db.setTransactionSuccessful()
                            } finally { db.endTransaction() }
                        }
                        prefs.edit().putString("piva",id).apply()
                        ui { piva.setText(id); aggiornaRegistro(true) }
                    } }.show()
            }
        }
    }

    private data class Riga(val f: FatturaXml, val costo: Long?, val iva: Long?, val esito: FatturaXml.Esito)
    fun aggiornaRegistro(apri: Boolean = elenco.childCount > 0) {
        val seq = ++generazione
        elenco.removeAllViews()
        stato.text = "Controllo archivio…"
        esegui {
            val archivio = DocumentStore(a).use { it.list() }
            val voci = FinanceStore(a).use { CostiFir.elenco(archivio,it.all()) }
            val legami = mutableMapOf<String,String>()
            val cambiati = mutableSetOf<String>()
            val perId = voci.associateBy { it.id }
            val righe = mutableListOf<Riga>()
            db().use { db ->
                db.rawQuery("SELECT documento,fattura,revisione,importo FROM fir_fatture",null).use { c ->
                    while(c.moveToNext()) {
                        val id = c.getString(0)
                        val key = c.getString(1)
                        legami[id] = key
                        val voce = perId[id]
                        if (voce == null || voce.doc.updatedAt != c.getLong(2) || voce.cents != c.getLong(3))
                            cambiati.add(key)
                    }
                }
                db.rawQuery("SELECT titolare,xml,costo,iva FROM fatture ORDER BY rowid DESC",null).use { c ->
                    while(c.moveToNext()) {
                        val f = FatturaXml.leggi(c.getBlob(1).decodeToString(), c.getString(0))
                        righe.add(Riga(f, if(c.isNull(2)) null else c.getLong(2),
                            if(c.isNull(3)) null else c.getLong(3), f.verifica(archivio)))
                    }
                }
            }
            val usi = righe.filterNot { it.f.vendita }.flatMap { r -> r.f.bolle.map { r.f.partita to it } }
                .groupingBy { it }.eachCount()
            val lista = righe.map { r ->
                val ids = legami.filterValues { it == r.f.chiave }.keys
                if (r.f.chiave in cambiati)
                    r.copy(esito=FatturaXml.Esito(false,"FIR cambiato o assente · ricontrolla i collegamenti"))
                else if (ids.isNotEmpty())
                    r.copy(esito=CostiFir.verifica(r.f.totale,ids,voci))
                else if (!r.f.vendita && r.f.bolle.any { usi[r.f.partita to it]!! > 1 })
                    r.copy(esito=FatturaXml.Esito(false,"DDT citato anche in un’altra fattura")) else r
            }
            ui { if (seq == generazione) {
                fir = voci
                proprietari = legami
                mostra(lista,apri)
            } }
        }
    }
    private fun mostra(lista: List<Riga>, apri: Boolean) {
        val ok = lista.filter { it.esito.ok && it.costo != null && it.iva != null }
        val valori = mapOf("ricavi" to ok.filter { it.f.vendita }.sumOf { it.f.netto },
            "debito" to ok.filter { it.f.vendita }.sumOf { it.f.iva },
            "costi" to ok.filterNot { it.f.vendita }.sumOf { it.costo!! },
            "credito" to ok.filterNot { it.f.vendita }.sumOf { it.iva!! })
        stato.text = "${ok.size} confermate · ${lista.size-ok.size} da verificare\n" +
            "Ricavi ${FatturaXml.euro(valori.getValue("ricavi"))} · Costi ${FatturaXml.euro(valori.getValue("costi"))}"
        if (!apri || lista.isEmpty()) return
        elenco.addView(bottone("Chiudi elenco") { elenco.removeAllViews() })
        if (ok.isNotEmpty()) elenco.addView(bottone("Riporta totali nella stima") {
            AlertDialog.Builder(a).setTitle("Sostituire quattro campi?")
                .setMessage("Solo ${ok.size} fatture confermate, ${lista.size-ok.size} escluse. Ricavi, costi, IVA a debito e detraibile sostituiranno i valori manuali. Reintegra eventuali altre voci prima di salvare.")
                .setNegativeButton("Annulla",null).setPositiveButton("Precompila") { _,_ ->
                    trasferisci(valori)
                    elenco.removeAllViews()
                    avviso("Controlla la stima ordinaria e ricalcola")
                }.show()
        })
        lista.forEach { r ->
            val f = r.f
            elenco.addView(testo("\n${if(f.vendita) "Emessa" else "Ricevuta"} · ${f.nome}\n${f.numero} · ${f.data} · ${FatturaXml.euro(f.totale)}\n${r.esito.testo}"))
            if (!f.vendita && f.bolle.isEmpty())
                elenco.addView(bottone(if (f.chiave in proprietari.values) "Controlla FIR collegati" else "Collega costi FIR") { costiFir(f) })
            if (r.esito.ok) elenco.addView(bottone(if (r.costo==null) "Verifica per Fisco" else "Confermata · modifica") { verifica(r) })
        }
    }

    private fun costiFir(f: FatturaXml?) {
        val voci = fir
        val collegati = proprietari
        val scelte = if (f == null) mutableSetOf() else collegati.filterValues { it == f.chiave }.keys.toMutableSet()
        val panel = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val esito = testo("")
        fun mostraSomma() {
            if (f != null) esito.text = if (scelte.isEmpty()) "Nessun FIR selezionato"
                else CostiFir.verifica(f.totale,scelte,voci).testo
        }
        if (f == null) {
            panel.addView(testo("Indica il costo IVA inclusa nello Scanner. Per la verifica apri la fattura di acquisto e scegli Collega costi FIR."))
            val validi = voci.filter { it.doc.documentDate.startsWith("2026-") && it.cents != null }
            panel.addView(testo("Totale FIR 2026 con costo valido · " + FatturaXml.euro(validi.sumOf { it.cents!! })))
            validi.groupBy { it.doc.jobsiteId }.values.forEach { gruppo ->
                val d = gruppo.first().doc
                val nome = (d.jobsiteCode+" "+d.jobsiteTitle).trim().ifBlank { d.jobsiteId.ifBlank { "Senza cantiere" } }
                panel.addView(testo(nome+" · "+FatturaXml.euro(gruppo.sumOf { it.cents!! })))
            }
            panel.addView(bottone("Scansiona FIR") {
                a.startActivity(Intent(a,ScannerActivity::class.java)
                    .putExtra(ScannerActivity.EXTRA_PREFILL_TYPE,"FIR")
                    .putExtra(ScannerActivity.EXTRA_SCAN_NOW,true))
            })
        } else {
            panel.addView(testo("${f.nome} · ${f.numero} · ${FatturaXml.euro(f.totale)}\nVerifica il fornitore e seleziona i FIR fatturati, IVA inclusa. Salva anche per lasciare una differenza in verifica. Nessuna nuova uscita."))
            panel.addView(esito)
            mostraSomma()
        }
        if (voci.isEmpty()) panel.addView(testo("Nessun FIR nello Scanner"))
        val titolo = if (f == null) "Smaltimenti · tutti i cantieri" else "FIR della fattura"
        val dialog = AlertDialog.Builder(a).setTitle(titolo).setView(ScrollView(a).apply { addView(panel) })
            .setNegativeButton("Chiudi",null)
        val controlli = mutableListOf<CheckBox>()
        for (v in voci) {
            val owner = collegati[v.id]
            if (f == null) {
                panel.addView(bottone(v.etichetta + if (owner != null) " · Collegato" else "") {
                    a.startActivity(Intent(a,ScannerActivity::class.java)
                        .putExtra(ScannerActivity.EXTRA_OPEN_DOCUMENT_ID,v.id))
                })
            } else {
                val occupato = owner != null && owner != f.chiave
                val futuro = v.doc.documentDate > f.data
                val check = CheckBox(a).apply {
                    text = v.etichetta + if (occupato) " · Altra fattura" else if (futuro) " · Data successiva" else ""
                    isChecked = v.id in scelte
                    isEnabled = !occupato && ((!futuro && v.cents != null) || isChecked)
                    setOnCheckedChangeListener { _, on ->
                        if (on) scelte.add(v.id) else scelte.remove(v.id)
                        mostraSomma()
                    }
                }
                controlli.add(check)
                panel.addView(check)
            }
        }
        if (f != null) {
            panel.addView(bottone("Deseleziona tutti") {
                scelte.clear()
                controlli.forEach { it.isChecked = false }
                mostraSomma()
            })
            dialog.setPositiveButton("Salva e ricontrolla") { _,_ ->
                val selezione = voci.filter { it.id in scelte }
                if (selezione.size != scelte.size || selezione.any { it.cents == null || it.doc.documentDate > f.data }) {
                    avviso("Rimuovi i FIR mancanti o da correggere prima di salvare")
                } else esegui {
                    db().use { db ->
                        db.beginTransaction()
                        try {
                            db.delete("fir_fatture","fattura=?",arrayOf(f.chiave))
                            for (v in selezione) db.execSQL("INSERT INTO fir_fatture VALUES(?,?,?,?)",
                                arrayOf(v.id,f.chiave,v.doc.updatedAt,v.cents!!))
                            db.execSQL("UPDATE fatture SET costo=NULL,iva=NULL WHERE chiave=?",arrayOf(f.chiave))
                            db.setTransactionSuccessful()
                        } finally { db.endTransaction() }
                    }
                    ui { aggiornaRegistro(true) }
                }
            }
        }
        dialog.show()
    }

    private fun verifica(r: Riga) {
        val f = r.f
        val panel = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        if (!f.vendita && f.bolle.isEmpty() && f.chiave !in proprietari.values) panel.addView(testo("Conferma solo se non ci sono DDT da associare."))
        panel.addView(testo("Imponibile ${FatturaXml.euro(f.netto)} · IVA ${FatturaXml.euro(f.iva)}\n${r.esito.testo}\nVerifica competenza 2026 e trattamento IVA. Per casi speciali lascia in sospeso."))
        val costo = input("Costo",r.costo?.let { BigDecimal.valueOf(it,2).toPlainString() }.orEmpty())
        val iva = input("IVA",r.iva?.let { BigDecimal.valueOf(it,2).toPlainString() }.orEmpty())
        if (!f.vendita) {
            panel.addView(testo("Costo deducibile 2026 in euro"))
            panel.addView(costo)
            panel.addView(testo("IVA detraibile 2026 in euro"))
            panel.addView(iva)
        }
        fun salva(c: Long?, i: Long?) = esegui {
            db().use { it.execSQL("UPDATE fatture SET costo=?,iva=? WHERE chiave=?",arrayOf(c,i,f.chiave)) }
            ui { aggiornaRegistro(true) }
        }
        val dialog = AlertDialog.Builder(a).setTitle("Conferma fiscale").setView(ScrollView(a).apply { addView(panel) })
            .setPositiveButton("Conferma",null).setNegativeButton("Annulla",null)
            .setNeutralButton("Sospendi") { _,_ -> salva(null,null) }.show()
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val c = if(f.vendita) 0L else runCatching { Ordinario2026.centesimi(costo.text.toString()) }.getOrNull()
            val i = if(f.vendita) 0L else runCatching { Ordinario2026.centesimi(iva.text.toString()) }.getOrNull()
            if(c==null || i==null || i>f.iva || c+i>f.totale) avviso("Verifica gli importi rispetto alla fattura")
            else { salva(c,i); dialog.dismiss() }
        }
    }

    private fun cassa() {
        val panel = LinearLayout(a).apply { orientation = LinearLayout.VERTICAL }
        val tipo = Spinner(a).apply { adapter = ArrayAdapter(a,android.R.layout.simple_spinner_dropdown_item,listOf("Entrata","Uscita")) }
        val importo = input("Importo in euro")
        val data = EditText(a).apply { setText(LocalDate.now().toString()) }
        val nota = EditText(a).apply { hint = "Causale e riferimento" }
        val sospeso = CheckBox(a).apply { text = "Documento da integrare" }
        panel.addView(testo("Cassa aziendale visibile in Spese. Registra solo movimenti effettivi non già presenti."))
        listOf(tipo,importo,data,nota,sospeso).forEach { panel.addView(it) }
        val d = AlertDialog.Builder(a).setTitle("Contanti").setView(ScrollView(a).apply { addView(panel) })
            .setPositiveButton("Registra",null).setNegativeButton("Annulla",null).show()
        d.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
            val cents = runCatching { Ordinario2026.centesimi(importo.text.toString()) }.getOrNull()
            val day = runCatching { LocalDate.parse(data.text.toString()) }.getOrNull()
            if (day == null || day.year != 2026 || day.isAfter(LocalDate.now()) || cents==null || cents<=0 || nota.text.isBlank()) {
                avviso("Indica importo positivo, data 2026 non futura e causale")
            } else {
                val record = FinanceRecord(type=if(tipo.selectedItemPosition==0) FinanceType.INCOME else FinanceType.EXPENSE,
                    amount=cents/100.0, date=day.toString(), scope=FinanceScope.BUSINESS, category="Cassa contanti",
                    note=(if(sospeso.isChecked) "[Documento da integrare] " else "") + nota.text.toString().trim())
                d.dismiss()
                esegui {
                    FinanceStore(a).use { it.save(record) }
                    ui { aggiorna(); avviso("Registrato in Spese aziendali") }
                }
            }
        }
    }
}
