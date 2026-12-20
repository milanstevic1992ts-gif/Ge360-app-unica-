# GE360 · Construction Pro

![Bozze per Oggi, pianta 2D e vista 3D](Anteprima.svg)

Queste sono bozze di progetto con dati di esempio. Le 66 tavole comprendono una vista per ciascuna delle 63 Activity Android, Altro, Conti e un secondo stato per l’editor 3D. Le tavole usano schemi condivisi e non descrivono ogni finestra di dialogo o transizione. Le stanze vettoriali servono per la revisione grafica. Nell’app il disegno dipende dalle misure reali.

## Importazione in Figma Desktop

1. Scarica questa cartella dal ramo `feat/figma-construction-pro` e conserva insieme `manifest.json` e `code.js`.
2. Nel menu Plugin → Sviluppo scegli l’importazione di un plugin dal manifest e seleziona `manifest.json`.
3. Apri un file Figma Design con permesso di modifica e spazio per una pagina aggiuntiva. Avvia **GE360 · Construction Pro** dal menu Sviluppo.

Ogni esecuzione crea una nuova pagina. Le pagine precedenti rimangono invariate. Il plugin non richiede accesso alla rete. Le tavole sono modificabili, senza collegamento automatico al progetto Android.

## Componenti Android

| Elemento | Implementazione |
| --- | --- |
| Testata, indietro e azioni | GeUiKit.kt · gePageHeader |
| Ricerca, filtri, sezioni e stati vuoti | GeComponents.kt |
| Righe, importi e azioni rapide | GeSignature.kt |
| Temi e contrasto | Ge360Brand.kt e ge360_palette.xml nelle risorse giorno e notte |
| Navigazione | MainActivity.kt e ic_nav_*.xml |
| Oggi, Altro, Conti | TodayFragment.kt, MainSectionFragment.kt e ContiFragment.kt |
| Rilievi | FloorPlansActivity.kt, FloorPlanEditorActivity.kt e SurveyRoomView |

Il riferimento mobile è largo 390 con margini di 20, titolo a 28 e comandi di almeno 48. Android usa dp e sp, il font di sistema e testi adattabili. In Figma viene usato Inter.

## Controlli

Dalla radice del repository, `node design/figma/check.cjs` confronta il catalogo con i manifest Android e simula la creazione delle tavole. Con `--preview` aggiorna anche l’SVG. Questo controllo non esegue Figma né Android.

Per la revisione manuale verificare i titoli lunghi, la tastiera nelle schede, le liste vuote, i temi chiaro e scuro e la leggibilità con testo ingrandito. In Rilievi verificare la selezione della stanza e il passaggio da pianta a vista 3D prima di importare le superfici in un preventivo.
