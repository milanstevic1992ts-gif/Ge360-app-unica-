package it.edilmilan.ge360

import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.widget.EditText

internal class LocalCommandSpeech(private val context: Context) {
    private var active: SpeechRecognizer? = null

    fun available() = Build.VERSION.SDK_INT >= 31 &&
        runCatching { SpeechRecognizer.isOnDeviceRecognitionAvailable(context) }.getOrDefault(false)

    fun stop() {
        val recognizer = active ?: return
        active = null
        try { recognizer.cancel() } finally { recognizer.destroy() }
    }

    fun listen(field: EditText) {
        stop()
        if (Build.VERSION.SDK_INT < 31 || !available()) {
            field.error = "Dettatura locale non disponibile. Scrivi il comando."
            return
        }
        runCatching {
            val recognizer = SpeechRecognizer.createOnDeviceSpeechRecognizer(context)
            active = recognizer
            recognizer.setRecognitionListener(object : RecognitionListener {
                override fun onResults(results: Bundle?) {
                    if (active !== recognizer) return
                    val words = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)?.firstOrNull()?.trim()
                    stop()
                    if (words.isNullOrBlank() || words.length > 240) field.error = "Scrivi o ripeti il comando."
                    else field.setText(words)
                }
                override fun onError(error: Int) {
                    if (active !== recognizer) return
                    stop()
                    field.error = "Dettatura locale interrotta. Puoi scrivere il comando."
                }
                override fun onReadyForSpeech(params: Bundle?) = Unit
                override fun onBeginningOfSpeech() = Unit
                override fun onRmsChanged(rmsdB: Float) = Unit
                override fun onBufferReceived(buffer: ByteArray?) = Unit
                override fun onEndOfSpeech() = Unit
                override fun onPartialResults(results: Bundle?) = Unit
                override fun onEvent(eventType: Int, params: Bundle?) = Unit
            })
            recognizer.startListening(Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                .putExtra(RecognizerIntent.EXTRA_LANGUAGE, "it-IT"))
        }.onFailure {
            stop()
            field.error = "Dettatura locale non disponibile. Scrivi il comando."
        }
    }
}
