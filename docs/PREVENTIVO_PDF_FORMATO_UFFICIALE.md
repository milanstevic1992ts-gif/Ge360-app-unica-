# Preventivo PDF — formato ufficiale EDIL MILAN STEVIC (dicembre 2026)

Il PDF condiviso da Preventivi segue il modello approvato (riferimento grafico in Figma:
"Modello preventivo Edil Milan Stevic").

## Pagine

1. **Copertina** — logo, titolo e descrizione del lavoro, n. preventivo, data, cliente,
   indirizzo cantiere, validità, importo a corpo + IVA, badge "Nessun anticipo", contatto.
   Le bozze mostrano la fascia "BOZZA — …" anche nella testata di ogni pagina.
2. **Rilievo e planimetria** — solo se il preventivo è collegato a un rilievo con ambienti
   misurati, altrimenti la pagina non c'è; con più rilievi collegati, una pagina ciascuno (`EstimatePlanBridge`, fornito da `FloorPlanEstimateSnapshot`). Pianta 2D con
   quote, porte, finestre e tabella pavimento / soffitto / pareti / perimetro / altezza.
3. **Capitolato lavori** — un capitolo per ogni ambiente (`EstimateChapters`), con il riepilogo iniziale da tre
   capitoli in su. Le voci senza ambiente vanno nei lavori generali; una lavorazione uguale in più
   stanze si descrive una volta e le altre rimandano alla prima. Ogni voce è
   una fase numerata con le righe della descrizione come elenco puntato e, sotto, il
   riferimento normativo scelto da `EstimateNorms` in base alla lavorazione. Se la voce ha già
   i suoi riferimenti nel testo si usano quelli, una volta sola. Nel bagno a corpo i titoli delle
   fasi sono in grassetto (`EstimateDescriptionParts`) e la guida considera le fasi comprese.
4. **Quadro economico** — importo + IVA, tre rate 40%, 40% e 20%,
   eventuali opzioni facoltative con prezzo e descrizione, impegno.
5. **Condizioni** — note tecniche (materiali compresi / a carico cliente), esclusioni
   (sempre: idraulica, elettrico, imprevisti nascosti), validità, riservatezza.
6. **Chiusura** — impegni, riquadro "Per accettazione" con firme, QR WhatsApp e sito.

## Regole

- Il totale salvato è esposto con + IVA senza aliquota fissa. Il saldo assorbe gli arrotondamenti.
- Nessun anticipo. Rate al 40% e all’80% del valore eseguito e verificato, saldo alla consegna.
- Le fasi indicative dipendono dai nomi e dagli importi delle voci incluse, ordinate per fase. Se una voce valorizzata è sconosciuta, si riportano solo le soglie. Le opzioni sono quotate separatamente.
- I testi lunghi proseguono su righe intere. La tabella riporta al massimo 14 ambienti per pagina e il totale generale alla fine.
- Se il formato ufficiale non si può generare, `EstimatePdfRenderer` ripiega sul PDF Express
  testuale: l'invio del preventivo non si blocca mai.
- Immagini in `feature/preventivi/src/main/res/drawable-nodpi/ems_pdf_*.png`
  (QR WhatsApp → wa.me/393478525176, QR sito → https://triesteincostruzione.com).
