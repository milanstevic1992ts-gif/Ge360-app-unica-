package it.edilmilan.ge360

import android.content.Context
import android.widget.EditText
import android.widget.LinearLayout
import it.edilmilan.ge360.core.common.ClientProfile
import it.edilmilan.ge360.core.common.GreetingMessage
import it.edilmilan.ge360.core.common.ui.Ge360Brand
import it.edilmilan.ge360.core.common.ui.GeSpace
import it.edilmilan.ge360.core.common.ui.GeType
import it.edilmilan.ge360.core.common.ui.dp
import it.edilmilan.ge360.core.common.ui.geIsAlive
import it.edilmilan.ge360.core.common.ui.geLoad
import it.edilmilan.ge360.core.common.ui.geSecondaryButton
import it.edilmilan.ge360.core.common.ui.geSignatureText
import org.json.JSONArray
import org.json.JSONObject

/**
 * Passo 6 — «Personalizza con Qwen» per gli auguri, con lo stesso gateway del
 * sollecito ([FollowUpAi]).
 *
 * A Qwen vanno solo nome, tipo di lavoro fatto ("il bagno", mai la via),
 * anni da cliente, ricorrenza, tono e profilo. Mai telefono, indirizzo, note o
 * importi. Il testo torna indietro solo se passa [GreetingMessage.rejectAi]:
 * niente prezzi, sconti, offerte o promozioni negli auguri.
 */
internal object GreetingsAi {
    fun prompt(row: GreetingsReader.Row, day: GreetingsReader.Day, tone: GreetingMessage.Tone): JSONArray {
        val facts = GreetingsReader.facts(row.person, row.occasion, day.settings, day.date)
        val profile = ClientProfile.decode(row.person.client.profile)
        val voice = when (tone) {
            GreetingMessage.Tone.FORMAL -> "formale, dai del lei, usa nome e cognome"
            GreetingMessage.Tone.CORDIAL -> "cordiale, dai del lei, usa il nome"
            GreetingMessage.Tone.FRIENDLY -> "amichevole e caldo, dai del tu, usa il nome"
        }
        val system = """
            Sei l'assistente di Milan, titolare di una piccola impresa edile a Trieste (Edil Milan Stevic).
            Scrivi UN breve messaggio WhatsApp di auguri in italiano per un cliente privato.
            Regole: massimo 2 frasi più la firma su una riga a parte, al massimo un'emoji.
            È solo un augurio: niente prezzi, sconti, offerte, promozioni, preventivi o inviti a comprare.
            Non inventare fatti: usa solo quelli forniti. Non scrivere numeri di telefono, indirizzi o link.
            Rispondi SOLO con il testo del messaggio, senza virgolette e senza spiegazioni.
        """.trimIndent()
        val user = buildString {
            appendLine("Ricorrenza: ${row.occasion.label}")
            appendLine("Tono: $voice")
            appendLine("Nome: ${facts.firstName.ifBlank { facts.fullName }}")
            if (tone == GreetingMessage.Tone.FORMAL) appendLine("Nome e cognome: ${facts.fullName}")
            GreetingMessage.jobKind(row.person.job?.title)?.let { appendLine("Lavoro fatto per lui/lei: $it") }
                ?: appendLine("Lavoro fatto: non citarlo")
            if (facts.years >= 2) appendLine("Cliente da ${facts.years} anni")
            profile.summary().takeIf { it.isNotBlank() }?.let { appendLine("Profilo: $it") }
            append("Firma: ").append(facts.signature)
        }
        return JSONArray()
            .put(JSONObject().put("role", "system").put("content", system))
            .put(JSONObject().put("role", "user").put("content", user))
    }

    /** Testo di Qwen gia' controllato, oppure errore con il motivo dello scarto. */
    fun rewrite(context: Context, row: GreetingsReader.Row, day: GreetingsReader.Day, tone: GreetingMessage.Tone): String {
        val text = FollowUpAi.complete(context, prompt(row, day, tone), 200)
        GreetingMessage.rejectAi(text)?.let { error("Proposta di Qwen scartata: $it. Negli auguri niente offerte né prezzi.") }
        return text
    }
}

/** Il tasto Qwen dentro il pannello «Modifica messaggio». */
internal object GreetingsAiPanel {
    fun attach(activity: GreetingsTodayActivity, box: LinearLayout, input: EditText,
               row: GreetingsReader.Row, day: GreetingsReader.Day, tone: () -> GreetingMessage.Tone) {
        val status = activity.geSignatureText("", GeType.BODY_SM).apply { visibility = android.view.View.GONE }
        val configured = FollowUpAi.configured(activity)
        box.addView(activity.geSecondaryButton(if (configured) "✦  Personalizza con Qwen" else "Collega Qwen") {
            if (!FollowUpAi.configured(activity)) {
                FollowUpAi.showSetup(activity) { status.visibility = android.view.View.VISIBLE; status.text = "Qwen collegato: tocca di nuovo per personalizzare" }
                return@geSecondaryButton
            }
            status.visibility = android.view.View.VISIBLE
            status.setTextColor(Ge360Brand.TextSecondary)
            status.text = "Qwen sta scrivendo…"
            activity.geLoad({ GreetingsAi.rewrite(activity, row, day, tone()) }) { result ->
                if (!activity.geIsAlive()) return@geLoad
                result.onSuccess { text ->
                    input.setText(text)
                    status.setTextColor(Ge360Brand.TextSecondary)
                    status.text = "Scritto da Qwen · controllalo prima di inviare"
                }.onFailure {
                    status.setTextColor(Ge360Brand.Danger)
                    status.text = it.message ?: "Qwen non disponibile: resta il messaggio di prima"
                }
            }
        }, LinearLayout.LayoutParams(-1, -2).apply { topMargin = activity.dp(GeSpace.SM) })
        box.addView(status)
        box.addView(activity.geSignatureText("A Qwen vanno solo nome, tipo di lavoro, profilo e tono: mai telefono, indirizzo o importi.",
            GeType.BODY_SM))
    }
}
