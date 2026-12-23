# C01 — Registro fatture e spese aziendali verso JARVIS

Claude, 22 dicembre 2026. Base 7af355e. Contratto: `docs/C01-fisco-registro.md` nel ramo `feat/c01-fisco-registro` di GE360-Backend.

## Cosa cambia

- **`fisco_registro`**: `RegistroFiscoSync` invia numero, data, totale, stato e quote FIR in centesimi. Restano sul telefono XML, partite IVA, nomi e note.
- **UUID persistenti**: tabelle aggiunte `fatture_sync` e `fir_sync` in `registro_fatture_2026.db`. Le tabelle esistenti non cambiano.
- **Revisione**: aumenta solo se cambia un dato inviato. Senza modifiche l'esportazione è identica.
- **Invio separato**: un rifiuto del registro non blocca gli altri moduli. Un server che non dichiara il modulo non lo riceve.
- **Nessuna fattura archiviata**: il modulo non viene inviato.
- **`spese`**: verso il server partono solo i movimenti `business`, con campi elencati e senza cronologia. Il backup completo non cambia.

## Prove

Compilatore Kotlin 2.0.21, senza SDK Android. 36 test JVM superati sui file puri di Fisco, Spese e Sync.
`RegistroFiscoSync` eseguito su SQLite vero con classi Android sostitutive, partendo da un archivio nel formato attuale.
Il JSON ottenuto è stato accettato dal server: 183 € corrisponde, 193 € dà 10 € di scarto, il reinvio è riconosciuto.

**Non compilati con Gradle:** `DataHubSyncCoordinator`, `FinanceStore`, `RegistroFisco` e i due `build.gradle.kts`. Nessun APK, nessuna prova su telefono.

Prima di unire: `./gradlew :feature:fisco:testDebugUnitTest :feature:spese:testDebugUnitTest :app:testDebugUnitTest`

## Aperti

1. `registro_fatture_2026.db` non compare nel backup dell'app: con il telefono si perdono XML, collegamenti e UUID.
2. Se `spese` è già stato inviato da una versione precedente, i movimenti privati restano nello storico del server. La rimozione richiede una decisione di Milan.
