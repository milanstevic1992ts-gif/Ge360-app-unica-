# A01 — Dati fiscali sul telefono e prova comune

Base Android 017408e. Questo inventario descrive il ramo Fisco. Il prototipo non cambia la rete, il database o il formato in uso. Il contratto C01 attende B01.

## Cosa passa dal coordinatore Android

Punto di lettura in app/src/main/java/it/edilmilan/ge360/sync/DataHubSyncCoordinator.kt. Il coordinatore prepara gli snapshot seguenti. La ricezione sul server va verificata separatamente.

| Modulo | Dati presenti | Limite |
| --- | --- | --- |
| scanner / ge360.scanner.v1 | documents con ge360_id, type, document_date, document_number, supplier, supplier_vat, taxable_amount, vat_amount, total_amount, jobsite_id, expense_ge360_id, ddt_reconciliation, status e updated_at | Contiene anche OCR e percorso locale. La fattura scannerizzata è distinta dall’XML fiscale. |
| fir / ge360.fir.v2 | fir con ge360_id, jobsite_id, fir_number, issue_date, eer_code, quantity, unit, accepted_quantity, net_weight_kg, status | Il peso non è il costo. Il collegamento economico usa l’ID di ScannerDocument, non quello del formulario strutturato. |
| spese / ge360.spese.v3 | transactions con ge360_id, scope, type, date, amount in euro, jobsite_id, note, category, più auditHistory e compensationGuards | Lo snapshot completo deriva da all(). Verificare anche la cronologia prima di usare dati reali. Un movimento non prova da solo il pagamento di una specifica fattura XML. |
| fisco_settings / ge360.fisco.settings.v1 | inps35, passVat, rate, privateShare, stamps | Preferenze del vecchio simulatore, non il pannello ordinario. |

## Cosa manca

- RegistroFisco conserva nel database registro_fatture_2026.db le fatture con chiave, titolare, xml, costo e iva. Le quote confermate sono in centesimi e possono essere nulle. Non trattare un valore assente come zero.
- fir_fatture collega documento, fattura, revisione e importo. revisione è il timestamp del documento scanner al collegamento. Non rappresenta una versione della fattura. La chiave fiscale contiene dati identificativi e non va usata come ID pubblico.
- FatturaXml estrae direzione, numero, data, imponibile, IVA, totale e riferimenti DDT. DatiDDT contiene numero e data, non un UUID. Verificare fornitore e ambiguità prima di correlare.
- ge360_ordinario_2026 conserva anche imposte, inps e iva già versate e fondo. Sono totali manuali, non un elenco di F24. Non sommarli ai movimenti aziendali.
- Nessun invio del registro o delle preferenze ordinarie individuato nel coordinatore. Verificare separatamente il ripristino.

## Prova A01 riproducibile

- Logica locale in feature/fisco/src/main/java/it/edilmilan/ge360/fisco/RiepilogoFirA01.kt
- Esempio XML minimo in feature/fisco/src/test/resources/a01/fattura.xml, sintetico per il parser e non destinato allo SdI.
- Test in feature/fisco/src/test/java/it/edilmilan/ge360/fisco/RiepilogoFirA01Test.kt
- Eseguire `./gradlew :feature:fisco:testDebugUnitTest` con SDK Android 35 e JDK 17.

| Documento Scanner | Cantiere | Numero FIR | Revisione sintetica | Centesimi lordi | Uscita esistente |
| --- | --- | --- | ---: | ---: | --- |
| doc1 | A | 01 | 10 | 12200 | s1 |
| doc2 | B | 02 | 10 | 6100 | assente |

TEST-A01 da 18300 centesimi. Attese due quote in ordine stabile, differenza zero, un solo riferimento a spesa e nessuna nuova registrazione. A 19300 la differenza è +1000 e la conferma deve restare sospesa. Se manca un documento, se è duplicato, rettificato o legato a una spesa privata, interrompere la preparazione e chiedere una verifica. La corrispondenza aritmetica non conferma deducibilità né pagamento.

## B01 e C01

1. Il backend deve indicare moduli ammessi, versioni, limiti, gestione di reinvio, conflitti, revoche e allegati. Provare due invii identici e un riavvio su archivio isolato. Il test Android prova solo il ricalcolo locale.
2. Concordare identificativo opaco persistente della fattura, revisione delle rettifiche e delle sospensioni, unità monetaria e risposta di conferma. Non cambiare in silenzio fisco_settings. Verificare che un modulo non supportato resti in attesa.
3. Progettare un’esportazione aziendale dedicata con campi espliciti. Non inviare archivio privato, note libere, OCR, percorsi locali o XML grezzo nel riepilogo. Non filtrare distruttivamente un backup completo già esistente.
4. Collegare la lettura delle tabelle e il trasporto solo dopo C01. Non usare importo o numero FIR da soli per deduplicare. La quota per cantiere è un riferimento allo stesso costo, mai una seconda uscita.
