# STEP 78 · Jarvis nelle operazioni

Jobber Voice beta collega le richieste in cantiere a calendario e preventivi. È un servizio commerciale soggetto ai termini Jobber. Il riferimento riguarda il percorso utente, senza integrazione, account o codice copiato. [Guida Jobber](https://help.getjobber.com/en/articles/jobber-ai-voice-and-chat-beta/)

Home Assistant Assist associa un intento a parametri validati e a un gestore. GE360 può ottenere questa distinzione con scelte locali esplicite e i tipi dei moduli già disponibili. [Intent](https://contributors.home-assistant.io/core/internals/intents/) · [Licenza Apache 2.0 del core](https://github.com/home-assistant/core/blob/dev/LICENSE.md)

Ollama supporta risposte vincolate a uno schema JSON. Lo schema disciplina la forma, mentre identità, conflitti e consenso richiedono controlli applicativi. Il runtime è MIT e la licenza del modello va verificata separatamente. [Structured outputs](https://docs.ollama.com/capabilities/structured-outputs) · [Licenza runtime](https://github.com/ollama/ollama/blob/main/LICENSE)

Nel briefing offline, le righe provengono da JobsiteWorkflowStore e DailyStore. Le scelte per trasporto e preventivi aprono rispettivamente il compositore QuickCapture e l’editor del preventivo a corpo, con prezzo vuoto. Le proposte di data usano SmartSchedulingPolicy e la modifica effettiva resta nel calendario operativo. Il protocollo Jarvis esistente accetta proposte specifiche per memoria e promemoria. Tutti i nuovi percorsi sono locali, senza costo per chiamata o dipendenza runtime aggiuntiva. La ricerca libera vocale continua a richiedere il controllo della trascrizione.

Le prove sintetiche comprendono il riavvio del percorso preventivo dopo annullamento con importo 3500 e verifica dell’archivio vuoto. Il test JVM dell’editor utilizza Robolectric nella versione già adottata da Agenda. Restano da provare microfono, dispositivo Android e collegamento Ollama fisico.
