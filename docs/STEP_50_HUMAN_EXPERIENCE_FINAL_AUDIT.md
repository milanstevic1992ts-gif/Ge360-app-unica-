# STEP 50 — Human Experience Final Audit
Base: STEP 49 c53ea114825fa01c3fc2529d3c47b14519b8fa51; push 48622779004 e PR 48622791871 conclusi con successo, controllo NO APK superato. Main non modificato. Audit di codice e contratti, non collaudo UI su dispositivo.

## Correzioni
- Navigazione: tutti i cinque tab conservati, larghezza minima in base a font; scroll orizzontale soltanto quando non c'è spazio, indicatore visibile, tab attivo portato in vista. Non ridurre testo. Verificare su device a 320/360/411dp, font 1/1.5/2, landscape e gesti.
- Selettore condiviso: righe multilinea, target 48dp e finestra adattata alla tastiera; ridotta altezza richiesta. Da verificare con tastiera e nomi lunghi.
- Spese: non lasciare a schermo lista o totali del precedente filtro mentre si carica. Loader limitato GeReadLoader con cancellazione, connessione di lettura propria e chiusa; errore non confuso con zero. Filtro vuoto contestuale corretto. Salvataggi/duplicati/Firefly invariati.
- Scanner: preserva UUID/codice/titolo del cantiere non disponibile finché non scelto esplicitamente altro; rivalida scelta. Importi movimento non finiti o non rappresentabili al centesimo respinti come in Spese; input comuni a altezza flessibile. Non cambia l'archivio PDF, OCR o motore economico.
- Oggi: cancella visualizzazione precedente durante ricarica; titoli impegni privati mascherati nella home, non cancellati dall'Agenda; conteggio/scadenza restano visibili. Preferenze non toccate.
- Test JVM per navigazione stretta e privacy. CI tests-only estesa.

## Matrice collaudo manuale obbligatorio (non eseguito)
| Modulo | Prove |
|---|---|
| Oggi / ricerca | avvio freddo, ritorno da moduli, cambio data, font grandi, preferenze dopo riavvio, fonti non disponibili, privacy titoli |
| Agenda / clienti | note private, ricorrenze, link UUID mancanti, omonimi, annulla, tastiera, rotazione |
| Cantieri / hub | archivio, stati, link corretti, SAL, documenti, ritorno da foto, ricerca, gruppi avanzati |
| Preventivi / rilievi | crea/modifica, tutte le lavorazioni, ricalcolo, versioni protette, PDF, recupero bozze |
| Personale / ore | fisso settimanale, m², a corpo, timer già attivo, assegnazioni, ripartizioni, acconti, storni |
| Spese / scanner | filtro rapido, errore DB, doppio tocco, duplicati, OCR e permessi, link mancante, Firefly incerto, recupero documento/spesa |
| Dati / sistema | backup e ripristino su copia di test, sync offline, conflitti, UUID, Jarvis e timeout |
| Accessibilità | TalkBack, contrasto reale, target, tastiera, focus, landscape, zoom font, navigazione a gesti |

## Residui noti e criteri di rilascio
Ricerca record ancora solo clienti/cantieri/preventivi; bozze persistenti universali e voce non completate; timer storico per nome; riepilogo completo legacy non ridisegnato; nessun test di OCR reale o ripristino su dispositivo. Non dichiarare 100% stabilità o usabilità. CI non sostituisce test Android. Nessuna generazione APK senza autorizzazione. Non unire prima della CI; rilascio solo dopo collaudo manuale e verifica backup su dati di prova. Nessuna modifica a schema, motori economici, backup o sync.
