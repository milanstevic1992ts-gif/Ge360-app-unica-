# STEP 43 — Universal Design System / Glassy Professional

Base: `fc63fbf137dc2358dc7fe006c41f9ae1f14902e3`, CI push e PR STEP 42 concluse con successo. Ramo dedicato, PR verso STEP 42, main intatto.

## Standard
- Estendere core/common/ui, non introdurre un secondo toolkit. Tema Material DayNight con base unica; i temi di sistema differiscono nelle icone di navigazione e stato.
- Scuro: fondo #111815, superficie #202C26, accento #D9A441, successo #66C99A, testo #F6F1E4. Primario di riempimento più scuro per compatibilità con testo bianco preesistente. Chiaro: identità e fallback precedenti mantenuti, nessun cambio PDF.
- Glassy leggero: superfici solide stratificate, bordo sottile, ripple nativo; niente blur runtime. Tipografia e spaziature GeType/GeSpace, target almeno 48dp. Altezza azioni adattabile. Header e gruppi di azioni adattivi; su schermi piccoli e font grandi impilare i controlli.
- Campi: applicare geInput/applyGe360Input, senza modificare valore, inputType o listener di un campo esistente. Filtri compatti geChoiceButton, con opzioni complete in dialog; conservare geFilterRow per compatibilità.
- Dialog Material, tema AppCompat per quelli legacy. Stati vuoti ed errori tramite geEmptyState; stato/azioni secondarie senza oro indiscriminato. Riutilizzare geWorkRow/geSectionCard; azioni distruttive in menu e conferma.

## Adozione
Agenda e Cantieri: dialog Material, input condivisi, selezione filtri condivisa; schede Agenda con stile comune. Le logiche di salvataggio, stato, privacy, notifiche e collegamenti restano invariate. Gli altri moduli beneficiano dei temi e dei componenti esistenti, ma i layout hardcoded non sono tutti migrati: completare gradualmente STEP 44–49 e audit STEP 50.

## Verifica
CI tests-only estesa al ramo; mantiene blocco task APK e verifica assenza APK. Test JVM per layout e contrasto su risorse effettive. Prima di dichiarare UX verificata: controllare su Android 320/360/411dp, scala testo 1/1.3/2, entrambi i temi, tastiera, TalkBack, rotazione, salvataggio e filtri Agenda/Cantieri, regressione dei moduli legacy. Nessun APK autorizzato; verifica strumentale su dispositivo rinviata.

Non toccati store, SQLite, UUID, backup, sincronizzazione, contabilità BigDecimal, Jarvis o API.
