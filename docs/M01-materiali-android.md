# M01 — Righe, costi, ripartizioni e avanzamento dal telefono

Claude, 22 dicembre 2026. Ramo `feat/m01-materiali`, costruito su `feat/e01-sync-stabile`: contiene anche C01 ed E01.
Server necessario: `feat/m01-materiali` o successivo (`feat/p01-prezzi`). Un server più vecchio non dichiara i moduli e l'app li tiene in coda.

## Cosa parte ora

| Modulo | Origine | Contenuto |
| --- | --- | --- |
| `materiali_prove` | `MaterialDocumentEvidenceStoreV13.exportJson()` | righe di fatture e DDT, abbinamenti |
| `materiali_costi` | `MaterialCostStoreV15.exportJson()` | importi netti e budget |
| `ripartizioni` | `InvoiceAllocationStore.exportJson()` | quote per cantiere |
| `avanzamento` | `WorkProgressStore.exportForSyncJson()`, nuovo | stati e ultimi 1000 cambi |

- Ogni modulo parte da solo: un rifiuto non ferma gli altri. Le righe partono prima dei costi.
- Un archivio mai usato non viene inviato. Se è già stato inviato e poi svuotato, il vuoto arriva al server.
- Un archivio illeggibile viene saltato e nominato nel messaggio di sincronizzazione. Vale anche per `fisco_registro`.
- Nessuna modifica ai database del telefono, nessuna migrazione.

## Prove

Eseguite con kotlinc 2.0.21, senza SDK Android. Coordinatore e quattro archivi veri; classi Android e altri moduli sostitutivi;
SQLite vero; server vero su `feat/p01-prezzi`, dati inventati. 6 passaggi su 6:

1. archivi mai usati, nessun invio in più;
2. invio dei quattro moduli;
3. nessuna modifica, nessun invio;
4. ripartizione tolta, arriva la lista vuota;
5. archivio rovinato, i clienti partono lo stesso;
6. archivio recuperato, tutto in ordine.

Con 20 sacchi da 12,80 € a 14,50 € il server produce l'avviso +13,3% e 34,00 €.

**Non verificati:** compilazione Gradle, telefono, JARVIS.

Da eseguire:
`./gradlew :feature:fisco:testDebugUnitTest :feature:spese:testDebugUnitTest :feature:preventivi:testDebugUnitTest :app:testDebugUnitTest`

## Resta da fare

- Conteggi di telefono e server affiancati (`received` in `/api/v1/index/status`).
- D01: `ge360_avanzamento.db` e `registro_fatture_2026.db` non sono nel backup.
- Da valutare in D01: i due archivi V13 e V15 usano `SQLiteOpenHelper` senza gestore d'errore. In caso di file danneggiato Android, di base, lo cancella; gli altri archivi usano `PreservingSQLiteOpenHelper`, che lo conserva.
