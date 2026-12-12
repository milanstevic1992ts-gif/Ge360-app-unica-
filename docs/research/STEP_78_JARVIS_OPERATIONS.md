# STEP 78 · Jarvis nelle operazioni

Jobber Voice beta collega le richieste in cantiere a calendario e preventivi. È un servizio commerciale soggetto ai termini Jobber. Il riferimento riguarda il percorso utente, senza integrazione, account o codice copiato. [Guida Jobber](https://help.getjobber.com/en/articles/jobber-ai-voice-and-chat-beta/)

Home Assistant Assist associa un intento a parametri validati e a un gestore. GE360 può ottenere questa distinzione con scelte locali esplicite e i tipi dei moduli già disponibili. [Intent](https://contributors.home-assistant.io/core/internals/intents/) · [Licenza Apache 2.0 del core](https://github.com/home-assistant/core/blob/dev/LICENSE.md)

Ollama supporta risposte vincolate a uno schema JSON. Lo schema disciplina la forma, mentre identità, conflitti e consenso richiedono controlli applicativi. Il runtime è MIT e la licenza del modello va verificata separatamente. [Structured outputs](https://docs.ollama.com/capabilities/structured-outputs) · [Licenza runtime](https://github.com/ollama/ollama/blob/main/LICENSE)

Nel briefing offline, le righe provengono da JobsiteWorkflowStore e DailyStore. Le scelte per trasporto e preventivi aprono rispettivamente il compositore QuickCapture e l’editor del preventivo a corpo, con prezzo vuoto. Le proposte di data usano SmartSchedulingPolicy e la modifica effettiva resta nel calendario operativo. Il protocollo Jarvis esistente accetta proposte specifiche per memoria e promemoria. Tutti i nuovi percorsi sono locali, senza costo per chiamata o dipendenza runtime aggiuntiva. La ricerca libera vocale continua a richiedere il controllo della trascrizione.

Le prove sintetiche comprendono il riavvio del percorso preventivo dopo annullamento con importo 3500 e verifica dell’archivio vuoto. Il test JVM dell’editor utilizza Robolectric nella versione già adottata da Agenda. Restano da provare microfono, dispositivo Android e collegamento Ollama fisico.

Il comando operativo offre il testo e, da Android 12, il pulsante di dettatura se Android segnala un riconoscitore sul dispositivo. Solo il tocco sul pulsante richiede il microfono. Il riconoscitore locale compila il campo modificabile; l’operatore preme Anteprima. In caso di rifiuto, lingua indisponibile o errore, rimane il testo. La dettatura tradizionale del titolo ha un ingresso e un avviso separati. [SpeechRecognizer](https://developer.android.com/reference/android/speech/SpeechRecognizer#createOnDeviceSpeechRecognizer(android.content.Context))

La grammatica chiusa apre le sezioni del briefing o una bozza. Per il trasporto l’operatore sceglie esplicitamente cantiere e data nel compositore. Il preventivo riceve centesimi validati dal motore economico. La prova JVM usa il dialogo di comando condiviso con Jarvis e l’editor reale, con le frasi da 3500 e 3.500,50 euro e annullamento.
