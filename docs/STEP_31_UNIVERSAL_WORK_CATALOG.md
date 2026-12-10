# STEP 31 — Catalogo universale, category-first

Base: STEP 30 audit/step-30-ux-final (9355b33f).

## Implementazione
- Aprendo Aggiungi lavorazione si vedono le categorie ricavate dal listino attivo e dal capitolato, con conteggio delle voci. Nessun filtro a tendina.
- Toccare una categoria mostra le relative lavorazioni. La ricerca globale è disponibile dalla radice; dentro una categoria è contestuale. Preferiti e Recenti tornano alla ricerca globale.
- Categorie simili sono raggruppate solo per la UI; categorie personalizzate non riconosciute restano visibili.
- Prezzo, unità, codice, descrizione tecnica, inserimento e verifica importi usano i modelli e il percorso esistenti. Nessuna modifica allo schema o ai prezzi memorizzati.
- Voce libera resta accessibile in modo diretto. La conferma e il salvataggio mantengono le protezioni esistenti.

## Verifiche richieste
Test JVM aggiunti per raggruppamento, categorie personalizzate, conteggi, ricerca e stato iniziale. Eseguire build e test Android; verificare su emulatore/telefono ricerca, categoria, indietro, preferiti, inserimento a corpo e m², annullamento senza record, tema scuro e caratteri ingranditi. Non dichiarare APK verificato prima delle evidenze.

## Fuori ambito
Nuovi pacchetti, prezzi appresi, catalogo persistente da voci libere, Jarvis vocale e gestione ambienti: successivi incrementi. Non inventare prezzi per categorie non presenti nel listino.
