# STEP 32 — Preventivo Shopping Cart

Base STEP 31 (6a68c42). Carrello a schede verticali con nome, ambiente, quantità, prezzo unitario, importo e azioni esplicite. Totale complessivo sempre visibile, anche durante il filtro ambienti. La ricerca e il catalogo restano quelli dello STEP 31.

- Duplica voce ordinaria (UUID nuovo, conferma quantità/prezzo prima di inserimento), assegna ambiente, sposta prima/dopo, rimuovi con conferma.
- Filtro per ambiente, compreso senza ambiente; nessuna modifica a quantità, prezzi, ordine o totale per il solo filtro.
- Le voci metriche, collegate a configuratori, di capitolato e i codici legacy non riconosciuti non sono duplicabili dal carrello. Le voci tecniche autonome conservano l'opzione di rimozione; le voci con origine collegata si gestiscono nel percorso originale.
- L'assegnazione rapida modifica solo il campo ambiente, non la sezione del documento. Lo spostamento modifica l'ordine assoluto delle voci, non solo il sottoinsieme filtrato.
- Si usa il motore economico e il salvataggio transazionale esistenti. Copie di lavoro e annullamento conservati. Nessuna migrazione o modifica dei prezzi.
- Test unitari aggiunti per filtraggio, identità copie, protezioni e ordine. Build Android e prova su dispositivo richieste prima di dichiarare release: verificare azioni, ritorno dal catalogo, annullamento, prezzi a corpo/m², filtri, riapertura, dark mode/font 1.5x e preventivi metrici/protetti.
