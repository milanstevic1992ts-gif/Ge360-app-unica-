# O01 Android: chi ha fatto cosa, resa, scadenze, fattura o DDT

Server: `docs/O01-ore-scadenze.md` in ge360-backend, ramo `feat/o01-ore-scadenze`. Disegni: Figma `NA2jLZHTB3IuSTXLGJFrqN`, da 26:1261 a 26:1656.

| Schermata | File | Senza rete |
|---|---|---|
| Chiudi la giornata: "Che lavoro ha fatto?" | `JobsitePageKit.presenceRows`, `JobsiteToday.workOf/withWork` | sì |
| Giornate e resa, scheda persona | `CrewStatsActivity`, `CrewStats` | ultima copia |
| Scadenze e DURC | `ObligationsActivity`, `Obligations` | ultima copia, sola lettura |
| Quale importo vale? | `InvoiceSquareActivity`, `DocumentReconciliation.Accepted` | sì |

- Il lavoro sta nella nota della presenza, prima di ` · `. Nessuna tabella nuova.
- "Valgono i DDT" sta nell'intestazione del collegamento e decade se cambia uno dei due importi. Un'app vecchia non legge quell'intestazione: aggiornare tutti i telefoni.
- Differenze piccole ignorate come sul server. Se cambia un lato va cambiato l'altro.
- Gli avvisi di JARVIS si riscaricano per intero: quelli risolti spariscono.
- `app/src/test/resources/server` contiene risposte vere del server, con dati inventati.

## Verifiche
Tipi controllati con kotlinc 2.0.21 su tutti i sorgenti principali, con sostituti minimi al posto di AndroidX, Material e ML Kit. 1056 test JVM passati; 12 file di test che usano Robolectric non eseguiti. Da fare: Gradle, lint, risorse, prova sul telefono.

## Scelte fatte nel pannello del server
`PanelDecisions` le riceve a fine sincronizzazione. "Valgono i DDT" si applica da sola; "Vale la fattura" mette in evidenza il tasto in Quadratura e aspetta la conferma, perché corregge le spese. Se importi o DDT sono diversi sul telefono, la scelta non conta. L'elenco si riscarica, quindi non entra nel backup.
