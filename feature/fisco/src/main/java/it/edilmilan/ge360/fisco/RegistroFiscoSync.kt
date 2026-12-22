package it.edilmilan.ge360.fisco

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import it.edilmilan.ge360.scanner.DocumentStore
import it.edilmilan.ge360.scanner.ScannerDocument
import java.util.UUID

internal object ArchivioFatture {
    const val NOME = "registro_fatture_2026.db"

    /** Tabelle solo aggiunte: le due *_sync conservano gli UUID inviati al server. */
    fun apri(context: Context): SQLiteDatabase =
        context.openOrCreateDatabase(NOME, Context.MODE_PRIVATE, null).also {
            it.execSQL("CREATE TABLE IF NOT EXISTS fir_fatture (documento TEXT PRIMARY KEY, fattura TEXT NOT NULL, revisione INTEGER NOT NULL, importo INTEGER NOT NULL)")
            it.execSQL("CREATE TABLE IF NOT EXISTS fatture (chiave TEXT PRIMARY KEY, titolare TEXT NOT NULL, xml BLOB NOT NULL, costo INTEGER, iva INTEGER)")
            it.execSQL("CREATE TABLE IF NOT EXISTS fatture_sync (chiave TEXT PRIMARY KEY, id TEXT NOT NULL UNIQUE, revisione INTEGER NOT NULL, impronta TEXT NOT NULL, aggiornata INTEGER NOT NULL)")
            it.execSQL("CREATE TABLE IF NOT EXISTS fir_sync (documento TEXT NOT NULL, fattura TEXT NOT NULL, id TEXT NOT NULL UNIQUE, PRIMARY KEY(documento, fattura))")
        }
}

/** Riepilogo delle fatture per il Data Hub. Senza XML, partite IVA, nomi, note o percorsi. */
object RegistroFiscoSync {
    private data class Riga(val chiave: String, val xml: FatturaXml, val confermata: Boolean)
    private data class Legame(val documento: String, val chiave: String, val revisione: Long, val importo: Long)
    private data class Noto(val id: String, val revisione: Long, val impronta: String, val aggiornata: Long)

    /** null se non è mai stata archiviata una fattura: il modulo non va inviato vuoto. */
    fun esporta(context: Context): String? {
        val app = context.applicationContext
        if (!app.getDatabasePath(ArchivioFatture.NOME).exists()) return null
        val documenti = DocumentStore(app).use { it.list() }.associateBy { it.ge360Id }
        return ArchivioFatture.apri(app).use { db ->
            db.beginTransaction()
            try {
                val esito = prepara(db, documenti, System.currentTimeMillis())
                db.setTransactionSuccessful()
                esito
            } finally { db.endTransaction() }
        }
    }

    private fun prepara(db: SQLiteDatabase, documenti: Map<String, ScannerDocument>, ora: Long): String? {
        val righe = mutableListOf<Riga>()
        db.rawQuery("SELECT chiave,titolare,xml,costo,iva FROM fatture", null).use { c ->
            while (c.moveToNext()) righe += Riga(c.getString(0),
                FatturaXml.leggi(c.getBlob(2).decodeToString(), c.getString(1)), !c.isNull(3) && !c.isNull(4))
        }
        if (righe.isEmpty()) return null
        val legami = mutableListOf<Legame>()
        db.rawQuery("SELECT documento,fattura,revisione,importo FROM fir_fatture", null).use { c ->
            while (c.moveToNext()) legami += Legame(c.getString(0), c.getString(1), c.getLong(2), c.getLong(3))
        }
        val note = mutableMapOf<String, Noto>()
        db.rawQuery("SELECT chiave,id,revisione,impronta,aggiornata FROM fatture_sync", null).use { c ->
            while (c.moveToNext()) note[c.getString(0)] =
                Noto(c.getString(1), c.getLong(2), c.getString(3), c.getLong(4))
        }
        val quoteNote = mutableMapOf<Pair<String, String>, String>()
        db.rawQuery("SELECT documento,fattura,id FROM fir_sync", null).use { c ->
            while (c.moveToNext()) quoteNote[c.getString(0) to c.getString(1)] = c.getString(2)
        }

        val fatture = mutableListOf<RegistroFiscoExport.Fattura>()
        val quote = mutableListOf<RegistroFiscoExport.Quota>()
        for (r in righe) {
            val noto = note[r.chiave]
            val id = noto?.id ?: UUID.randomUUID().toString()
            val sue = legami.filter { it.chiave == r.chiave }.map { l ->
                val quota = quoteNote[l.documento to l.chiave] ?: UUID.randomUUID().toString().also {
                    db.execSQL("INSERT INTO fir_sync VALUES(?,?,?)", arrayOf<Any>(l.documento, l.chiave, it))
                }
                // FIR eliminato o senza cantiere: la quota parte lo stesso e il server la sospende.
                val doc = documenti[l.documento]
                RegistroFiscoExport.Quota(quota, id, l.documento, l.revisione,
                    doc?.jobsiteId?.takeIf { it.isNotBlank() }, l.importo,
                    doc?.expenseGe360Id?.takeIf { it.isNotBlank() })
            }
            val bozza = RegistroFiscoExport.Fattura(id, noto?.revisione ?: 1, r.xml.vendita, r.xml.numero,
                r.xml.data, r.xml.totale, r.confermata, noto?.aggiornata ?: ora)
            val impronta = RegistroFiscoExport.impronta(bozza, sue)
            val attuale = if (noto == null || noto.impronta == impronta) bozza
                else bozza.copy(revisione = noto.revisione + 1, aggiornata = ora)
            if (noto?.impronta != impronta) db.execSQL("INSERT OR REPLACE INTO fatture_sync VALUES(?,?,?,?,?)",
                arrayOf<Any>(r.chiave, id, attuale.revisione, impronta, attuale.aggiornata))
            fatture += attuale
            quote += sue
        }
        return RegistroFiscoExport.json(fatture, quote).toString()
    }
}
