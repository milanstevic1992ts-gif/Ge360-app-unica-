# Preventivo PDF — formato ufficiale EDIL MILAN STEVIC (dicembre 2026)

Il PDF condiviso da Preventivi segue il modello approvato (riferimento grafico in Figma:
"Modello preventivo Edil Milan Stevic").

## Pagine

1. **Copertina** — logo, titolo e descrizione del lavoro, n. preventivo, data, cliente,
   indirizzo cantiere, validità, importo a corpo + IVA, badge "Nessun anticipo", contatto.
   Le bozze mostrano la fascia "BOZZA — …" anche nella testata di ogni pagina.
2. **Rilievo e planimetria** — solo se il preventivo è collegato a un rilievo con ambienti
   disegnati (`EstimatePlanBridge`, fornito da `FloorPlanEstimateSnapshot`). Pianta 2D con
   quote, porte, finestre e tabella pavimento / soffitto / pareti / perimetro / altezza.
3. **Capitolato lavori** — una sezione per ogni `section` delle voci incluse; ogni voce è
   una fase numerata con le righe della descrizione come elenco puntato e, sotto, il
   riferimento normativo scelto da `EstimateNorms` in base alla lavorazione.
4. **Quadro economico** — importo, imponibile / IVA / totale, due tranche 40% e 60%,
   eventuali opzioni facoltative con prezzo, impegno.
5. **Condizioni** — note tecniche (materiali compresi / a carico cliente), esclusioni
   (sempre: idraulica, elettrico, imprevisti nascosti), validità, riservatezza.
6. **Chiusura** — impegni, riquadro "Per accettazione" con firme, QR WhatsApp e sito.

## Regole

- Usa solo importi salvati: nessun ricalcolo (`finalTotal` = imponibile).
- IVA indicata sempre: `EstimatePremiumPdf.VAT_PERCENT` (10%, lavori su abitazioni di privati).
- Se il formato ufficiale non si può generare, `EstimatePdfRenderer` ripiega sul PDF Express
  testuale: l'invio del preventivo non si blocca mai.
- Immagini in `feature/preventivi/src/main/res/drawable-nodpi/ems_pdf_*.png`
  (QR WhatsApp → wa.me/393478525176, QR sito → https://triesteincostruzione.com).
