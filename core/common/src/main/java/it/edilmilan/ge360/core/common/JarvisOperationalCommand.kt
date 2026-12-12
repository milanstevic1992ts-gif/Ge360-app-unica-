package it.edilmilan.ge360.core.common

import it.edilmilan.ge360.core.common.economy.EconomicEngine
import java.util.Locale

sealed class JarvisOperationalCommand {
    enum class Section(val heading: String) {
        TOMORROW("PIANO PROPOSTO PER DOMANI"), OVERDUE("ATTIVITÀ ARRETRATE"),
        TODAY("ASSEGNAZIONI DI OGGI"), POSTPONE("PROPOSTE DI RINVIO E RIPIANIFICAZIONE")
    }
    data class Show(val section: Section) : JarvisOperationalCommand()
    object Transport : JarvisOperationalCommand()
    data class Estimate(val cents: Long) : JarvisOperationalCommand()
    data class Clarify(val prompt: String) : JarvisOperationalCommand()

    companion object {
        private val quote = Regex("""(?:prepara (?:un )?)?preventivo a corpo da ([0-9]+(?:,[0-9]{2})?|[1-9][0-9]{0,2}(?:\.[0-9]{3})+,[0-9]{2}) (?:euro|€)""")
        fun parse(input: String): JarvisOperationalCommand {
            val command = input.trim().lowercase(Locale.ITALIAN).replace(Regex("""\s+"""), " ")
            return when (command) {
                "piano di domani", "mostra il piano di domani" -> Show(Section.TOMORROW)
                "arretrati", "attività arretrate", "mostra attività arretrate" -> Show(Section.OVERDUE)
                "assegnazioni di oggi", "mostra assegnazioni di oggi" -> Show(Section.TODAY)
                "trasporto materiali", "prepara trasporto materiali", "portare materiale a un cantiere" -> Transport
                "proponi il rinvio delle attività non completate", "proposta di rinvio" -> Show(Section.POSTPONE)
                else -> {
                    if ("preventivo a corpo" !in command) return Clarify("Scegli un comando tra quelli indicati.")
                    val raw = quote.matchEntire(command)?.groupValues?.get(1)
                    val cents = raw?.let { runCatching {
                        val amount = EconomicEngine.cents(it.replace(".", "").replace(',', '.').toBigDecimal())
                        EconomicEngine.euroDouble(amount)
                        amount
                    }.getOrNull() }
                    if (cents == null) Clarify("Specifica un solo importo totale in euro, ad esempio: preventivo a corpo da 1200,50 euro.")
                    else Estimate(cents)
                }
            }
        }
    }
}
