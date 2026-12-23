# GE360 · Ordinario 2026.1

Da Fisco apri **Ordinario 2026 · Apri stima**. Il confronto regimi sottostante usa altre ipotesi e non modifica il risultato. Calcola e salva sostituisce la precedente stima sul dispositivo. Prima di cambiarla puoi condividere il riepilogo testuale tramite il menu Android. Controlla il destinatario.

## Prova con la commercialista

Inserisci gli importi in euro senza separatore delle migliaia. Usa zero solo per una voce effettivamente assente. I dati seguenti sono fittizi.

| Voce | Euro |
|---|---:|
| Ricavi netti IVA | 30000 |
| Costi deducibili | 5000 |
| Altri redditi | 0 |
| Oneri inclusa INPS pagata e deducibile nell’anno | 5000 |
| Detrazioni | 0 |
| Ritenute e acconti imposte | 1000 |
| INPS annua confermata | 6000 |
| INPS versata per il 2026 | 4000 |
| IVA a debito | 600 |
| IVA detraibile | 300 |
| Credito iniziale e IVA versata | 0 ciascuno |
| Riserva ancora disponibile | 9000 |

Attesi 20000 di imponibile, 4600 di IRPEF, 246 regionali e 160 comunali. Dopo i versamenti restano 4006 di imposte, 2000 di INPS e 300 di IVA. La riserva copre i 6306 complessivi, quindi occorre accantonare altri 0 euro. La riserva non estingue i debiti.

## Cosa verificare

- Confermare regime contabile, criterio temporale, domicilio fiscale, ATECO e inquadramento dei collaboratori. Le ore di cantiere non si sommano di nuovo a fatture già incluse nei costi.
- Usare il prospetto fiscale dello studio. Spese mostra flussi di cassa e Aruba non è sincronizzata. Inserire quote deducibili e ammortamenti già determinati, senza duplicare gli oneri personali.
- Distinguere INPS deducibile pagata nell’anno da pagamenti attribuiti al 2026. La stima automatica assume un solo titolare per dodici mesi, prima iscrizione dal 1996, nessuna riduzione né altre basi previdenziali. Correggerla nel campo facoltativo quando necessario.
- Controllare detrazioni, perdite e crediti. I saldi delle imposte sul reddito sono aggregati e non sostituiscono il dettaglio per tributo. La simulazione non riporta perdite né calcola automaticamente detrazioni.
- Confrontare i totali IVA con le liquidazioni, includendo integrazioni e note di credito già contabilizzate. Il saldo annuale non ricostruisce le scadenze periodiche. Esclusi INAIL, interessi, sanzioni e acconti futuri.
- Per ogni scostamento annotare voce, dato inserito, risultato GE360, risultato dello studio e motivazione. Usare soltanto per pianificazione.

## Riferimenti e manutenzione

Regole in Ordinario2026.kt. Per un nuovo anno creare una versione distinta e separare i dati salvati. Verifica con `./gradlew :feature:fisco:testDebugUnitTest`.

- TUIR art. 11 in vigore dal 1 gennaio 2026, IRPEF per scaglioni.
- INPS, circolare 14 del 9 febbraio 2026, gestione artigiani.
- [Regione FVG, addizionale regionale](https://www.regione.fvg.it/rafvg/cms/RAFVG/GEN/tributi/FOGLIA8/)
- [MEF, addizionale Trieste L424](https://www1.finanze.gov.it/finanze2/dipartimentopolitichefiscali/fiscalitalocale/nuova_addcomirpef/risultato.htm?anno=2026&cc=L424)
