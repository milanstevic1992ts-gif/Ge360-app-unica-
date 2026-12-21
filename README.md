# GE360 App Unica

Applicazione Android unica per l'ecosistema **GE360 / EDIL MILAN STEVIC**, progettata come app modulare e offline-first.

## Stato attuale — v0.21.25

La Home espone **13 moduli operativi**:

1. `feature:clienti` — CRM, temperatura, polso, follow-up, rubrica e backup;
2. `feature:cantieri` — UUID GE360, `CANT-YYYY-NNN`, stati e nodo centrale `jobsiteId`;
3. `feature:giornata` — timer ore persistente, tariffe per collaboratore, rapportino e storico;
4. `feature:preventivi` — prezzario, voci, Cliente/Cantiere, Spese, ore e margine operativo stimato;
5. `feature:spese` — entrate/uscite, Privato/Azienda, categorie e costi per cantiere;
6. `feature:scanner` — ML Kit, PDF locale, OCR, FIR e creazione Uscita Spese;
7. `feature:attrezzi` — gestione completa, **PREPARA FURGONE** e archivio **Scontrini garanzia**;
8. `feature:galleria` — PRIMA/DURANTE/DOPO/PROBLEMI/DOCUMENTI, SAF locale e copia Drive;
9. `feature:messaggi` — template, variabili Cliente/Cantiere, WhatsApp e Share Target;
10. `feature:fisco` — confronto Forfettario/Ordinario 2026 alimentato da Spese;
11. `feature:backup` + `core:backup` — ZIP GE360, checksum, ultimi 10, telefono persistente, Drive e restore;
12. `feature:marketing` — KPI, lead, SEO, tracking, azioni proposte e dashboard server;
13. `feature:jarvis` — health/capabilities, analisi `dryRun`, proposta e azione solo dopo conferma.

`core:bridge` è il client condiviso per Marketing/Jarvis: URL separati, protocollo GE360 v2, request id e token opzionale cifrato con Android Keystore.

> **13 moduli visibili nella Home.** Centro Cantiere è un hub interno aperto da Cantieri. La build release viene verificata da GitHub Actions; i test reali sul telefono restano obbligatori.

## Stato build

Toolchain fissata:

- Android Gradle Plugin `8.7.3`;
- Kotlin Android `2.0.21`;
- Gradle `8.9`;
- JDK target `17`;
- compile/target SDK `35`;
- min SDK `26`.

Sono presenti `gradlew`, `gradlew.bat` e `gradle/wrapper/gradle-wrapper.properties`. L'audit statico è in `docs/PREBUILD_AUDIT.md`.

## Flusso operativo centrale

`Cliente → Cantiere → Giornata → Preventivo → Scanner → Spese → Attrezzi → Galleria → Messaggi`

Tutti i dati operativi ruotano attorno al `jobsiteId` UUID stabile del Cantiere.

## Passo 3 · Il giorno di cantiere

Alle **18:00** arriva la notifica «Carico di domani» se il giorno dopo c'è almeno
una fase con una data. Toccandola si apre la lista divisa per cantiere e per fase:
attrezzi e materiali dei pacchetti della fase, più quello che è già segnato sul
cantiere e le richieste di materiale aperte. Ogni riga ha lo stato del furgone
(Caricato, Manca, Da comprare, Già in cantiere, Da caricare), salvato sugli
attrezzi del cantiere: è lo stesso archivio della modalità furgone, nessun
database nuovo. In fondo c'è «Da comprare» per tutti i cantieri e «Condividi lista»
per mandarla su WhatsApp. Si apre anche da **Oggi → Altro → Carico di domani** e da
**Attrezzi → Cosa porto, cosa compro → Carico fase per fase**.

La mattina, in **Oggi**, compare la card «Oggi a …» per ogni fase in programma.
«Apri fase» mostra le voci da fare (un tocco le segna fatte), materiali e attrezzi
della fase, «Manca qualcosa?» (diventa da comprare sul cantiere e richiesta urgente)
e «Fase finita»: se la fase chiede una foto e oggi non ce n'è, prima la foto; poi
chiude le voci rimaste e apre la fase successiva.

