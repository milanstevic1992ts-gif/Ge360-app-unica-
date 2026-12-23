# W01 — Parla con Jarvis

«Parla con Jarvis» nella schermata Oggi apre `TalkActivity` e ascolta subito, con la finestra di dettatura di Android (`RecognizerIntent`, it-IT).
L'app riceve solo il testo. Nessun ascolto continuo e nessuna parola di attivazione. Il servizio vocale del telefono può usare la rete.

1. `TalkAnswers.question` riconosce con regole fisse: oggi, domani, scadenze, clienti da seguire. Risponde `TalkReader` dai dati del telefono; le scadenze arrivano dal server, con l'ultima copia salvata.
2. Il resto va a Jarvis (`/api/jarvis/text`, `dryRun=true`), con la stessa chat e la stessa sessione di prima.
3. I promemoria si salvano solo dopo la conferma. Se il server non risponde, «ricordami…» passa dalla stessa conferma e resta sul telefono.

La risposta è scritta e, se la domanda è stata dettata, letta con la voce di Android. Si spegne con la casella. Letta: al massimo 600 caratteri.

Verificato: tipi con SDK simulato, 1070 test JVM. Da verificare: Gradle, telefono, dettatura e voce italiana, lettura schermo.
