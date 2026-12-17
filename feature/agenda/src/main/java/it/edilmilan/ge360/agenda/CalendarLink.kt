package it.edilmilan.ge360.agenda

import android.app.Activity
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.appcompat.app.AppCompatActivity
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import kotlin.concurrent.thread

internal class CalendarLink(private val activity: AppCompatActivity) {
    private val prefs by lazy { activity.getSharedPreferences("calendar-link", Context.MODE_PRIVATE) }
    private val client get() = Identity.getAuthorizationClient(activity)
    private val launcher = activity.registerForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) {
        if (it.resultCode == Activity.RESULT_OK && prefs.getBoolean("enabled", false)) {
            runCatching { sync(client.getAuthorizationResultFromIntent(it.data).accessToken) }
                .onFailure { status("Autorizzazione non disponibile.") }
        }
    }

    fun settings() {
        val enabled = prefs.getBoolean("enabled", false)
        val dialog = MaterialAlertDialogBuilder(activity).setTitle("Google Calendar")
            .setMessage(if (enabled) "Collegamento attivo. Sincronizza manualmente titolo e orario degli appuntamenti di lavoro nel calendario GE360. Le modifiche esterne vengono segnalate come conflitti."
                else "Collegamento disattivato. Attivando invierai titolo e orario degli appuntamenti di lavoro al calendario dedicato GE360. Note, appuntamenti privati e allegati restano locali.")
            .setNegativeButton("Chiudi", null)
            .setPositiveButton(if (enabled) "Sincronizza" else "Attiva e sincronizza") { _, _ ->
                prefs.edit().putBoolean("enabled", true).apply()
                val request = AuthorizationRequest.builder().setRequestedScopes(listOf(
                    Scope("https://www.googleapis.com/auth/calendar.app.created"))).build()
                client.authorize(request).addOnSuccessListener(activity) { result ->
                    if (prefs.getBoolean("enabled", false)) {
                        val resolution = result.pendingIntent
                        if (resolution != null) launcher.launch(IntentSenderRequest.Builder(resolution.intentSender).build())
                        else sync(result.accessToken)
                    }
                }.addOnFailureListener(activity) { status("Accesso non disponibile. Agenda funziona offline.") }
            }
        if (enabled) dialog.setNeutralButton("Scollega") { _, _ ->
            prefs.edit().putBoolean("enabled", false).apply()
            MaterialAlertDialogBuilder(activity).setMessage("Sincronizzazione disattivata. Puoi revocare il consenso nelle connessioni del tuo account Google. Gli appuntamenti sono conservati.")
                .setPositiveButton("Gestisci consenso") { _, _ ->
                    runCatching { activity.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://myaccount.google.com/connections"))) }
                }.setNegativeButton("Chiudi", null).show()
        }
        dialog.show()
    }

    private fun sync(token: String?) {
        if (token.isNullOrBlank()) return status("Autorizzazione mancante.")
        thread {
            val message = runCatching {
                synchronized(lock) {
                    val api = CalendarMirror(token, prefs)
                    api.publish(AgendaStore(activity.applicationContext).list())
                }
            }.getOrElse { "Sincronizzazione interrotta. Verifica accesso e connessione. Agenda è disponibile offline." }
            activity.runOnUiThread { status(message) }
        }
    }

    private fun status(message: String) {
        if (!activity.isFinishing && !activity.isDestroyed)
            MaterialAlertDialogBuilder(activity).setMessage(message).setPositiveButton("Chiudi", null).show()
    }

    companion object { private val lock = Any() }
}
