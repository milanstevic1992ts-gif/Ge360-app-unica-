# W02 — Jarvis segretaria

Richiesta di Milan: «domani in via Roma devo portare colla, devo comprare pittura per il cantiere X»: segnarlo, ricordarlo, fare la checklist e chiedere se è stato preso.

- `FieldOrder`: capisce la frase con regole e confronto approssimato, senza modello e senza rete. Cantiere, giorno, azione (aggiungi, togli, fatto, mostra), cose e quantità. Più ordini e più cantieri nella stessa frase. Nel dubbio non esegue.
- `Secretary`: esegue subito nelle liste esistenti (`ToolsStore`, `JobsiteWorkflowStore`) e lascia «Annulla». Se il cantiere non è chiaro lo chiede con i pulsanti.
- `Errands`, `ErrandStore`: per quando serve ogni cosa. Le cose stanno nelle liste; solo le date in `ge360_errands`, che non entra nel backup.
- `ErrandReminders`: 6:45 checklist, 17:30 «hai preso…?» e anteprima di domani. Solo se c'è qualcosa. Sabato, domenica e chiusure: solo le cose segnate per quel giorno. «Non ancora» sposta al primo giorno di lavoro.
- `AssistantLink`: quello che non è un ordine va a ULTRON dal server; le sue risposte e i suoi ordini tornano qui. Un ordine si esegue una volta sola.

Idee prese da altri progetti, senza copiarne il codice: capire prima in locale e passare all'agente il resto (Home Assistant, hassil), annulla dopo ogni azione (echotasks), commento che risveglia l'agente (Paperclip).

Verificato: tipi con SDK simulato, 1085 test JVM, script di verifica. Da verificare: Gradle, telefono, orari degli avvisi, dettatura, ULTRON vero.
