# GE360 DATA CORE 01 — Android

Il Data Hub sincronizza ora 20 moduli, incluso Agenda, con gli snapshot esistenti.
Compensi e Agenda sono in batch indipendenti, affinché un backend precedente
che li rifiuti con 422 non faccia fallire gli invii dei moduli già supportati.

Agenda usa esclusivamente AgendaStore.exportForSyncJson(): la selezione
WORK esclude PRIVATE. Il server deve verificare lo scope a sua volta.
Le note già condivise come WORK possono rimanere nei backup storici.
L'utente deve evitare di inserire informazioni private nelle note WORK.

Nessun cambio di schema locale o DB. Nessuna modifica alle procedure di pull,
alle protezioni sui conflitti o alla sincronizzazione manuale. Nessuna
condivisione automatica di allegati. Compensi e Agenda restano dati sensibili:
non distribuire agli agenti il token generale del backend.

## Collaudo
1. Aggiornare prima GE360-Backend con la modifica DATA CORE 01.
2. Verificare che /api/v1/capabilities elenchi compensi e agenda.
3. Su ambiente di prova, creare un record WORK e uno PRIVATE.
4. Sincronizzare manualmente e verificare che soltanto WORK compaia sul server.
5. Verificare Compensi e secondo invio invariato; verificare gestione conflitti.
6. Nessun force push, reset o modifica di dati aziendali reali durante il test.

Il File Vault, gli indici relazionali, la lettura per agenti con scope separati
e gli eventi di elaborazione sono fasi successive.
