# GE360 Preventivi — ambienti, checklist e misure

## Filosofia

Il modulo Preventivi non usa più configuratori rigidi con scelte obbligatorie. La logica operativa è una **checklist libera per ambiente**:

- alcune lavorazioni comuni sono proposte già attive;
- qualsiasi voce può essere attivata o disattivata;
- nessuna combinazione blocca il salvataggio;
- dopo la checklist è sempre possibile modificare una singola voce o aggiungerne una dal Capitolato, dal Prezzario oppure come voce Libera.

Le voci iniziali sono quindi suggerimenti di lavoro, non regole.

## Struttura per ambienti

Il preventivo può contenere più ambienti indipendenti, per esempio:

- Bagno;
- Cucina;
- Stanza 1;
- Stanza 2;
- Camera matrimoniale;
- Soggiorno;
- Balcone/Terrazzo;
- altre zone personalizzate.

Ogni ambiente conserva:

- UUID stabile;
- nome;
- tipo ambiente;
- lunghezza;
- larghezza;
- altezza;
- modalità prezzo;
- eventuale prezzo a corpo;
- checklist delle lavorazioni attive.

I dati ambiente sono salvati localmente in `ge360_preventivi_rooms.db`. Inoltre i metadati essenziali vengono fotografati nelle `internalNote` delle voci generate: questo permette di ricostruire gli ambienti anche dopo duplicazione o importazione del preventivo.

## Misure automatiche

Inserendo lunghezza, larghezza e altezza, GE360 calcola:

- pavimento = lunghezza × larghezza;
- soffitto = lunghezza × larghezza;
- perimetro = 2 × (lunghezza + larghezza);
- pareti = perimetro × altezza;
- pareti + soffitto;
- pareti + pavimento.

Ogni voce della checklist indica quale quantità usa normalmente:

- a corpo;
- pavimento m²;
- soffitto m²;
- pareti m²;
- pareti + soffitto m²;
- pareti + pavimento m²;
- perimetro ml;
- quantità manuale.

Il calcolo è una proposta iniziale. La quantità della singola `EstimateItem` resta modificabile manualmente dall'editor.

## Prezzo a corpo / prezzo a misura

Ogni ambiente può essere impostato in modo indipendente.

### A corpo

Esempio tipico: Bagno.

- la checklist descrive tutte le lavorazioni comprese;
- le lavorazioni tecniche generate restano a prezzo zero;
- viene generata una sola voce economica `Nome ambiente — prezzo a corpo`;
- il prezzo complessivo viene inserito in quella voce.

Esempio: `Bagno — prezzo a corpo = 4.800 €` con sotto tutte le lavorazioni comprese nel capitolato.

### A misura

Esempio tipico: pittura, pavimento, rasatura, battiscopa.

- le quantità vengono proposte automaticamente dalle misure ambiente;
- il prezzo unitario viene valorizzato per m², ml o altra unità;
- il totale deriva da quantità × prezzo.

Le lavorazioni a corpo presenti anche dentro un ambiente a misura, come allestimento o smaltimento, possono comunque essere valorizzate separatamente.

## Ristrutturazione completa appartamento

Per un preventivo completo la logica prevista è:

1. creare il preventivo `Ristrutturazione intero appartamento`;
2. aprire `+ Configura`;
3. aggiungere gli ambienti reali uno per uno;
4. inserire le misure;
5. scegliere `A corpo` oppure `A misura` per ciascun ambiente;
6. usare la checklist specifica dell'ambiente;
7. aggiungere eventuali lavorazioni particolari con `+ Libera`, `+ Capitolato` o `+ Prezzario`.

Esempio:

- Bagno → checklist bagno → prezzo a corpo;
- Cucina → checklist cucina → a corpo oppure a misura;
- Stanza 1 → pittura, rasatura, pavimento, battiscopa → quantità automatiche;
- Stanza 2 → checklist indipendente;
- Balcone → demolizione, pendenze, impermeabilizzazione, piastrelle → quantità del balcone.

## Checklist Bagno

Il Bagno propone normalmente già attivi allestimento, rimozione rivestimenti, sanitari, smaltimento, ripristini, chiusura tracce, rasatura, impermeabilizzazione, posa piastrelle, stuccatura/pittura, sigillature e pulizia.

Restano liberamente attivabili/disattivabili anche:

