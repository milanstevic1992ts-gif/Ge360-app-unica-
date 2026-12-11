# GE360 ONE — Live Studio / STEP 01

## Decisione
Sandbox web mobile-first, statico e senza dipendenze, separato dall'Android nativo. Base Android main d1f40e2be3700ffabfbffb8fd5092a7f3a321197 (0.21.26). Non sostituisce l'APK, non modifica core o database, non incorpora dati reali, non usa API o credenziali. Il lavoro Android STEP 71 resta indipendente. Stato della CI Android non valutato in questo step.

## Deploy Cloudflare Pages
- Importare il repository privato Ge360-app-unica- autorizzando solo questo repository.
- Progetto suggerito: ge360-live-studio (nome subordinato a disponibilità).
- Production branch del SOLO progetto beta: live-studio, non main.
- Framework preset: None; root directory: repository root; build command: vuoto; build output directory: live-studio.
- Disabilitare build preview per tutti gli altri branch. Proteggere il dominio principale della beta e eventuali preview con Cloudflare Access; la policy preview di Pages non protegge automaticamente il dominio principale. Verificare anche da una finestra anonima. Non aggiungere dati reali prima di verificare protezioni e isolamento.
- Non configurare tunnel verso Ultron, token, secrets o database. Non usare dati cliente.
- Documentazione: https://developers.cloudflare.com/pages/get-started/git-integration/ ; https://developers.cloudflare.com/pages/configuration/preview-deployments/

## Prove manuali prima di approvare
1. Aprire su telefono, verificare menu, tap, leggibilità e assenza di scroll orizzontale.
2. Agenda: cambiare giorno, aggiungere attività, completare e riaprire, verificare conteggi.
3. Preventivo: 1200 a corpo = 1200; 20 x 35 a misura = 700; invalidi non devono produrre totale. Calcolo UI illustrativo, non motore economico ufficiale.
4. Feedback: selezionare modulo, copiare il testo; nessun invio automatico.
5. Refresh: ripristina dati demo. Nessuna persistenza.
6. Verificare deploy corretto e accesso privato prima di usare come ambiente di lavoro.
7. Approvare UX con Milan; implementare poi su branch Android dedicato con CI e test nativi. Nessuna fusione automatica su main e nessun APK.

## Passi successivi
STEP 02 collegamento Cloudflare, STEP 03 accesso e verifica deploy; STEP 04 design system; STEP 05 dashboard; STEP 06 calendario; STEP 07 preventivi; STEP 08 feedback; STEP 09 backend isolato; STEP 10 allineamento Android. Ricerca e verifica licenze prima delle scelte UX e riuso di progetti esterni.
