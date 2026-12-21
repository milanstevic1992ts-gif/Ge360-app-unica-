# Navigazione GE360 — shell multi-pagina 2026.09

## Principio

GE360 usa una shell principale con cinque destinazioni stabili:

1. Home
2. Cantieri
3. Preventivi
4. Rilievi
5. Altro

La barra inferiore serve solo per le destinazioni principali. I moduli operativi esistenti restano Activity indipendenti e non vengono duplicati dentro la shell.

## Home → "Oggi"

La prima destinazione si chiama **Oggi** ed è `TodayFragment`.

Il principio era già scritto qui — *"la Home è una dashboard operativa, non un catalogo di moduli"* — ma la pratica lo contraddiceva: la Home era diventata un elenco di otto card numerate, di cui Cantieri, Preventivi e Rilievi duplicavano la barra in basso, e delle quattro cose che si fanno ogni giorno ne compariva una sola (Spese). Ore, foto e scansione stavano in `Altro`, a tre o quattro tocchi.

**Aggiornamento 2026-12.** L'ordine e' ora: intestazione con data e Cerca;
card scura "Adesso" con il timer in corso (o "Inizia lavoro"); i quattro gesti
Ore, Foto, Spesa, Scansiona (personalizzabili); una sola lista "Da fare oggi"
con paghe collaboratori da registrare, fatture da pagare o quadrare e impegni
dell'agenda; poi Lavorazioni per cantiere e in fondo "Altro". Le paghe arrivano
da `PayReminders`, la stessa lettura della notifica serale.

Versione precedente — "Oggi" conteneva, in questo ordine:

1. **il piano del giorno** — in arretrato, oggi, e il conteggio della settimana. Riusa `AgendaDayPlan`, non lo riscrive;
2. **le quattro azioni quotidiane**, un tocco ciascuna: Ore, Foto, Spesa, Scansiona;
3. **i collegamenti** a La mia giornata, Agenda, Settimana cantieri, Avvisi Jarvis.

Cantieri, Preventivi e Rilievi **non** compaiono: sono già nella barra, a un tocco.

Due azioni arrivano direttamente al punto, non alla schermata: `ExpensesActivity.EXTRA_NEW_EXPENSE` apre il form del movimento, `ScannerActivity.EXTRA_SCAN_NOW` avvia la scansione. Il gesto quotidiano è segnare uno scontrino, non sfogliare un archivio.

**Vincolo da non perdere.** "Oggi" rispetta la regola che ha fatto nascere `SafeHomeFragment`: niente lettura di dati prima del primo frame. Titolo, azioni e collegamenti si disegnano senza toccare SQLite; il piano del giorno arriva dopo, in background, con ogni fonte protetta separatamente. Se "Oggi" non riesce ad aprirsi, `MainActivity` ripiega su `SafeHomeFragment`.

La dashboard completa (`HomeFragment`: KPI, cantieri da controllare, furgone, economia) resta dietro "Quadro completo".

## Cantieri

La pagina Cantieri mostra conteggi per stato e una shortlist dei lavori da continuare. L'Activity Cantieri resta il centro operativo completo del lavoro.

### Scheda cantiere viva

La scheda conserva la sezione aperta fra Panoramica, Lavori, Documenti ed Economia.
In **Panoramica** il conteggio usa giorni di calendario inclusivi. Per oggi e
domani compaiono solo attività con date operative registrate. Le azioni esistenti
per spese, ore, foto e appunti restano sotto gli ultimi movimenti.

- **SAL e acconti**. Aggiungi le rate da Lavori → Avanzamento e SAL. Tocca
  una rata aperta per preparare il testo, includere le foto locali di oggi
  (esclusa la fase Documenti) o registrare la richiesta senza invio. L’apertura
  di WhatsApp imposta Richiesto. Verifica destinatario e contenuto prima di inviare.
  Non è disponibile un campo IBAN nelle impostazioni aziendali.
- **Segna pagato**. Controlla data e metodo e conferma l’importo intero.
  L’entrata in Spese precede la chiusura del SAL. In caso di interruzione ripeti
  l’operazione sullo stesso SAL. Il riferimento univoco consente di riusare
  l’entrata. Gli incassi manuali senza riferimento vanno verificati prima.
