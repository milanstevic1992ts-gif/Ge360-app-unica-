# STEP 60 — Document Intelligence Final Audit
Base STEP 59 21491eebea4d2d3ecee467143899c7f821624bef, CI push 48737624722 e PR 48737630935 verdi. Main invariato.
## Correzioni
- Scanner: aggiornamento atomico per ID + UUID, controllo riga modificata, snapshot atteso negli editor scanner/fattura/garanzia. Update non riuscito non viene dichiarato salvato. Timestamp crescente per aggiornamenti. Il restore esplicito mantiene il percorso preesistente. Nessuna migrazione schema v4.
- FIR/DDT/fattura: nessuna creazione/aggiornamento spesa nel riesame generico, anche con link storico o riclassificazione. Link storico preservato; registrazione effettiva da Spese. Importi espliciti in centesimi, no notazione scientifica/ambiguità per nuovi importi, valori storici invariati mantenuti, nuovi FIR/DDT senza totale. Scope cantiere rispettato; spostamento da archivio generale. 
- FinanceStore: vietata cancellazione interattiva di pagamento con marker fattura, scollegamento esplicito prima. Fattura con PDF mancante non presenta saldo come verificato. Cancellazione scanner ricontrolla pagamenti e riconciliazione; file condivisi/non gestiti conservati. Garanzia: conservazione sorgente fino a salvataggio DB, copia con verifica SHA-256 e nessuna sovrascrittura di un PDF diverso; se copia orfana rimane, non cancellare automaticamente. 
- Jarvis: nessun risultato "zero differenze" se tutte le fatture sono non confrontabili; nessun aggregato inviabile in quel caso.
## Matrice collaudo
| Scenario | Atteso | Stato |
| --- | --- | --- |
| Import PDF interrotto / OCR 0 pagine / 50+ pagine | Bozza recuperabile o errore esplicito, niente movimenti | Verifica codice e test precedenti; Android da provare |
| Scansione FIR + tagliando pesa | Revisione esplicita, netto coerente, duplicati esclusi | Test sintetici; scansioni reali da provare |
| DDT ripetuto / unità discordante | Blocco carico e rollback locale | Test policy; transazione reale da provare |
| Fattura non pagata / pagamenti parziali | Nessuna uscita automatica, calcolo in centesimi | Test policy; Android da provare |
| Editor obsoleto / UUID errato | Blocco scrittura | Nuovi test policy; SQLite reale da provare |
| Cancellazione pagamento e documenti collegati | Scollegamento esplicito | Verifica codice; Android da provare |
| Alias fornitore / P.IVA / DDT modificato | Nessuna fusione automatica, riconciliazione da verificare | Test sintetici |
| Ricerca OCR / fascicoli / scope | Un archivio, nessuna fuga tra cantieri | Test sintetici; grandi archivi da provare |
| Migrazione v1-v4 / backup / restore / sync | Campo P.IVA e link conservati, dati non distrutti | Revisione percorsi, test reali necessari |
| Jarvis offline / HTTPS / risposta non valida | Calcoli locali, nessuna azione, consenso | Test policy; Ultron reale da provare |
## Residui e limiti
Nessun APK. CI tests-only, non equivale a test Android. Non modificato server Ultron. Restore sostitutivo ancora dipendente dalle protezioni rollback/preflight esistenti, nessuna atomicità tra database o dispositivi offline; conflitti di marker e link richiedono riconciliazione. Bozze locali non incluse nei backup; OCR per colonne non completo, hash link non hash binario PDF; DDT consegne dirette solo PDF; righe e scadenze fattura non strutturate; no bonifico multi-fattura, niente SDI/RENTRI o visione multimodale. Eventuali PDF orfani dopo errore richiedono inventario e verifica manuale, non pulizia distruttiva. Non dichiarare pronto per produzione prima di CI e collaudo con copie dei dati reali.
