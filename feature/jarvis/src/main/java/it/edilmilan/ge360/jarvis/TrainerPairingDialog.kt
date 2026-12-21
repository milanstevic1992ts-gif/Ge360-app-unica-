package it.edilmilan.ge360.jarvis

import it.edilmilan.ge360.core.common.ui.GeSheetBuilder
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Typeface
import android.text.InputType
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import it.edilmilan.ge360.core.bridge.BridgeService
import it.edilmilan.ge360.core.bridge.JsonHttpClient
import it.edilmilan.ge360.core.bridge.SecureBridgeSettings
import it.edilmilan.ge360.core.bridge.SecureTrainerDeviceSettings
import it.edilmilan.ge360.core.bridge.TrainingBridgeClient
import kotlin.concurrent.thread

/**
 * Pairing lato telefono. La registrazione/rotazione/revoca della credenziale resta volutamente
 * locale al server GE360; Android riceve soltanto il token mostrato una volta e lo conserva nel
 * proprio Android Keystore.
 */
class TrainerPairingDialog(
    private val activity: AppCompatActivity,
    private val bridgeSettings: SecureBridgeSettings,
    http: JsonHttpClient = JsonHttpClient(),
    private val onStateChanged: (() -> Unit)? = null
) {
    private val trainerSettings = SecureTrainerDeviceSettings(activity)
    private val training = TrainingBridgeClient(http)
    private var pairingGeneration = 0L
    private var pairingBusy = false

    fun show() {
        val deviceId = trainerSettings.deviceId()
        val root = LinearLayout(activity).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(8), dp(20), dp(4))
        }

        root.addView(TextView(activity).apply {
            text = "ID dispositivo Trainer"
            textSize = 12f
            setTypeface(typeface, Typeface.BOLD)
        })
        val idView = TextView(activity).apply {
            text = deviceId
            textSize = 12f
            setTextIsSelectable(true)
            setPadding(0, dp(5), 0, dp(6))
        }
        root.addView(idView)
        root.addView(MaterialButton(activity).apply {
            text = "COPIA ID DISPOSITIVO"
            setOnClickListener { copyDeviceId(deviceId) }
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(48)))

        root.addView(TextView(activity).apply {
            text = "Sul server GE360 locale registra questo ID come dispositivo Trainer. Il server mostrera' una credenziale una sola volta: incollala qui."
            textSize = 12f
            setPadding(0, dp(10), 0, dp(8))
        })

        val tokenInput = EditText(activity).apply {
            hint = if (trainerSettings.hasTrainerToken()) {
                "Credenziale gia' salvata · lascia vuoto per verificarla"
            } else {
                "Credenziale Trainer trn_..."
            }
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            isSingleLine = true
            isSaveEnabled = false
            importantForAutofill = View.IMPORTANT_FOR_AUTOFILL_NO
            imeOptions = android.view.inputmethod.EditorInfo.IME_FLAG_NO_PERSONALIZED_LEARNING
        }
        root.addView(tokenInput, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(54)))

        val status = TextView(activity).apply {
            text = if (trainerSettings.hasTrainerToken()) {
                "Credenziale protetta nel Keystore · verifica consigliata"
            } else {
                "Telefono non ancora abbinato come Trainer"
            }
            textSize = 12f
            setPadding(0, dp(10), 0, dp(4))
        }
        root.addView(status)

        root.addView(TextView(activity).apply {
            text = "La credenziale Trainer e' separata dal token normale di Jarvis, non viene mostrata dopo il salvataggio e non entra nei backup Android."
            textSize = 12f
            setPadding(0, dp(6), 0, 0)
        })

        val dialog = GeSheetBuilder(activity)
            .setTitle("Dispositivo Trainer")
            .setView(root)
            .setPositiveButton("ABBINA / VERIFICA", null)
            .setNeutralButton("DISACCOPPIA", null)
            .setNegativeButton("CHIUDI", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                pairOrVerify(tokenInput, status)
            }
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                confirmClear(status, tokenInput)
            }
        }
        dialog.setOnDismissListener {
            pairingGeneration++
            pairingBusy = false
            tokenInput.text?.clear()
        }
        dialog.show()
        dialog.window?.addFlags(android.view.WindowManager.LayoutParams.FLAG_SECURE)
    }

    private fun pairOrVerify(tokenInput: EditText, status: TextView) {
        if (pairingBusy) return
        val typed = tokenInput.text.toString().trim()
        tokenInput.text?.clear()
        val server = bridgeSettings.get(BridgeService.JARVIS)
        if (!server.configured || server.token.isBlank() || !server.baseUrl.startsWith("https://",true)) {
            status.text = "Configura prima Jarvis HTTPS con token"; return
        }
        val old = trainerSettings.get()
        val candidate = if (typed.isBlank()) old else old.copy(trainerToken=typed,boundEndpoint=server.baseUrl)
        if (!candidate.paired || candidate.boundEndpoint != server.baseUrl) {
            status.text = "Inserisci una credenziale Trainer per questo server"; return
        }
        pairingBusy = true
        val generation = ++pairingGeneration
        status.text = "Verifica autorizzazione Trainer in corso..."
        thread(name = "ge360-trainer-pairing") {
            val check = runCatching {
                val me = training.me(server,candidate)
                require(me.optString("deviceId") == candidate.deviceId && me.optBoolean("enabled",false)) {
                    "Il server non ha confermato questo dispositivo"
                }
                me
            }
            activity.runOnUiThread {
                if (generation != pairingGeneration || activity.isFinishing || activity.isDestroyed) return@runOnUiThread
                pairingBusy = false
                check.onSuccess { me ->
                    runCatching {
                        require(bridgeSettings.get(BridgeService.JARVIS) == server && trainerSettings.get() == old) {
                            "Configurazione cambiata: ripeti la verifica"
                        }
                        if (typed.isNotBlank()) trainerSettings.saveTrainerToken(typed,server)
                    }.onSuccess {
                        tokenInput.hint = "Credenziale verificata · lascia vuoto per verificarla"
                        status.text = "Trainer autorizzato · credenziale v${me.optInt("credentialVersion",0)}"
                        onStateChanged?.invoke()
                    }.onFailure { status.text = "Abbinamento non salvato: ${it.message}" }
                }.onFailure {
                    status.text = "Verifica non riuscita: controlla credenziale e server. Nessun nuovo token salvato."
                }
            }
        }
    }

    private fun confirmClear(status: TextView, tokenInput: EditText) {
        if (!trainerSettings.hasTrainerToken()) {
            status.text = "Nessuna credenziale Trainer salvata sul telefono"
            return
        }
        AlertDialog.Builder(activity)
            .setTitle("Disaccoppiare questo telefono?")
            .setMessage("Viene cancellata solo la credenziale locale. La revoca definitiva del dispositivo resta disponibile sul server GE360.")
            .setPositiveButton("DISACCOPPIA") { _, _ ->
                pairingGeneration++
                pairingBusy = false
                trainerSettings.clearTrainerToken()
                tokenInput.text?.clear()
                tokenInput.hint = "Credenziale Trainer trn_..."
                status.text = "Credenziale Trainer rimossa dal telefono"
                onStateChanged?.invoke()
            }
            .setNegativeButton("ANNULLA", null)
            .show()
    }

    private fun copyDeviceId(deviceId: String) {
        val clipboard = activity.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        clipboard.setPrimaryClip(ClipData.newPlainText("GE360 Trainer device ID", deviceId))
        Toast.makeText(activity, "ID dispositivo copiato", Toast.LENGTH_SHORT).show()
    }

    private fun safeMessage(error: Throwable): String {
        val message = error.message.orEmpty().trim()
        return when {
            message.isBlank() -> error.javaClass.simpleName
            message.length > 180 -> message.take(180) + "..."
            else -> message
        }
    }

    private fun dp(value: Int): Int = (value * activity.resources.displayMetrics.density).toInt()
}
