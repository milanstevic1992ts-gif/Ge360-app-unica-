# Step 77 · Coerenza UX nelle Android Views

Base di lavoro `180840131834451305c29dc21efe2def3f8ce12e`. La migrazione riguarda i controlli usati nella giornata operativa e il ritorno alla Home in caso di errore.

## Software Intelligence e scelta

| Fonte primaria | Confronto e decisione |
| --- | --- |
| [Android Developers, accessibilità Views](https://developer.android.com/guide/topics/ui/accessibility/apps) e [tema scuro](https://developer.android.com/develop/ui/views/theming/darktheme) | Un campo compilato perde il suo hint. Un’etichetta persistente collegata con labelFor identifica anche lo spinner. Target minimo 48 dp, testo in sp, altezza adattabile e contenuti scorrevoli. Le risorse values e values-night assegnano i colori per ruolo. |
| [Material Components Android](https://github.com/material-components/material-components-android) e [licenza](https://github.com/material-components/material-components-android/blob/master/LICENSE) | Libreria Views Apache-2.0 in manutenzione. Riuso della versione 1.12.0 già dichiarata per dialoghi, card e pulsanti. Un aggiornamento generale amplierebbe la superficie di regressione. La manutenzione delle correzioni di sicurezza richiede comunque revisione periodica delle dipendenze. |
| [IBM Carbon, temi e token](https://www.carbondesignsystem.com/building-blocks/foundations/themes/code) | Ruoli stabili tra temi come modello concettuale. GE360 usa Ge360Brand, GeType, GeSpace e GeTouch. Nessun pacchetto web, palette o asset Carbon importato. |
| [Jobber, Home mobile](https://help.getjobber.com/en/articles/jobber-app-basics/) | Home orientata al lavoro del giorno e creazione rapida raggiungibile dalla navigazione. GE360 conserva Oggi, filtri e pulsante Aggiungi. Riferimento a un prodotto commerciale, senza incorporare codice o immagini. |

Le Views native consentirebbero di costruire ogni dialogo a mano senza nuove dipendenze, ma duplicano stati e regole di tema. Il sistema esistente combina widget nativi per input e selezione con Material già disponibile per le azioni. Tutte le API usate sono compatibili con minSdk 26. Le nuove etichette aggiungono una TextView per campo. Nessuna rete, autorizzazione, animazione, sfocatura o libreria aggiuntiva. Il costo di rendering su dispositivo non è stato misurato.

## Superfici e verifica

- **Oggi → Filtra lavorazioni.** I selettori Cantiere e Dipendente hanno nomi persistenti associati ai controlli. Il modulo scorre in spazi ridotti. Revisione del codice delle card Glassy, del menu e dei filtri. La modifica riguarda la presentazione.
- **Agenda → Nuova nota.** Titolo e dettagli conservano l’etichetta durante la digitazione. Il test Robolectric apre il pulsante reale e verifica associazioni, altezza minima e validazione di Salva su modulo vuoto. Gli stati di caricamento, avviso, elenco vuoto e intestazioni usano la scala tipografica condivisa.
- **Navigazione → Aggiungi rapidamente e recupero.** Il menu usa lo stesso builder Material della ricerca. Il recupero mostra messaggio e pulsante condivisi dentro un contenitore scorrevole. I dettagli tecnici restano nel log esistente. Ispezionati icone decorative, descrizione del pulsante, selezione della barra e rispetto dell’impostazione di sistema per le animazioni.
- **Chiaro/scuro e contrasto.** Riuso delle coppie superficie/testo e pulsante/testo del sistema e dei test di contrasto esistenti. Nessuna validazione visiva su dispositivo, TalkBack o screenshot con font al 200%. Le schermate fuori dai percorsi descritti, inclusi eventuali bottom sheet di altri moduli, non sono state validate.
- **Verifica riproducibile.** Il workflow tests-only esegue controlli statici, test JVM e verifica dell’assenza di APK. Stato, SHA e risultati effettivi sono riportati nella consegna e nel run GitHub Actions.

## Matrice di audit prima del gate

Le prime tre righe descrivono la migrazione. Le successive registrano il riesame del codice delle altre superfici della roadmap.

| Superficie e percorso | Riuso o correzione | Limite e prova residua |
| --- | --- | --- |
| Oggi → Filtra lavorazioni | Card Glassy, scala GeType e barra azioni condivise. Etichette associate agli spinner e modulo scorrevole. | Verificare selezione con TalkBack e orientamento orizzontale. |
| Agenda → Nuova nota | La barra locale duplicava la soglia di impaginazione e non applicava il target comodo. Ora usa geActionBar. Editor con etichette, target e messaggio di errore sul campo. | Test JVM in entrambi i temi a 360 dp e font 200%. Restano tastiera reale, clipping visivo e lettura vocale. |
| Home → Aggiungi / recupero | Dialogo Material e stato di errore condiviso. Le icone decorative della barra lasciano il nome accessibile al contenitore selezionabile. | Revisione sorgente. Da provare con navigazione gestuale e focus da tastiera. |
| Spese e Preventivi | ExpensesActivity ed EstimatesActivity riusano pulsanti e card Material del kit. | Campione di codice. Restano i moduli lunghi e gli stati disabilitati su dispositivo. |
| Clienti e Home di bootstrap | ClientsActivity usa ancora misure tipografiche locali; SafeHomeFragment definisce raggi e spaziature delle card di accesso rapido. | Debito circoscritto a queste viste. Da confrontare a font ingrandito prima di estendere la migrazione. |
| Ricerca universale e caricamento | UniversalSearchDialog usa input, pulsanti e dialogo condivisi. Distingue ricerca in corso, archivio non leggibile e zero risultati. | Altezza dei risultati limitata nel codice. Da provare con tastiera aperta in orizzontale. |
| Menu, bottom sheet e movimento | Menu rapidi su AlertDialog Material. La navigazione consulta la preferenza di sistema per le animazioni. Ricerca nel codice applicativo e nelle risorse per BottomSheet senza occorrenze esplicite. | Nessuna prova di transizioni su telefono o di pannelli forniti indirettamente da librerie. |

**Riproduzione JVM.** In CI il blocco anti-APK precede tutti i task Gradle. Con la medesima protezione, eseguire `gradle :feature:agenda:testDebugUnitTest --tests '*CalendarEntryPointTest'`. I due casi Robolectric su API 28 aprono l’azione reale, controllano modalità attiva e font 2×, impilamento e altezza delle azioni, colore e dimensione delle etichette nel contenitore scorrevole, associazioni ai campi e validazione di Salva. Il controllo della gerarchia Views non misura la resa dei pixel né l’annuncio di TalkBack.