Le date vengono dalla checklist (Piano lavorazioni, Calendario). Quando si accetta
un preventivo, le voci create ricevono subito le date della loro fase, in fila e
senza sabato e domenica (`AcceptedJobPlanner.windows`). Una fase senza pacchetto lo
dice («aggiungi a mano»), un cantiere senza date compare in «Senza date». Le regole
sono in `SiteDayPlanner`, con i test in `SiteDayPlannerTest`. Le righe tolte dalla
lista («Togli dalla lista») sono una preferenza di vista e non entrano nel backup.

## Passo 4 · Scheda cantiere viva

Apri **Cantieri → cantiere → Panoramica** per vedere avanzamento, saldo, SAL,
variazioni, rapporto con il cliente e ultimi cinque movimenti. I dati sono locali.
L’invio di messaggi si completa in WhatsApp.

Il ponte `JobsiteFlow` monta la vista del modulo app nel centro cantiere.
`JobsiteMoneyBoard` lavora in centesimi. Il residuo sottrae gli incassi dal
totale confermato, il margine stimato sottrae le uscite registrate in Spese.
Senza un unico preventivo base accettato i totali dipendenti restano da completare.

La cronologia preventivi passa alla versione SQLite 2. La tabella `site_extras`
associa ogni rettifica al preventivo e al cantiere. Le varianti metriche richiedono
una fonte tecnica e le righe ordinarie hanno prezzi non negativi. Il nuovo archivio
consente anche storni e lavori senza superficie originale. Il backup della cronologia
include `siteExtras` e accetta gli archivi precedenti. In unione, una proposta
pendente non annulla una conferma già salvata.

## Giornata e costo manodopera

Giornata registra:

- Cantiere;
- collaboratore;
- `INIZIA LAVORO / FINE LAVORO`;
- sessione persistente;
- ore reali;
- **tariffa interna distinta per collaboratore**;
- tariffa fotografata dentro la singola sessione;
- fatto oggi / prossimi passi / problemi / materiale-attrezzi / note;
- rapportino condivisibile.

Ogni collaboratore parte da `0 €/h`: GE360 non inventa costi. Quando parte un timer, la tariffa corrente di quella persona viene copiata nella `WorkSession`. Se in futuro la tariffa cambia, le ore già registrate mantengono il costo storico originale.

Esempio:

- Milan: 25 €/h;
- Dragan: 22 €/h;
- Bojan: 28 €/h.

Le sessioni vengono valorizzate individualmente e poi sommate per Cantiere.

## Preventivi — economia cantiere

Preventivi mostra separatamente:

- valore preventivo;
- costi registrati in Spese;
- ore Giornata;
- dettaglio ore/costo per collaboratore;
- manodopera valorizzata;
- ore senza tariffa;
- costi conosciuti;
- **margine operativo stimato**.

Formula:

`margine operativo stimato = valore preventivo - Spese - manodopera valorizzata da timer`

Se esistono ore a tariffa `0`, la schermata le segnala esplicitamente: il margine è quindi ancora incompleto e presumibilmente più alto del reale.

Non è utile netto. Imposte, costi indiretti, ammortamenti e altri costi restano separati. Se un collaboratore è già contabilizzato in Spese e vengono valorizzate anche le sue ore, va evitato il doppio conteggio.

## Attrezzi — PREPARA FURGONE

L'ingresso Attrezzi apre un hub con:

- **PREPARA FURGONE**;
- Gestione completa;
- **Scontrini garanzia**.

La modalità Furgone usa gli stessi `JobResource` della gestione completa e permette aggiornamenti con un tap:

- `CARICATO` → In furgone;
- `MANCA` → Mancante;
- `COMPRA` → Da comprare;
- `CANTIERE` → In cantiere;
- `RIENTRO` → Rientrato.

Mancanti e materiali da comprare vengono portati in cima alla lista. Funziona offline.

### Scontrini garanzia attrezzi

Dal relativo riquadro nel modulo Attrezzi è possibile:

- scansionare uno scontrino multipagina con ML Kit;
- salvare nome e tipo dell'attrezzo;
- conservare e ricercare la data d'acquisto;
- registrare negozio e importo, se disponibili;
- aprire o eliminare il PDF dall'archivio dedicato.

