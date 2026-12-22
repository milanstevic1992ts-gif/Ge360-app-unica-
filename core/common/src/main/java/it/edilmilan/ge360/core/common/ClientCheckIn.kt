package it.edilmilan.ge360.core.common

import java.time.LocalDateTime
import java.time.LocalTime

/**
 * «Segna com'è andata»: che contatto e' stato, com'era il cliente, che cosa ha
 * fatto o detto e che cosa gli e' stato promesso. Vale per chi tratta e per chi
 * ha il cantiere aperto. Regole pure, con test ([ClientCheckInTest]).
 */
object ClientCheckIn {
    /** [kind] e [source] sono quelli gia' usati nella cronologia del cliente: non si cambiano. */
    enum class Contact(val label: String, val kind: String, val source: String) {
        SURVEY("Sopralluogo", "Sopralluogo", "Di persona"),
        SITE("Visita in cantiere", "Lavori in corso", "Di persona"),
        CALL("Telefonata", "Telefonata", "Telefonata"),
        WHATSAPP("WhatsApp", "Messaggio", "WhatsApp"),
        EMAIL("Email", "Messaggio", "Email")
    }

    /** Con il cantiere aperto il primo e' la visita, prima e' il sopralluogo. */
    fun contacts(working: Boolean): List<Contact> =
        Contact.values().filter { it != if (working) Contact.SURVEY else Contact.SITE }

    private val beforeWork = listOf(ClientMind.Reaction.ASKS_TIMES, ClientMind.Reaction.PRICE_WORRY, ClientMind.Reaction.CHECKS)

    /** Prima dei lavori non ha senso chiedere se contesta o se paga puntuale. */
    fun reactions(working: Boolean): List<ClientMind.Reaction> =
        if (working) ClientMind.Reaction.values().filter {
            it !in ClientMind.Reaction.IMPRESSIONS && it != ClientMind.Reaction.RESOLVED } else beforeWork

    enum class Promise(val label: String, val task: String) {
        NONE("Niente", ""),
        CALL("Richiamare", "richiamare"),
        ESTIMATE("Mandare il preventivo", "mandare il preventivo"),
        PRICE("Dare un prezzo", "dare un prezzo"),
        DATE("Dare una data", "dare una data"),
        OTHER("Altro", "")
    }

    /** Il testo della promessa; vuoto se manca, e allora non si salva. */
    fun promiseText(promise: Promise, other: String): String =
        if (promise == Promise.OTHER) other.trim().take(200) else promise.task

    fun taskTitle(clientName: String, text: String): String =
        "Promesso a " + clientName.trim().ifBlank { "cliente" } + ": " + text

    data class Due(val label: String, val at: LocalDateTime)

    /** "Entro stasera" solo se c'e' ancora almeno un'ora di tempo. */
    fun dueOptions(now: LocalDateTime): List<Due> = listOfNotNull(
        Due("Entro stasera", now.toLocalDate().atTime(EVENING)).takeIf { !it.at.isBefore(now.plusHours(1)) },
        Due("Domani", now.toLocalDate().plusDays(1).atTime(MORNING)),
        Due("Fra 3 giorni", now.toLocalDate().plusDays(3).atTime(MORNING)))

    /**
     * Le reazioni nell'ordine in cui vanno salvate: prima l'impressione, poi i fatti.
     * L'umore segue soprattutto l'ultima, e un fatto dice piu' di un'impressione.
     */
    fun ordered(impression: ClientMind.Reaction?, facts: Collection<ClientMind.Reaction>): List<ClientMind.Reaction> =
        listOfNotNull(impression) + ClientMind.Reaction.values().filter { it in facts && it !in ClientMind.Reaction.IMPRESSIONS }
            .sortedByDescending { it.weight }

    /** Riga della cronologia: la nota, o in mancanza quello che e' stato toccato. */
    fun description(contact: Contact, reactions: List<ClientMind.Reaction>, note: String): String =
        note.trim().take(NOTE_MAX).ifEmpty { reactions.joinToString(" · ") { it.label }.ifEmpty { contact.label } }

    const val NOTE_MAX = 2000
    private val EVENING = LocalTime.of(18, 0)
    private val MORNING = LocalTime.of(9, 0)
}
