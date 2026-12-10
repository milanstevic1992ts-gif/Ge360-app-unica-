# STEP 35 — Smart Rooms

Base STEP 34 (808ac14). Lettura degli ambienti salvati e delle misure manuali esistenti, senza hydrate o scrittura. Misure rapide rettangolari per la sessione corrente del carrello; calcolo pavimento, soffitto, pareti lorde, combinazioni e perimetro. Quantità mancanti/non finite non diventano 1. Conferma esplicita, suggerimenti compatibili con unità e modalità prezzo, nessuna detrazione automatica. Accesso dal carrello, editor rapido e singole voci dei pacchetti.

Le misure rapide non sono salvate come geometrie persistenti: rimangono nel carrello fino alla chiusura. Le quantità e il nome ambiente confermati sono salvati nelle voci attraverso il percorso esistente. Per geometrie persistenti e forme irregolari usare il configuratore originale; per misure certificate usare il flusso rilievi esistente. Non vengono creati collegamenti di provenienza né modificati i rilievi. Le voci collegate devono continuare a usare il loro editor originale.

Nessuna migrazione, nessun prezzo inventato, nessuna modifica a main. Test aggiunti. Verificare build Android, JVM, accessibilità e regressioni; nessun APK verificato.