- rimozione vasca;
- rimozione doccia;
- demolizione pavimento;
- posa su posa;
- ciclo di pulizia/sgrassaggio e promotore di adesione/aggrappante chimico;
- doccia a filo pavimento;
- piatto doccia in muratura;
- nicchie;
- muretto WC;
- controsoffitto;
- grandi formati;
- mosaico;
- tagli a 45°;
- muffa;
- isolamento;
- accesso difficoltoso;
- smaltimenti eccezionali.

Non esiste più una regola che obbliga a scegliere vasca oppure doccia o demolizione oppure sovrapposizione: l'utente decide cosa fa realmente parte del lavoro.

## Checklist Cucina

Comprende lavorazioni tipiche quali rimozione rivestimenti, smaltimento, ripristini, tracce, rasatura, rivestimenti, stuccatura e pittura. Sono attivabili separatamente demolizione pavimento, posa su posa, nuovo pavimento in piastrelle, SPC/LVT/laminato, battiscopa, grandi formati, tagli speciali, cartongesso e porte.

## Checklist Stanza

Base semplice con protezioni, stuccatura, pittura e pulizia. Possono essere attivati rasatura completa, rasatura armata, ripristini, demolizione pavimento, posa su posa, SPC/LVT/laminato, piastrelle, battiscopa, controsoffitto, contropareti, porta scorrevole e trattamenti muffa.

## Checklist Balcone/Terrazzo

Sono disponibili demolizione pavimentazione, smaltimento, posa su posa, formazione pendenze, impermeabilizzazione, posa pavimentazione esterna, ripristini murari, pittura, sigillature, accesso difficoltoso e smaltimenti eccezionali.

## Compatibilità con i preventivi precedenti

`GuidedWorkConfigurator` rimane come punto di ingresso usato dall'Activity, ma instrada il lavoro verso `FlexibleRoomPlanner`.

`GuidedWorkCatalog` continua a riconoscere anche i vecchi codici `CUC-*`, `PAV-*`, `PIT-*`, `CAR-*`, `TER-*`, ecc., così i preventivi creati con la versione precedente restano leggibili.

Il vecchio `BathroomConfigurator` viene mantenuto per compatibilità con i codici `BAGNO-*` già salvati, ma la nuova configurazione passa dagli ambienti flessibili.

## Capitolato e riferimenti tecnici

`StandardWorkCatalog.kt` resta la sorgente centrale delle descrizioni tecniche e dei riferimenti applicabili. Le nuove voci ambiente usano snapshot delle descrizioni nel preventivo, come già avveniva per le voci `CAP-*`.

I riferimenti normativi restano richiami tecnici **ove applicabili**, non dichiarazioni automatiche di conformità.

## Backup e ricostruzione

Il backup principale dei preventivi continua a salvare le `estimate_items`. Le voci generate dagli ambienti contengono anche un metadato `GE360_ROOM_META` nella nota interna, non visibile al cliente, con nome ambiente, tipo, misure, modalità prezzo e checklist.

In caso di duplicazione o importazione, se il database locale delle stanze non contiene ancora il record, `EstimateRoomStore.hydrateFromEstimate()` ricostruisce gli ambienti dai metadati delle voci.

## File principali

- `StandardWorkCatalog.kt` — capitolato tecnico;
- `RoomPlanner.kt` — modello ambienti, catalogo checklist e persistenza;
- `FlexibleRoomPlanner.kt` — UI flessibile definitiva;
- `GuidedWorkConfigurator.kt` — compatibilità e routing;
- `EstimateStore.kt` — preventivi, voci, prezzario e backup principale.

## Bagno unico a corpo e superfici compatibili (21/12/2026)

**Bagno.** Le vecchie versioni (`BAG-PIC-001`, `BAG-GRA-001`, `BAG-STD-001`, pacchetto
"Ristrutturazione bagno") non si propongono piu' nei preventivi nuovi
(`BathroomTemplate.offerable`). I preventivi gia' fatti restano com'erano.
Il bagno nuovo e' `BathroomTemplate` (Strumenti → "Bagno completo a corpo"):

- una voce `BAGNO-COMPLETO`, a corpo, tutto compreso (allestimento, smaltimenti,
  trasporti, pulizia), con 14 voci descritte per esteso nella descrizione;