- **Lavori aggiunti e tolti**. Indica quantità, unità e prezzo unitario positivo.
  Tolto applica il segno meno. Voce e firma incidono subito. Per WhatsApp il
  riepilogo è una simulazione finché non tocchi Confermato dopo la risposta.
  Puoi riaprire WhatsApp dalla proposta in attesa.
- **Impressione**. Tocca il motivo e salva. Il polso e lo storico restano in
  Clienti, la temperatura mantiene la scelta manuale. La variazione di sette
  giorni somma le variazioni effettive del cliente su tutti i cantieri. La nota
  di nuova richiesta viene aggiunta solo spuntando la proposta.

## Preventivi

La pagina Preventivi mostra stato commerciale sintetico: da preparare, inviati, accettati, varianti/extra e documenti recenti. La gestione completa rimane nel modulo Preventivi.

## Rilievi

Rilievi è una destinazione primaria. Mostra rilievi indipendenti e collegati, accesso diretto agli ultimi rilievi e creazione rapida. Il rilievo continua a poter nascere prima di cliente, preventivo o cantiere.

## Altro

Contiene gli strumenti secondari organizzati per area:

- Lavoro e organizzazione: Clienti, Giornata, Spese, Scanner
- Cantiere: Attrezzi e materiali, Galleria, Messaggi, Fisco
- Sistema: Marketing, Jarvis / IA, Backup

Nuovi moduli secondari devono finire qui invece di creare nuove destinazioni globali, salvo che diventino realmente una delle 3–5 funzioni principali dell'app.

## Quick Add

Il FAB `+` della shell apre le azioni frequenti:

- Cantiere
- Preventivo
- Nuovo rilievo
- Spesa / entrata
- Scansiona documento

Il Quick Add non contiene impostazioni o funzioni rare.

## Compatibilità

La modifica è principalmente di navigazione. Non cambia gli schemi database di Cantieri, Preventivi, Rilievi o altri moduli. Le Activity esistenti restano utilizzabili e possono essere migrate gradualmente senza una riscrittura monolitica.

## Regola UX

Ogni nuova funzione deve rispondere a una domanda:

- serve ogni giorno e rappresenta un'area principale? -> valutare una destinazione primaria;
- appartiene a un cantiere/preventivo/rilievo? -> metterla dentro quel contesto;
- è uno strumento secondario? -> `Altro`;
- è un'azione frequente di creazione? -> valutare `+` rapido.

Obiettivo: massimo cinque destinazioni principali e pochi tocchi anche con una mano in cantiere.

## Passo 3 · Il giorno di cantiere

1. **Sera prima, ore 18:** notifica «Domani: Bagno Rossetti (posa) e Cucina Verdi
   (demolizione) · N cose da caricare · N da comprare». Apre **Carico di domani**.
2. **Carico di domani:** filtro Oggi/Domani; avanzamento «N su M caricati»; per ogni
   cantiere e fase le righe con lo stato del furgone; tocco su una riga → pannello
   dal basso con gli stati e «Togli dalla lista»; «Da comprare domattina»;
   «+ Aggiungi voce»; «Condividi lista»; cantieri «Senza date» → Calendario.
3. **Oggi:** sotto il timer, una card «Oggi a …» per fase con «Apri fase», e la
   riga «Carico di domani».
4. **Fase di oggi:** Cosa fare, foto di fine fase, Materiali e attrezzi,
   «Manca qualcosa?», «Fase finita» → «Prima di chiudere» (foto mancante) oppure
   conferma con la fase successiva.

Altri ingressi: Oggi → Altro → Carico di domani; Attrezzi → Cosa porto, cosa compro
→ Carico fase per fase. Disegno: Figma, pagina "Passo 3 · Giorno di cantiere".

## Passo 5 · Fine cantiere

1. Apri **Cantieri → cantiere → Fine cantiere**. Anche il menu della lista apre
   lo stesso controllo. Verifica fasi, foto dopo, FIR, saldo, extra e documenti.
2. Tocca **Sistema** per aprire il modulo collegato. Se resta un saldo positivo,
   puoi richiederlo via WhatsApp. Il messaggio non registra un pagamento.
