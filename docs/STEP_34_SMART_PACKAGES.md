# STEP 34 — Smart Packages

Base STEP 33 (dde78ef). Nuovo accesso diretto dal carrello. Nove modelli standard basati su codici del capitolato/listino esistenti, nessun prezzo inventato. Tutte le voci partono non selezionate; l'operatore sceglie, inserisce quantità/prezzo e vede il subtotale delle nuove voci prima degli sconti generali. Prezzo da listino quando disponibile, storico richiamabile esplicitamente. Inserimento unico nel carrello solo dopo validazione economica del pacchetto e dell'intero preventivo. Il salvataggio del preventivo continua a usare lo store originale.

Modelli personali: scelta di voci dal catalogo o salvataggio selezione, nome unico, eliminazione con conferma; solo riferimenti (non prezzi, quantità, dati cliente), SharedPreferences locali, max 50 modelli. Non sincronizzati tra dispositivi in questo step. Le voci tecniche con codice mancante sono indicate come non disponibili. Nessuna modifica schema SQLite o dei preventivi già salvati.

Doppioni: blocco conservativo per codice, alias noti e nome uguale anche se in altro ambiente; conferma esplicita se esiste un pacchetto a corpo noto. Non è un rilevatore semantico completo e può bloccare voci legittime in stanze diverse: usare il carrello normale dopo controllo. Nessuna aggiunta implicita o sostituzione delle voci esistenti.

Test unitari aggiunti. Verificare compilazione, test JVM, interazione su emulatore/telefono, font ingranditi, annullamento, pacchetti senza prezzo, precedenti metrici e riapertura di un preventivo. Nessun APK verificato.
