# Step 76 · Google Calendar

La base verificata è la HEAD dello Step 75 al commit 82c79107, CI 103 verde. AgendaActivity usa AgendaStore, con archivio locale atomico, UUID e riferimenti a clienti e cantieri. Il collegamento esterno può proiettare appuntamenti senza cambiare il formato o il ripristino.

- [Scope Google](https://developers.google.com/workspace/calendar/api/auth) e [autorizzazione Android](https://developer.android.com/identity/authorization). Richiedere calendar.app.created solo dopo un gesto esplicito. Il progetto di distribuzione deve abilitare Calendar API e registrare package e impronta della firma Android. I termini dei servizi Google si applicano al servizio e all’SDK.
- [Proprietà private](https://developers.google.com/workspace/calendar/api/guides/extended-properties) per verificare la provenienza. UUID normalizzato come ID evento per rendere ripetibile la creazione. ETag per proteggere modifiche concorrenti.
- [Sincronizzazione incrementale](https://developers.google.com/workspace/calendar/api/guides/sync). Una replica completa richiederebbe paginazione, checkpoint e recupero da HTTP 410. Una proiezione manuale dei soli appuntamenti di lavoro consulta invece i singoli ID del calendario dedicato.
- [Jobber](https://help.getjobber.com/en/articles/calendar-syncing/) offre una proiezione unidirezionale. Il prodotto commerciale costituisce un riferimento di comportamento. Nessun feed pubblico o URL condivisibile è necessario qui.
- [DAVx⁵](https://github.com/bitfireAT/davx5-ose) è un client CalDAV Android GPLv3. Non si incorpora codice, binari o componenti DAV. Android Views e Java 17 del modulo Agenda permettono di usare il client di autorizzazione Android e HTTPS sul minSdk 26 senza cambiare lo storage.