3. **Chiudi lo stesso** richiede una motivazione se ci sono avvisi. La nota resta
   interna. Il cantiere passa al filtro **Archiviato**. Da qui puoi riaprirlo.
4. Nel riepilogo trovi i soldi, le date, le ore registrate e le ultime impressioni.
   Puoi aggiungere un controllo a 12 mesi. In **Impostazioni azienda · Recensioni**
   salva il link Google per mostrare il pulsante di richiesta della recensione.
5. In **Clienti → scheda → Cartella** tocca il nome del cantiere per cambiarlo.
   Le anteprime aprono la galleria. Puoi riaprire il riepilogo dei lavori archiviati.
6. In **Esporta dossier** scegli il destinatario e il formato, inserisci eventuali
   garanzie e verifica le immagini prima di includerle. Controlla l'anteprima.
   **Interno** contiene informazioni riservate. Per il cliente usa la scelta
   predefinita. Con Drive configurato, **Copia su Drive** salva il PDF o lo ZIP
   nella cartella cliente/cantiere. La struttura completa è dentro lo ZIP.

In **Clienti → Modifica → Email, note e relazione** la preferenza Auguri è
inizialmente attiva. Dal Passo 6 decide chi riceve gli auguri (vedi sotto).

## Passo 6 · Auguri ai clienti

Gli auguri partono sempre da Milan, uno per uno, su WhatsApp. L'app prepara
lista e messaggi; non invia mai niente da sola.

1. **La mattina della ricorrenza** (9:00, orario modificabile, ora di Roma)
   arriva la notifica, per esempio «Natale: 14 clienti da salutare». Se quel
   giorno non c'è nessuno, niente notifica. Le ricorrenze: Natale (24 dicembre),
   Capodanno (31 dicembre), Pasqua (la domenica), il compleanno del cliente e,
   se acceso, l'anniversario del lavoro (un anno dalla chiusura del cantiere).
2. La notifica, la riga **«Auguri: N da inviare»** in **Oggi** e la voce
   **Oggi → Altro → Auguri ai clienti** aprono **«Auguri di oggi»**: in cima
   «5 di 14 inviati», poi una card per cliente con lavoro fatto, tono e messaggio.
3. **WhatsApp** apre la chat con il testo pronto. Tornando nell'app compare
   «L'hai inviato?»: con **Sì** l'augurio è registrato, la riga sparisce e nello
   storico del cliente resta un'interazione Neutra («Auguri Natale 2026»), che
   non cambia il polso. Con **No** la riga resta.
4. **Modifica** apre il pannello con i tre toni, il testo e «Personalizza con
   Qwen». **Salta quest'anno** toglie il cliente solo da quella ricorrenza.
   **Rimanda a domani** (solo Natale e Capodanno, entro 3 giorni) rimette in
   lista domani quelli rimasti.
5. Il lunedì, in **Oggi**, la riga «Questa settimana: 2 compleanni, Natale (14)».

**Chi li riceve.** Clienti con «Invia auguri» acceso, un numero valido e almeno
un cantiere chiuso o un preventivo accettato (o fase «Cliente acquisito»). Clienti
freddi o con ultima impressione «Teso» esclusi. Le due regole si cambiano in
**Impostazioni auguri**. Un solo messaggio per cliente, ricorrenza e anno.

**Cambiare i messaggi.** In **Messaggi → Auguri** ci sono i modelli, uno per
ricorrenza e tono (Formale, Cordiale, Amichevole). Segnaposto: `{nome}`,
`{nome_completo}`, `{lavoro}`, `{anni_cliente}`, `{ricorrenza}`, `{firma}`.
Se un dato manca, la frase che lo usa sparisce. Il titolo del modello lega il
testo a ricorrenza e tono: non va cambiato.

**Togliere un cliente.** **Clienti → scheda → Auguri → Invia auguri** spento:
il cliente non compare più in liste, notifiche e anteprime. Nella stessa sezione
ci sono il compleanno letto («tra 81 giorni» o «data non riconosciuta») e lo
storico degli auguri.

**Impostazioni auguri** (da «Auguri di oggi» o dalla scheda cliente): ricorrenze
accese o spente, date fisse aggiunte a mano (es. Ferragosto), orario, chi riceve,
firma, modelli, «Prova la notifica adesso».

