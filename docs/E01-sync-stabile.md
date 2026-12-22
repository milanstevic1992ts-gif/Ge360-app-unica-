# E01 — Sincronizzazione stabile anche fuori casa

Claude, 22 dicembre 2026. Ramo `feat/e01-sync-stabile`, costruito su `feat/c01-fisco-registro`.

| Causa | Correzione |
| --- | --- |
| Risposta persa: il modulo restava bloccato fino all'intervento nel Centro conflitti | Se il server ha già i dati, l'app li riconosce dal checksum. Altrimenti reinvia, solo se il server dichiara `sync.compare-and-set-v1` |
| Sync automatica ogni ora, senza nuovi tentativi | All'apertura, all'uscita e ogni 15 minuti; fino a 5 tentativi distanziati |
| Tutti i moduli in un solo invio | Gruppi di 4, attesa fino a 60 secondi |
| Primo contatto fallito mentre la VPN si riattiva | Una seconda lettura dopo 2 secondi |
| Cambio indirizzo del server: coda bloccata | Accettato se revisioni e checksum di tutti i moduli confermati coincidono |

I conflitti veri restano segnalati e non sovrascrivono nulla.

## Prove

56 test JVM superati. `DataHubSyncCoordinator` compilato con classi Android sostitutive ed eseguito contro un server vero:
risposta persa, richiesta persa, modifica durante il blocco, server spento, cambio indirizzo e server sbagliato. 13 passaggi su 13 corretti.

**Da compilare con Gradle:** tutto il ramo; in particolare `DataHubAutoSync`, `Ge360Application` e `MainSectionFragment`, qui mai compilati. Nessuna prova su telefono.