- scelta vasca / piatto doccia da togliere (cambia il testo dello smontaggio);
- interruttori "Lavori idraulici" e "Lavori elettrici", spenti di default: accesi
  diventano voci comprese nel prezzo ed escono dalla nota delle esclusioni;
- opzionali `BAGNO-OPZ-*` (impermeabilizzazione, muretto cassetta a incasso,
  muretti, controsoffitto, trasporto difficoltoso), ognuno con il suo prezzo,
  `optional = true`, fuori dal totale;
- le scelte sono salvate nella nota interna della voce (`[GE360_BAGNO]`), cosi'
  riaprendo si ritrova tutto; le altre voci del preventivo non si toccano.

**Superfici.** `SurfaceWorkRules` dice su quali superfici ha senso un lavoro:
massetto e autolivellante solo pavimento, piastrelle pavimento e pareti (mai
soffitto), rasatura e pittura pareti e soffitto, controsoffitto solo soffitto,
battiscopa solo battiscopa; allestimento, smaltimenti e pulizia sono servizi a
corpo. Nel rilievo i lavori si filtrano sulle superfici scelte; con una scelta
mista si dividono in "Per il pavimento / Per le pareti / …" e ogni lavoro conta
solo le superfici su cui si fa.

Test: `BathroomTemplateTest`, `SurfaceWorkRulesTest`.

## Terrazza (21/12/2026)

`TerraceTemplate` (Strumenti → "Terrazza"): ogni lavorazione e' una voce separata
`TERRAZZA-*`, a misura (m² terrazza, m battiscopa, m² pareti), con il suo prezzo.

- Strada A, demolizione: rimozione piastrelle, demolizione massetto, nuovo massetto
  con pendenze, guaina. Con la guaina il Nanoflex non serve.
- Strada B, posa su posa: rimozione delle piastrelle che suonano a vuoto,
  raschiatura, livellamento con Geolite, aggrappante, impermeabilizzazione tipo
  Nanoflex con rete.
- Sempre: allestimento del cantiere, smaltimento macerie secondo legge e smaltimento dei
  rifiuti delle lavorazioni (a corpo, attivi di default); posa piastrelle, fugatura, battiscopa.
