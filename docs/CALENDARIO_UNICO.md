# Calendario unico

Stato: codice su ramo `feat/calendario-unico`, non compilato e non provato su telefono.

- `OperationsPlanningActivity` è l'unico calendario (Giorno, Settimana, Mese, Elenco): appuntamenti, lavorazioni, scadenze di Clienti/Cantieri e squadra.
- Nessun nuovo archivio e nessuna migrazione: ogni dato resta nel modulo che lo possiede e si modifica lì.
- "Note e Agenda" resta per note, attività ed elenco appuntamenti. Le sue viste Settimana e Mese sono state tolte.
- I quattro filtri colorati (Appuntamenti, Lavorazioni, Scadenze, Squadra) sono anche la legenda. La scelta resta salvata sul telefono.
- Sovrapposizioni: avviso con conferma, mai un blocco. Senza durata si considerano 30 minuti. Le ripetizioni sono confrontate per 50 giorni.
- La vista Giorno mostra 7-19 e si allarga se un impegno cade fuori da quell'orario.
- Scadenze arretrate: solo SAL/acconti e fine cantiere. I richiami cliente passati non hanno uno stato "chiuso" e quindi non sono segnalati in ritardo.
- Chiama, WhatsApp e Naviga aprono le app del telefono. A Google Calendar continuano ad andare solo titolo e orario.

## Da provare sul telefono
1. Creare, modificare e spostare un appuntamento partendo dal calendario: si torna allo stesso giorno.
2. Due appuntamenti alla stessa ora: compare l'avviso.
3. Toccare una notifica: si apre l'impegno giusto.
4. Trascinare una lavorazione su un altro giorno e su un'altra ora.
5. Tema scuro e testo ingrandito.
