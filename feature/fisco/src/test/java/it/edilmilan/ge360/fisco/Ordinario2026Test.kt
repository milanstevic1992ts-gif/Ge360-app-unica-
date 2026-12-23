package it.edilmilan.ge360.fisco

import org.junit.Assert.*
import org.junit.Test

class Ordinario2026Test {
    private val zero = Ordinario2026.Dati(0,0,0,0,0,null,0,0,0,0,0,0,0)
    private fun stima(ricavi: Long) = Ordinario2026.calcola(zero.copy(ricavi = ricavi))

    @Test fun scaglioni() {
        assertEquals(644000L, stima(2800000).irpefLorda)
        assertEquals(1370000L, stima(5000000).irpefLorda)
        assertEquals(1800000L, stima(6000000).irpefLorda)
    }

    @Test fun addizionali() {
        assertEquals(0L, stima(1250000).trieste)
        assertEquals(10000L, stima(1250001).trieste)
        assertEquals(10500L, stima(1500000).fvg)
        assertEquals(18450L, stima(1500001).fvg)
        val r = Ordinario2026.calcola(zero.copy(ricavi=2000000, detrazioni=460000))
        assertEquals(0L, r.trieste + r.fvg)
    }

    @Test fun inps() {
        assertEquals(452136L, stima(0).inps)
        assertEquals(452136L, stima(1880800).inps)
        assertEquals(1350120L, stima(5622400).inps)
        assertEquals(1350145L, stima(5622500).inps)
        assertEquals(3001895L, stima(15000000).inps)
    }

    @Test fun perdita() {
        val r = Ordinario2026.calcola(zero.copy(costiDeducibili=300000, altriRedditi=100000))
        assertEquals(-300000L, r.redditoImpresa)
        assertEquals(100000L, r.imponibile)
        assertEquals(452136L, r.inps)
    }

    @Test fun creditiSeparati() {
        val r = Ordinario2026.calcola(zero.copy(ivaDebito=10000, ivaDetraibile=20000,
            creditoIvaIniziale=3000, ivaVersata=2000, riserva=100000, imposteVersate=20000))
        assertEquals(-15000L, r.saldoIva)
        assertEquals(352136L, r.daAccantonare)
    }

    @Test fun pagamentiDistinti() {
        val r = Ordinario2026.calcola(zero.copy(ricavi=3000000, costiDeducibili=500000,
            oneriInclusaInpsPagata=500000, inpsConfermata=600000, inpsVersata=400000,
            imposteVersate=100000, ivaDebito=60000, ivaDetraibile=30000, riserva=900000))
        assertEquals(2000000L, r.imponibile)
        assertEquals(400600L, r.saldoImposte)
        assertEquals(630600L, r.daCoprire)
        assertEquals(0L, r.daAccantonare)
    }

    @Test fun importi() {
        assertEquals(120050L, Ordinario2026.centesimi("1200,5"))
        listOf("", "-5", "1.000", "NaN", "1,3.0").forEach {
            assertTrue(runCatching { Ordinario2026.centesimi(it) }.isFailure)
        }
    }
}