I PDF sono salvati in `GE360/Scontrini garanzia/<ANNO>/` con nomi leggibili e ID stabile.
La stessa cartella contiene anche gli indici `indice-scontrini-garanzia.json` e
`indice-scontrini-garanzia.txt`. Metadati e PDF entrano nel backup GE360 e vengono
ricostruiti nella cartella corretta dopo il ripristino.

## Marketing

La feature nativa usa i contratti del server `Ge360-Marketing` e legge `/health`, `/dashboard/bootstrap`, `/actions` e `/ai/recommend`.

Mostra solo dati reali o cache reale. Le azioni richiedono conferma.

## Jarvis / IA

Flusso:

`richiesta → dryRun=true → intent/azione proposta → conferma → dryRun=false`

Il contesto locale opzionale contiene solo aggregati e non invia automaticamente dati identificativi, OCR, PDF o fotografie.

## Backup

Il backup `.ge360.zip` include tutti gli archivi operativi: dati dei moduli, ambienti e cronologia Preventivi, personalizzazioni, pacchetti Attrezzi/Materiali, preparazioni Furgone, scontrini garanzia con nome/tipo/data e PDF, ore, rapportini, tariffe collaboratori, PDF Scanner/FIR e fotografie leggibili nel backup automatico completo.

`modules/giornata.json` è ora `formatVersion 5`. I backup Giornata precedenti restano importabili: il vecchio `hourlyCost` globale viene migrato su Milan e applicato alle vecchie sessioni secondo la logica usata dalla v0.14.

Destinazioni:

- copia di lavoro interna;
- cartella persistente telefono via SAF;
- Google Drive via SAF.

Le destinazioni persistenti mantengono gli ultimi 10 backup. Ogni voce ZIP ha SHA-256.

I backup precedenti all'introduzione di Giornata restano ripristinabili: se `modules/giornata.json` manca, il restore prosegue con un avviso.

## Sicurezza servizi remoti

Credenziali Meta, Google, WordPress, n8n, PostgreSQL, Redis e provider IA restano server-side. I token Bridge non entrano nei backup.

HTTP LAN richiede opt-in esplicito; HTTPS resta preferibile.

## Documentazione principale

- `docs/ARCHITECTURE.md`
- `docs/CANTIERI_DATA_MODEL.md`
- `docs/GIORNATA_DATA_MODEL.md`
- `docs/SPESE_DATA_MODEL.md`
- `docs/SCANNER_DATA_MODEL.md`
- `docs/PREVENTIVI_DATA_MODEL.md`
- `docs/ATTREZZI_DATA_MODEL.md`
- `docs/GALLERIA_DATA_MODEL.md`
- `docs/FISCO_DATA_MODEL.md`
- `docs/BACKUP_DATA_MODEL.md`
- `docs/REMOTE_SERVICES.md`
- `docs/PREBUILD_AUDIT.md`
- `docs/MIGRATION_PLAN.md`

## Verifiche prima della distribuzione

Già preparato:

- Gradle 8.9 bootstrap + checksum;
- struttura modulare completa, incluso Centro Cantiere e FIR;
- UUID / `jobsiteId`;
- backup unico;
- modalità Furgone;
- ore reali e tariffa per collaboratore;
- snapshot tariffa in ogni sessione;
- manodopera per persona nel controllo economico;
- audit statico principale.

Da verificare realmente:

- compilazione completa Android a ogni modifica;
- migrazione DB Giornata v1 → v2;
- errori Kotlin/Android rilevati dal compilatore;
- Cliente → Cantiere → Giornata → Preventivo → Spese;
- timer dopo kill processo/cambio data;
- tariffe multiple e margine su casi reali;
- restore Giornata dalle versioni precedenti al `formatVersion 5`;
- modalità Furgone su cantiere reale;
- Scanner ML Kit/OCR/PDF;
- Galleria fotocamera/SAF/Drive;
- backup automatico, rotazione 10 e restore su secondo dispositivo;
- Fisco contro casi manuali;
- Marketing/Jarvis contro server reali;
- firma release canonica GE360;
- verifica APK finale: package, versione, firma, contenuto e dimensione.

## Identità Android

- Application ID: `it.edilmilan.ge360`
- versione: `0.21.10` / versionCode `2111`
- minSdk: 26
- targetSdk: 35
- Java/Kotlin target: 17

