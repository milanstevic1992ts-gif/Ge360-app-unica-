# GE360 · Hub e Cartella Cantiere

Ogni cantiere usa `jobsiteId` come chiave unica e si apre nel nuovo `JobsiteHubActivity`.

## Scheda del cantiere

`JobsiteHubActivity` ha testata (Chiama, Naviga, Altro) e quattro pagine. Il contenuto lo disegna l'app tramite `JobsiteFlow.page`:

- **Oggi** (`JobsiteTodayPage`): lavori del giorno da spuntare, ritardi, Foto / Presenze / Spesa / Nota, solo gli avvisi che chiedono qualcosa, «Chiudi la giornata».
- **Fasi** (`JobsitePhasesPage`): tutte le fasi in ordine, aperta quella in corso; piani, checklist, materiali e SAL.
- **Soldi** (`JobsiteMoneyPage`): da incassare, rate, speso, margine, lavori aggiunti o tolti, ore e compensi.
- **Archivio** (`JobsiteArchivePage`): una ricerca unica su documenti, FIR, foto, appunti, accordi e planimetrie.

`CloseDayActivity` chiude il giorno in cinque passi e scrive il rapportino già esistente (`daily_reports`). Ogni tocco salva subito.
«Oggi non si è lavorato»: motivo nel rapportino e in cronologia, lavori rimasti spostati di N giorni lavorativi (`JobsiteToday.shift`), con fine prevista e rate.
«Serve in cantiere»: una riga di testo libero (`NeedsText`) diventa voci da portare o da comprare, sugli attrezzi del cantiere e sulle richieste già esistenti.
Giorni liberi: `WorkCalendar` (fine settimana, Natale, Pasqua e Pasquetta, più le ferie segnate in `ClosuresActivity`, aperta dal Calendario). Tutti i calcoli di date passano da lì; le ferie sono nel backup della Giornata.
`CloseDayReminders`: alle 18:30 un avviso per ogni cantiere con lavoro oggi e giornata ancora aperta.
Regole senza Android e con test: `JobsiteToday`. Per aprire una pagina precisa: `JobsiteFlow.EXTRA_PAGE`.

L'azione `it.edilmilan.ge360.action.OPEN_JOBSITE` apre `JobsiteHubActivity`; `JobsiteCenterActivity` resta la schermata checklist e cronologia.

Disegno: Figma «GE360 App Unica · Scheda cantiere», https://www.figma.com/design/NA2jLZHTB3IuSTXLGJFrqN

## Cartella cantiere

`JobsiteArchiveActivity` gestisce due famiglie di PDF:

- `PLANIMETRIA`: caricamento PDF o scansione tramite ML Kit Document Scanner;
- `DOCUMENTO_CLIENTE`: documenti consegnati dal cliente, caricati o scansionati.

I PDF sono copiati nell'area privata dell'app sotto `files/scanner/jobsite_archive/<jobsiteId>/` e possono essere aperti tramite il FileProvider già usato dal modulo Scanner.

## Appunti

`JobsiteArchiveStore` mantiene due insiemi separati:

- `CLIENTE`: richieste, scelte, misure e decisioni concordate;
- `INTERNO`: note riservate all'impresa.

Gli appunti interni sono separati a livello dati, non solo graficamente. Non devono essere inclusi automaticamente in preventivi, PDF, WhatsApp o altri contenuti destinati al cliente.

Ogni appunto supporta priorità (`Normale`, `Importante`, `Urgente`), pin, autore opzionale e timestamp.

## Database

La nuova funzione usa `ge360_jobsite_archive.db` v1, separato dai database esistenti per evitare migrazioni distruttive sui dati già presenti.
