# STEP 38 — Final UX Audit (NO APK)

Base STEP 37 (50d2efa). Revisione mirata al carrello, navigazione e coerenza degli importi; non nuova release. Main e workflow APK esistenti non modificati, nessun assemble/install/emulatore richiesto.

## Correzioni
- Footer compatto: Aggiungi lavorazione, Strumenti, PDF, Salva. Jarvis, pacchetti, misure, configuratori e aggiustamenti nel menu Strumenti. Pulsanti adattivi e meno righe fisse. Filtro ambiente nascosto quando inutile.
- Ricalcolo su copia; se le voci e gli aggiustamenti sono invariati, preserva gli importi storici salvati. Chiusura non segnala cambiamenti causati solo da totali derivati. Anteprima del carrello usa gli stessi importi mostrati; PDF salvato rilegge lo snapshot. Errori di calcolo bloccano salvataggio/anteprima, non l'accesso alla correzione.
- Codici listino aggiornati al momento dell'azione; quantità positive per nuove/modificate voci a misura. Prezzo zero esplicito permesso; non si altera il motore economico o la persistenza.

## Verifiche
- Test aggiunti per dirty-check, inclusione, ordine, validazione importi. Workflow dedicato alla regressione statica/JVM, con guardia task Gradle e controllo assenza APK. Nessun artifact APK o test strumentale.
- Controlli manuali successivi senza dichiarare passaggio: telefoni piccoli, font 1.5x/2x, tastiera, dark mode, schermate protette, quantità e prezzi, annullamento, filtro, storico, pacchetti, misure, dettatura, PDF multipagina e condivisione. La resa Android non è attestata dai soli test JVM.
- Limiti preesistenti non risolti: modelli personali locali, misure rapide di sessione, parser vocale a regole, PDF testuale e generazione sincrona. Non autorizza una release. Esito CI da leggere sul commit esatto.
