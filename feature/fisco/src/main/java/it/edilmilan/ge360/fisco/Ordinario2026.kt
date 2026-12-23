package it.edilmilan.ge360.fisco

import java.math.BigDecimal
import java.math.RoundingMode

/** Euro in centesimi. Anno intero, titolare singolo, nessuna agevolazione INPS. */
object Ordinario2026 {
    const val VERSION = "2026.1"
    private const val MIN = 1_880_800L
    private const val SECOND = 5_622_400L
    private const val MAX_POST_1995 = 12_229_500L

    data class Dati(
        val ricavi: Long, val costiDeducibili: Long,
        val altriRedditi: Long, val oneriInclusaInpsPagata: Long,
        val detrazioni: Long, val inpsConfermata: Long?,
        val imposteVersate: Long, val inpsVersata: Long,
        val ivaDebito: Long, val ivaDetraibile: Long,
        val creditoIvaIniziale: Long, val ivaVersata: Long,
        val riserva: Long
    )
    data class Stima(
        val redditoImpresa: Long, val imponibile: Long,
        val irpefLorda: Long, val irpefNetta: Long,
        val fvg: Long, val trieste: Long, val inps: Long,
        val saldoImposte: Long, val saldoInps: Long, val saldoIva: Long,
        val daCoprire: Long, val daAccantonare: Long
    )

    fun centesimi(s: String): Long {
        val raw = s.trim()
        require(Regex("[0-9]{1,10}([.,][0-9]{1,2})?").matches(raw))
        return BigDecimal(raw.replace(',', '.')).movePointRight(2).longValueExact()
    }

    private fun quota(base: Long, puntiBase: Int) =
        BigDecimal.valueOf(base).multiply(BigDecimal.valueOf(puntiBase.toLong(), 4))
            .setScale(0, RoundingMode.HALF_UP).longValueExact()

    fun calcola(d: Dati): Stima = with(d) {
        require(listOf(ricavi, costiDeducibili, altriRedditi, oneriInclusaInpsPagata,
            detrazioni, inpsConfermata ?: 0L, imposteVersate, inpsVersata,
            ivaDebito, ivaDetraibile, creditoIvaIniziale, ivaVersata, riserva)
            .all { it in 0L..999_999_999_999L })
        val reddito = ricavi - costiDeducibili
        // Non compensare automaticamente perdite d'impresa con altri redditi.
        val base = (reddito.coerceAtLeast(0) + altriRedditi - oneriInclusaInpsPagata).coerceAtLeast(0)
        val lorda = quota(base.coerceAtMost(2_800_000), 2300) +
            quota((base - 2_800_000).coerceIn(0, 2_200_000), 3300) +
            quota((base - 5_000_000).coerceAtLeast(0), 4300)
        val netta = (lorda - detrazioni).coerceAtLeast(0)
        val regionale = if (netta == 0L) 0L else quota(base, if (base <= 1_500_000) 70 else 123)
        val comunale = if (netta == 0L || base <= 1_250_000) 0L else quota(base, 80)
        val previdenza = inpsConfermata ?: (744L +
            quota(reddito.coerceIn(MIN, SECOND), 2400) +
            quota((reddito.coerceAtMost(MAX_POST_1995) - SECOND).coerceAtLeast(0), 2500))
        val imposte = netta + regionale + comunale - imposteVersate
        val contributi = previdenza - inpsVersata
        val iva = ivaDebito - ivaDetraibile - creditoIvaIniziale - ivaVersata
        val totale = listOf(imposte, contributi, iva).sumOf { it.coerceAtLeast(0) }
        Stima(reddito, base, lorda, netta, regionale, comunale, previdenza,
            imposte, contributi, iva, totale, (totale - riserva).coerceAtLeast(0))
    }
}
