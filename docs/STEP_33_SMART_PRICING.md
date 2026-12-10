# STEP 33 — Smart Pricing

Base STEP 32. Il selettore legge al massimo 1500 righe storiche recenti da preventivi salvati, escluso quello in modifica. Mostra una proposta esplicita con prezzo, data di ultimo aggiornamento del preventivo e stato, anche bozza (non equivale a prezzo accettato). Nessun prezzo storico applicato senza tocco e successiva conferma della voce. Corrispondenza conservativa su codice, nome, descrizione, unità e modalità economica. Voci opzionali, escluse, rifiutate, scadute e metriche/legate ad ambienti non alimentano lo storico.

Le voci libere ammissibili sono riutilizzabili dal catalogo (fino a 100, identificativo virtuale stabile, UUID reale nuovo). Non si copiano note interne, ambiente, quantità o identità. Per distinguere manodopera/fornitura si indica esplicitamente l'ambito nel nome; non è un nuovo campo strutturato né una contabilità dei materiali.

Dal menu Azioni si può salvare una voce ordinaria nel listino o aggiornare il prezzo con conferma esplicita, separata dal salvataggio del preventivo. Nessuna riscrittura dei preventivi esistenti. Nuove voci listino contengono solo nome, categoria, unità, modalità e prezzo. Aggiornamento compare-and-set, inserimento senza sostituzione. I suggerimenti Abbinati sono regole limitate sui codici già esistenti; non aggiungono voci automaticamente.

Nessuna migrazione database. Verificare build Android, test JVM, prestazioni query su archivio grande, accessibilità, annullamento, prezzi e unità differenti, font 1.5x, storico assente e aggiornamento concorrente. Nessun APK verificato in questo step.