- "Altra lavorazione": voci fuori standard `TERRAZZA-ALTRO` (nome, descrizione, a corpo/m²/m, prezzo).
- Pareti: niente, rasatura oppure rasatura armata (una o l'altra), poi fissativo e pittura.
- Ogni voce si puo' togliere; le scelte stanno nella nota della prima voce
  (`[GE360_TERRAZZA]`) e riaprendo si ritrovano. Test: `TerraceTemplateTest`.

## Terrazze nel rilievo (21/12/2026)

`OutdoorRooms`: una stanza di tipo terrazzo/balcone (o con "terrazza", "balcone",
"loggia", "veranda" nel nome) non offre "Soffitto" ne' "Pareti della stanza".
I muri si scelgono uno alla volta: se mancano, "Scegli i muri della terrazza" crea
i 4 lati e poi si spuntano solo quelli che sono muri (non ringhiera o parapetto).
Anche toccando la pianta in modalita' Soffitti o Muri (senza un lato) la terrazza
dice perche' non si puo'. Test: `OutdoorRoomsTest`.

Lati della terrazza: ogni lato e' un muro oppure aperto (ringhiera, parapetto), segnato
con `[LATO_APERTO]` in testa alla nota del lato (le aperture restano dopo). Si sceglie con
"Quali lati sono muri?" (si apre da solo dopo "Crea i lati"). Il battiscopa della terrazza
e' la somma dei soli lati muro; in 3D si disegnano solo i lati muro, e una terrazza senza
lati scelti mostra solo il pavimento (`Plan3D.Room.openEdges` / `noWalls`).

## Descrizioni brevi e lunghe (21/12/2026)

`WorkDescriptions`: ogni lavorazione ha una riga breve per le liste di scelta
(`short`) e una descrizione lunga per il preventivo (`long`). Capitolato CAP-xx:
lunga dal catalogo, breve da qui; voci del listino: tutte e due da qui; voci
scritte a mano: dalle parole del nome (massetto, demolizione, smaltimento...).
Il testo scritto dall'utente resta sempre (`forItem`). Il documento del cliente
usa la lunga anche per i preventivi vecchi con voci senza descrizione.
Test: `WorkDescriptionsTest`.

## Capitolato 2026.12: testi per il cliente e riferimenti (21/12/2026)

Le 42 voci del capitolato (`StandardWorkCatalog`, versione 2026.12) hanno testi
riscritti per il cliente, frasi piene e dettagliate. Ogni voce porta i riferimenti
tecnici e di legge dove ci sono (stampati come "Riferimenti tecnici, ove applicabili"):
D.Lgs. 81/2008, D.Lgs. 152/2006 Parte IV, D.P.R. 380/2001 e NTC 2018 (solo pareti
portanti), UNI 11493-1:2025, UNI EN 12004-1:2017, UNI EN 13888-1:2022, UNI EN 14891:2017,
UNI 11944:2024, UNI EN 13813, UNI 11515-1:2026, UNI 11424:2015, UNI EN 520,
UNI EN 13963:2014, UNI EN 998-1, UNI EN 998-2, UNI EN 13914-2:2016, UNI EN 13300:2023,
UNI EN ISO 13788:2013, UNI EN 1062-1 (pittura esterna terrazza).
Anche le voci del listino, quelle riconosciute dal nome e quelle della terrazza
portano i loro riferimenti.

## Ambiente a corpo (dicembre 2026)

Più lavorazioni della stessa stanza con un prezzo unico, invece di un prezzo per lavoro.

- È una sola voce (`priceListCode = AMBIENTE-CORPO`), come il bagno a corpo. Nessuna colonna nuova: le scelte
  stanno in una riga della nota interna, `[AMBIENTE A CORPO] {json}`. Regole in `RoomLump`, pannello in `RoomLumpConfigurator`.
- Allestimento cantiere e smaltimento rifiuti sono compresi di default e si possono spegnere; la pulizia finale si può accendere.
  Se lo smaltimento è spento, il preventivo scrive che non è compreso.
- Senza prezzo la voce resta "da definire" e il preventivo in bozza.
- Si apre dal preventivo semplice ("Ambiente a corpo"), dal carrello (Strumenti, oppure "Prezzo unico a corpo per tutti"
  dopo aver spuntato i lavori) e dal rilievo ("Un prezzo unico a corpo"). Dal rilievo resta il collegamento alla pianta.
- Nel PDF ogni lavoro compreso ha titolo, descrizione e norme; in cantiere torna una voce con la sua fase
  e il valore a corpo si divide tra le fasi con pesi stimati (`WorkPhaseRules`).
- Se la voce nasce dal rilievo, ogni lavoro compreso usa i m² delle sue superfici per materiali e durata in cantiere
  (`RoomLump.areas`). Il cliente non li vede.

## Invio e lavori ripetuti (dicembre 2026)

- Con "Invia su WhatsApp" un preventivo **Pronto** passa a **Inviato** (`EstimateStore.markSent`): entra tra quelli in attesa
  e la strategia di sollecito lo trova. L'app sa solo che WhatsApp si è aperto: se l'invio viene annullato, lo stato si rimette a mano.
- La stessa lavorazione si può aggiungere in più stanze: la lista indica solo dove è già presente.

## Non acquisiti (dicembre 2026)

Disegno: Figma «GE360 App Unica · Scheda cantiere», riquadri "Preventivi non acquisiti",
https://www.figma.com/design/NA2jLZHTB3IuSTXLGJFrqN?node-id=14-1001

- Un preventivo **Inviato** diventa **Scaduto** quando è finita la validità, mai prima di 30 giorni dall'ultima modifica
  (`LostEstimates.deadline`). Il controllo gira all'avvio dell'app e aprendo "Non acquisiti"; i ricontatti di quel preventivo si chiudono.
- Se c'è un ricontatto fissato in una data futura (per esempio "Vuole rimandare"), il preventivo non scade finché quel giorno non arriva.
- L'elenco mostra rifiutati e scaduti, tranne i clienti che hanno poi accettato un altro preventivo.
- Il motivo è un evento `LOST_REASON` nello storico del preventivo: nessuna colonna nuova, ed entra nel backup.
- "Riapri" rimette in attesa, prolunga la validità di 30 giorni da oggi e ricrea i ricontatti.

## Controllo del prezzo a corpo (dicembre 2026)

Disegno: Figma, riquadri "Ambiente a corpo", https://www.figma.com/design/NA2jLZHTB3IuSTXLGJFrqN?node-id=15-1086

- `LumpPriceCheck` confronta il prezzo unico con gli stessi lavori a listino. È solo interno: mai in PDF, WhatsApp o testo.
- Misure dal rilievo, oppure m² della stanza scritti a mano: pareti e battiscopa si stimano (stanza quadrata, altezza 2,70)
  e piastrelle, demolizioni e simili si contano solo a pavimento.
- I lavori senza prezzo o misura sono nominati come "Non contati": con voci mancanti il risultato non è mai verde.

## Motore solleciti: leggere il cliente (dicembre 2026)

- `ClientReading`: dai segnali segnati da Milan ("Dice che è caro", "Ne parla in casa"…) ricava temperatura della trattativa,
  dubbio da sciogliere e giorno del prossimo contatto. Senza segnali dice "Da capire". Il profilo anticipa il dubbio più probabile.
- È diversa dalla temperatura della relazione nella scheda cliente, che resta una scelta manuale.
- I segnali sono eventi "Follow-up" nello storico del cliente (`Segnale: … · preventivo N`): nessuna colonna nuova, entrano nel backup.
- `FollowUpStrategy`: un messaggio = un dubbio, un obiettivo, una domanda. Lunghezza e tono dallo stile del cliente.
  Mai sconti, urgenze o validità non vere; lo stesso controllo vale per i testi di Qwen. La nota libera non va mai a Qwen.
- Disegno: Figma, "Strategia di sollecito · Lettura del cliente", https://www.figma.com/design/NA2jLZHTB3IuSTXLGJFrqN?node-id=16-1104

## Temperatura in Preventivi (dicembre 2026)

Disegno: Figma, "Preventivi · Da chiudere", https://www.figma.com/design/NA2jLZHTB3IuSTXLGJFrqN?node-id=17-1134
e "Pannello · Temperatura", https://www.figma.com/design/NA2jLZHTB3IuSTXLGJFrqN?node-id=17-1238

- Solo i preventivi **Inviati** hanno il pallino. Tocco sul pallino: temperatura, perché, prossima mossa, segnali.
  Tocco sulla riga: strategia (in "Tutti i preventivi" la riga continua ad aprire il preventivo).
- `DealReader` è l'unico punto che legge la trattativa: Preventivi, archivio, scheda cliente, Oggi e strategia dicono la stessa cosa.
- `DealBoard`: ordine Calda, Tiepida, Da capire, Fredda; a pari temperatura prima chi va sentito prima, poi l'importo.
  Il giorno della mossa lo decide il ricontatto aperto in agenda; se sono tutti fatti si legge "Aspetta la risposta".
- Preventivo senza cliente collegato: "Da capire · Collega il cliente", mai una temperatura inventata.
- Quando si crea il cantiere, i dubbi segnati diventano "Attenzioni: …" nelle note del cantiere (`DealBoard.jobsiteCare`).

## Storia del cliente (dicembre 2026)

Disegno: Figma, "Clienti · Storia del cliente", https://www.figma.com/design/NA2jLZHTB3IuSTXLGJFrqN?node-id=19-1183

- Elenco clienti: pallino con la trattativa più calda. Scheda cliente → "Storia": preventivi per esito
  (in attesa, accettati, rifiutati, mai accettati = scaduti, mai inviati) e registro filtrabile (temperature, preventivi, contatti).
- Niente si salva due volte: `ClientStoryReader` rilegge storico dei preventivi (`EstimateStore.outcomeLog`), segnali, contatti,
  relazione, sopralluoghi e cantieri. La temperatura dopo ogni segnale è ricalcolata da `ClientStory.heatEntries`.
- La data di accettazione resta quella del sì, anche a lavoro completato. Per archivi vecchi senza storico vale l'ultima modifica.
- Da ora ogni cambio manuale della temperatura della relazione lascia una riga nella storia; quelli precedenti non erano salvati.

## Come ragiona il cliente (dicembre 2026)

Disegno: stesso riquadro Figma "Clienti · Storia del cliente", sezioni "Com'è adesso" e "Come ragiona".

- `ClientMind.Reaction`: che cosa fa o dice dopo il sì (entusiasta, contesta, ritardi, pagamenti…). Si segna da scheda cliente,
  Storia o cantiere; è salvata tra i segnali di relazione già esistenti e muove il polso. Le etichette sono dati: non rinominarle.
- `ClientMind.mood`: Contento, Tranquillo, Teso. Nell'elenco clienti il pallino mostra la trattativa se c'è, altrimenti questo.
- `ClientMind.traits`: tratti ricavati da segnali, reazioni e motivi dei no, sempre con numero di volte e fatto. Una volta = indizio.
  Solo comportamenti di lavoro: niente diagnosi, salute, opinioni o vita privata. Aspettare la banca non è un tratto.
- `ClientMind.complete`: riempie le risposte lasciate vuote nel profilo solo con tratti visti almeno due volte. Le risposte di Milan vincono sempre.

## Scheda cliente unica e «Segna com'è andata» (dicembre 2026)

Disegno: Figma, "GE360 App Unica - Motore cliente", https://www.figma.com/design/99WJRauAeZnVbfbAU9qJm1

- `ClientStoryActivity` è l'unica scheda cliente. Si apre da Clienti, ricerca, agenda, preventivo e cantiere con
  `ClientFlow.openCard`. Rubrica, auguri, agenda ed eliminazione restano in "Dati" (`ClientsActivity.EXTRA_DETAILS`).
- `ClientCheckInSheet`: che contatto è stato, com'era, che cosa ha fatto o detto, promessa con scadenza, nota.
  Le domande cambiano se c'è un cantiere aperto (`ClientCheckIn`). Contatto, reazioni e promessa si salvano insieme (`ClientStore.checkIn`).
- La promessa è un "Impegno preso" in cronologia e un'attività in agenda. Se l'agenda non risponde, l'app lo dice.
- `Reaction.WARMER / USUAL / COLDER`: impressione a un tocco. Una volta "Più freddo" resta "Tranquillo", due di fila fanno "Teso".
  Nessuna tabella o colonna nuova: tutto entra nel backup esistente.
- Polso e temperatura scelta a mano non si vedono più nella scheda. I valori restano in archivio; la temperatura
  si cambia da "Modifica cliente" perché serve ancora agli auguri.
- Con un preventivo in attesa lo stesso pannello segna anche che cosa dice della trattativa (`ClientFlow.saveSignal`), e sposta il ricontatto.
- Profilo: "cosa vuole evitare" e "data importante" stanno nello stesso campo `profile`, codificati. Non entrano in `summary()`, che legge l'IA.

## Previsioni, grafici e consigli del cliente (dicembre 2026)

- La scheda ha quattro pagine: Adesso, Andamento, Consigli, Storia. Da preventivo e cantiere si apre su quel lavoro (`focusGe360Id`).
- `ClientOutlook` ha tutte le regole e le soglie: extra senza conferma, contestazione, ritardo (giorni passati contro avanzamento),
  fine lavori dopo la data del cliente, promesse scadute, rate chieste da 7 giorni, silenzio da 7 giorni. Ogni riga dice il fatto da cui nasce.
- Probabilità di accettazione: solo la media dei preventivi conclusi dello stesso tipo, da 10 casi in su. Varianti ed extra non si contano.
- `ClientOutlookReader` legge soltanto. Se un archivio non si apre, la scheda lo scrive.
- I consigli si mettono in agenda con un tocco. Il margine non comprende le ore della squadra, come nella pagina Soldi.
- Oggi mostra i tre clienti piu' urgenti (`ClientOutlookReader.alerts`), con le stesse regole della scheda. Le promesse scadute sono gia' nella lista dell'agenda.
- Una contestazione si chiude solo con «Segna risolta» (`Reaction.RESOLVED`). Finche' e' aperta, o se il cliente e' teso, gli auguri lo saltano.
- `job milestones.requested_at` (database cantieri versione 4): quando e' stato chiesto il pagamento. `AgendaEntry.lastCompletedAt`: quando e' stata fatta un'attivita'.
- `ClientBackupManager.performSoon` copia i clienti subito dopo ogni contatto segnato.
- Oggi, dall'alto: timer, «Da segnare» (`ClientCheckIn.toLog`: appuntamenti con un cliente finiti da meno di 3 giorni e non ancora segnati), fasi, clienti da seguire con «Segna su un altro cliente», Registra, Da fare oggi.
- Le promesse ai clienti scadute o di oggi non si tagliano mai in «Da fare oggi» e aprono la scheda, dove si chiudono con «Fatto».
- La copia dei clienti parte anche dall'impressione di «Chiudi la giornata» e dai segnali del preventivo.
