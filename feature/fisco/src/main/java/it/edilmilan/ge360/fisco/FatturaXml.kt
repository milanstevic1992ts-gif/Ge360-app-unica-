package it.edilmilan.ge360.fisco

import java.io.StringReader
import java.time.LocalDate
import javax.xml.parsers.SAXParserFactory
import org.xml.sax.Attributes
import org.xml.sax.InputSource
import org.xml.sax.helpers.DefaultHandler
import it.edilmilan.ge360.scanner.ScannerDocument
import java.math.BigDecimal

internal data class Bolla(val numero: String, val data: String)

internal data class FatturaXml(
    val vendita: Boolean, val partita: String, val nome: String, val numero: String,
    val data: String, val netto: Long, val iva: Long, val totale: Long,
    val bolle: List<Bolla>, val differita: Boolean
) {
    val chiave get() = "${if (vendita) "V" else "A"}|${if (vendita) "" else partita}|${data.take(4)}|${numero.uppercase()}"
    data class Esito(val ok: Boolean, val testo: String)
    fun verifica(archivio: List<ScannerDocument>): Esito {
        if (vendita) return Esito(true, "Fattura emessa · ricavo")
        val candidati = archivio.filter { it.type == "DDT" &&
            (it.supplierVat.trim().removePrefix("IT") == partita ||
                (it.supplierVat.isBlank() && it.supplier.trim().equals(nome, true))) }
        if (bolle.isEmpty()) {
            val possibili = candidati.filter { it.documentDate.take(7) == data.take(7) && it.documentDate <= data }
            val importi = possibili.mapNotNull { d ->
                d.totalAmount?.takeIf { it.isFinite() && it > 0 && it < 1e10 }?.let {
                    runCatching { BigDecimal.valueOf(it).movePointRight(2).longValueExact() }.getOrNull()
                }
            }
            val nota = when {
                possibili.isEmpty() -> "nessun candidato nel mese"
                importi.size != possibili.size -> "importi DDT incompleti"
                else -> "${possibili.size} possibili DDT del mese · somma ${euro(importi.sum())} · differenza ${euro(totale-importi.sum())}. Verifica manuale, nessun abbinamento automatico"
            }
            return Esito(!differita, if (differita) "Differita senza riferimenti DDT"
                else "Nessun DDT citato · $nota")
        }
        var somma = 0L
        for (b in bolle) {
            val ref = "DDT ${b.numero} del ${b.data}"
            val d = candidati.singleOrNull { it.documentDate == b.data &&
                it.documentNumber.trim().equals(b.numero, true) }
                ?: return Esito(false, "$ref assente o ambiguo")
            val valore = d.totalAmount?.takeIf { it.isFinite() && it > 0 && it < 1e10 }
                ?: return Esito(false, "$ref senza importo valido")
            val cents = runCatching { BigDecimal.valueOf(valore).movePointRight(2).longValueExact() }
                .getOrNull() ?: return Esito(false, "$ref da correggere")
            somma += cents
        }
        return Esito(somma == totale, "${bolle.size} DDT · somma ${euro(somma)} · differenza ${euro(totale - somma)}")
    }

    companion object {
        fun euro(v: Long) = java.text.NumberFormat.getCurrencyInstance(java.util.Locale.ITALY)
            .format(BigDecimal.valueOf(v, 2))

        fun leggi(xml: String, miaIva: String): FatturaXml {
            require(miaIva.matches(Regex("[0-9]{11}"))) { "Indica la tua partita IVA di 11 cifre" }
            require(xml.length in 1..1600000 && !xml.contains("<!DOCTYPE", true) && '\u0000' !in xml)
            val path = mutableListOf<String>()
            val dati = mutableMapOf<String, MutableList<String>>()
            val campo = StringBuilder()
            var corpi = 0
            var ddt = 0
            var riepiloghi = 0
            val parser = SAXParserFactory.newInstance().apply { isNamespaceAware = true }.newSAXParser()
            parser.parse(InputSource(StringReader(xml.removePrefix("\uFEFF"))), object : DefaultHandler() {
                override fun resolveEntity(publicId: String?, systemId: String?) = throw IllegalArgumentException()
                override fun startElement(uri: String, local: String, q: String, attrs: Attributes) {
                    require(path.size < 40)
                    if (path.isEmpty()) require(local == "FatturaElettronica")
                    if (local == "FatturaElettronicaBody") corpi++
                    if (local == "DatiDDT") ddt++
                    if (local == "DatiRiepilogo") riepiloghi++
                    path.add(local)
                    campo.clear()
                }
                override fun characters(ch: CharArray, start: Int, length: Int) { campo.append(ch, start, length) }
                override fun endElement(uri: String, local: String, q: String) {
                    if (local in setOf("IdCodice","IdPaese","Denominazione","Nome","Cognome","Numero","Data",
                        "TipoDocumento","Divisa","ImportoTotaleDocumento","NumeroDDT","DataDDT","ImponibileImporto","Imposta")) {
                        val value = campo.toString().trim()
                        require(value.length <= 256)
                        dati.getOrPut(path.drop(1).joinToString("/")) { mutableListOf() }.add(value)
                    }
                    campo.clear()
                    path.removeAt(path.lastIndex)
                }
            })
            require(corpi == 1 && riepiloghi in 1..200 && ddt <= 100) { "Serve una sola fattura con riepilogo IVA" }
            fun campo(k: String) = dati[k]?.singleOrNull().orEmpty()
            fun id(ruolo: String): String {
                val p = "FatturaElettronicaHeader/$ruolo/DatiAnagrafici/IdFiscaleIVA/"
                return if (campo(p+"IdPaese") == "IT") campo(p+"IdCodice") else ""
            }
            val fornitore = id("CedentePrestatore")
            val cliente = id("CessionarioCommittente")
            val vendita = fornitore == miaIva
            require(fornitore.matches(Regex("[0-9]{11}")) && vendita.xor(cliente == miaIva)) {
                "Controlla la tua partita IVA e le parti della fattura italiana"
            }
            val ruolo = if (vendita) "CessionarioCommittente" else "CedentePrestatore"
            val an = "FatturaElettronicaHeader/$ruolo/DatiAnagrafici/Anagrafica/"
            val nome = campo(an+"Denominazione").ifBlank { (campo(an+"Nome")+" "+campo(an+"Cognome")).trim() }
            val gen = "FatturaElettronicaBody/DatiGenerali/"
            val doc = gen+"DatiGeneraliDocumento/"
            val tipo = campo(doc+"TipoDocumento")
            val data = LocalDate.parse(campo(doc+"Data"))
            require(tipo in setOf("TD01","TD24","TD25") && campo(doc+"Divisa") == "EUR" && data.year == 2026) {
                "Supportate fatture 2026 TD01, TD24 o TD25 in euro"
            }
            val n = campo(doc+"Numero")
            require(n.isNotBlank() && nome.isNotBlank())
            fun somma(k: String): Long {
                val importi = dati["FatturaElettronicaBody/DatiBeniServizi/DatiRiepilogo/"+k].orEmpty()
                require(importi.size == riepiloghi)
                return importi.sumOf { Ordinario2026.centesimi(it) }
            }
            val netto = somma("ImponibileImporto")
            val iva = somma("Imposta")
            val totale = Ordinario2026.centesimi(campo(doc+"ImportoTotaleDocumento"))
            require(totale > 0 && totale == netto + iva) { "Totale diverso da imponibile più IVA · verifica con lo studio" }
            val numeri = dati[gen+"DatiDDT/NumeroDDT"].orEmpty()
            val date = dati[gen+"DatiDDT/DataDDT"].orEmpty()
            require(numeri.size == ddt && date.size == ddt)
            val bolle = numeri.zip(date).map { (num, day) ->
                require(num.isNotBlank() && !LocalDate.parse(day).isAfter(data))
                Bolla(num.uppercase(),day)
            }.distinct()
            return FatturaXml(vendita, if (vendita) cliente else fornitore, nome, n, data.toString(),
                netto, iva, totale, bolle, tipo != "TD01")
        }
    }
}