## GitHub Actions

Il workflow `Build GE360 APK` compila la release solo quando cambia il marcatore di build dedicato o su avvio manuale. Pull request e push ordinari eseguono invece compilazione debug e test, senza generare APK. L'artefatto release resta non firmato: la firma finale deve usare esclusivamente la chiave canonica GE360 conservata fuori da Git.

## Passo 5 · Chiusura e cartella cliente

Il comando Fine cantiere usa JobsiteFlow e i dati del Passo 4. Il saldo resta
aperto anche dopo l'archiviazione finché non viene registrato l'incasso. I
controlli leggono le fasi necessarie, le foto locali, i FIR aperti, gli extra
e i collegamenti di spese e DDT. Le fasi di smaltimento sono riconosciute
dal testo. Gli avvisi non impediscono di chiudere con una motivazione.

Il riepilogo ricalcola il margine sul totale confermato, al netto delle uscite
registrate. Lo snapshot di accettazione attuale non conserva il margine
stimato. Le date effettive vanno dalla prima presenza registrata alla chiusura
inclusa. Le ore sommano i turni terminati. I dati mancanti restano segnalati.
Gli eventi storici conservano la fase precedente e il giudizio alla chiusura.
Il ripristino della fase è prudente in presenza di altri cantieri archiviati.
I solleciti senza riferimenti univoci restano aperti.

La Cartella legge i dati locali per UUID. Il PDF dei preventivi viene rigenerato
dai dati salvati. Il dossier usa PdfDocument e miniature ridimensionate.
La copia cliente esclude allegati amministrativi, note, costi e margine.
Le garanzie si inseriscono per la singola esportazione. La conferma delle
foto include nello ZIP gli originali prima/durante/dopo, anche con eventuali
metadati. Verificare sempre le foto prima della condivisione.
L'esportazione usa la cache, geLoad e la gestione locale della rotazione.
Non riprende dopo la terminazione del processo. La destinazione Drive è
quella configurata in Clienti, con sottocartelle per cliente e cantiere.

ClientStore v4 aggiunge greetings_enabled con valore iniziale 1. Il backup
JSON include greetingsEnabled. Durante l'unione con un backup precedente
si mantiene la preferenza già presente.

## Passo 6 · Auguri ai clienti

Regole pure in `core:common` (`Greetings.kt`, test `GreetingsTest`):
`GreetingCalendar` (Natale 24/12, Capodanno 31/12, Pasqua con il computus
gregoriano, compleanni letti dal campo libero, anniversario del lavoro, sveglia
alle 9:00 ora di Roma), `GreetingAudience` (chi riceve: flag acceso, numero
valido, cliente acquisito; freddi e tesi esclusi salvo impostazione; un
messaggio per ricorrenza all'anno) e `GreetingMessage` (modelli in tre toni,
segnaposto con rimozione della frase se manca il dato, tono automatico,
controllo dei testi di Qwen). Il compleanno del 29/02 negli anni non bisestili
cade il 28/02; un 29/02 aggiunto come data fissa cade solo negli anni bisestili.

ClientStore v5 aggiunge `greeting_sends` (UUID, cliente, ricorrenza, anno, stato
Inviato/Saltato, tono; UNIQUE cliente+ricorrenza+anno). Backup e Data Hub
includono `greetingSends` e `greetingSettings` (le preferenze di
`GreetingSettingsStore`). TemplateStore v2 aggiunge i modelli «Auguri» senza
toccare quelli esistenti.

Nel modulo `app`: `GreetingsReader` (letture), `GreetingsTodayActivity`
(«Auguri di oggi»), `GreetingSettingsActivity`, `GreetingReminders` +
`GreetingReminderReceiver` (sveglia giornaliera riprogrammata a boot,
aggiornamento, cambio ora e fuso), `GreetingsAi` («Personalizza con Qwen» con il
gateway di `FollowUpAi`). La scheda cliente usa `ClientGreetingsSection` e apre
le impostazioni con `Ge360Contracts.ACTION_GREETING_SETTINGS`.
Nessun invio automatico: ogni augurio parte da un tocco in WhatsApp.

[Percorso operativo](docs/NAVIGAZIONE_GE360_2026_09.md)
